//! The online engine: Gemini Live transcribes while you talk, then a fast model tidies the text.
//! It needs the user's own API key. If the live session breaks, the whole recording goes to a
//! regular model in one request.

mod cleanup;
mod live;
pub mod prompt;
mod socket;

use std::sync::mpsc::{Receiver, channel};
use std::time::{Duration, Instant};

use base64::Engine as _;
use serde_json::{Value, json};

use super::{Cmd, Error, Heard, Job, Live, OnUpdate, Step, Update, local, vote};

pub use cleanup::clean;

/// Another address, for tests and proxies. The key is sent to it.
pub(crate) fn base() -> String {
    std::env::var("HARF_GEMINI_URL")
        .ok()
        .filter(|u| !u.is_empty())
        .unwrap_or_else(|| "https://generativelanguage.googleapis.com".into())
        .trim_end_matches('/')
        .into()
}

/// An HTTP client with a time limit. It keeps connections open, so a later request skips the
/// handshake.
pub fn agent(limit: Duration) -> ureq::Agent {
    ureq::Agent::config_builder()
        .http_status_as_error(false)
        .timeout_connect(Some(Duration::from_secs(8)))
        .timeout_recv_response(Some(limit))
        // A connection that has gone quiet halfway, after a sleep or on bad Wi-Fi.
        .timeout_per_read(Some(limit))
        .proxy(ureq::Proxy::try_from_env())
        .build()
        .into()
}

fn problem(code: u16, body: &Value) -> Error {
    let message = body["error"]["message"].as_str().unwrap_or_default();
    match code {
        401 | 403 => Error::BadKey,
        400 if message.contains("API key") => Error::BadKey,
        429 => Error::Quota,
        500.. => Error::Network(format!("HTTP {code}")),
        _ => Error::Other(format!("HTTP {code} {}", message.chars().take(160).collect::<String>())),
    }
}

/// One request to a regular model.
pub(crate) fn generate(agent: &ureq::Agent, key: &str, model: &str, system: &str, parts: Value, limit: Duration) -> Result<String, Error> {
    let mut config = json!({ "temperature": 0 });
    if model.contains("gemini-3") || model.contains("gemini-4") {
        config["thinkingConfig"] = json!({ "thinkingLevel": "minimal" });
    }
    let body = json!({
        "systemInstruction": { "parts": [{ "text": system }] },
        "generationConfig": config,
        "contents": [{ "role": "user", "parts": parts }],
    });
    let mut res = agent
        .post(format!("{}/v1beta/models/{model}:generateContent", base()))
        .config()
        .timeout_global(Some(limit))
        .build()
        .header("x-goog-api-key", key)
        .header("content-type", "application/json")
        .send(body.to_string())
        .map_err(|e| Error::Network(e.to_string()))?;
    let code = res.status().as_u16();
    let text = res.body_mut().read_to_string().map_err(|e| Error::Network(e.to_string()))?;
    let body: Value = serde_json::from_str(&text).unwrap_or(Value::Null);
    if code != 200 {
        return Err(problem(code, &body));
    }
    let text: String = body["candidates"][0]["content"]["parts"]
        .as_array()
        .into_iter()
        .flatten()
        .filter(|p| p["thought"] != true)
        .filter_map(|p| p["text"].as_str())
        .collect();
    let text = text.trim();
    let text = text.strip_prefix("<transcript>").unwrap_or(text);
    Ok(text.strip_suffix("</transcript>").unwrap_or(text).trim().to_owned())
}

/// Checks a key without using any quota.
pub fn check_key(key: &str) -> Result<(), Error> {
    let mut res = agent(Duration::from_secs(10))
        .get(format!("{}/v1beta/models?pageSize=1", base()))
        .header("x-goog-api-key", key)
        .call()
        .map_err(|e| Error::Network(e.to_string()))?;
    let code = res.status().as_u16();
    let body = res.body_mut().read_to_string().ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or(Value::Null);
    if code == 200 { Ok(()) } else { Err(problem(code, &body)) }
}

/// `models`: with the accurate local models three hear every word, and two outvote one.
pub fn start(models: &local::Cache, job: Job, on: OnUpdate) -> Live {
    let models = models.clone();
    Live::spawn("online engine", move |rx| {
        let key = job.key.clone().ok_or(Error::NoKey)?;
        let (rx, witnesses) = tee(rx, local::witnesses(&models, &job));
        let agent = agent(Duration::from_secs(10));
        if job.settings.cleanup {
            cleanup::warm_up(&agent, &key, &job.settings.cleanup_models);
        }
        let (pcm, live) = live::run(&rx, &job, &key, &on)?;
        // They have been listening all the while, so they're done about now.
        let others = witnesses.and_then(|w| w.recv_timeout(Duration::from_secs(4 + pcm.len() as u64 / 160_000)).ok()?.ok());
        let raw = match (live, others) {
            (Ok(text), Some(o)) => vote::vote(&text, &o.text, &o.raw),
            (Ok(text), None) => text,
            // It's as good as another try online, and it's here already.
            (Err(e), Some(o)) if job.settings.fall_back && e.local_can_help() => {
                crate::log!("live: {e}");
                on(Update::FellBack);
                return Ok(Heard { raw: String::new(), ..o });
            }
            (Err(e), _) => {
                crate::log!("live: {e} ({:.1} s of audio, peak {})", pcm.len() as f32 / 16_000.0, crate::audio::peak(&pcm));
                if matches!(e, Error::BadKey | Error::NoKey) || !crate::audio::audible(&pcm) {
                    return Err(e);
                }
                on(Update::Step(Step::Transcribing));
                return batch(&agent, &job, &key, &pcm).map_err(|b| if e == Error::Silence { e } else { b });
            }
        };
        let model = job.settings.transcribe_model.clone();
        if !job.settings.cleanup || raw.chars().count() < 4 {
            return Ok(Heard { text: raw, model, online: true, ..Default::default() });
        }
        on(Update::Step(Step::CleaningUp));
        Ok(match clean(&agent, &job, &key, &raw) {
            Some(text) => Heard { text, raw, cleaned: true, model, online: true, ..Default::default() },
            None => Heard { text: raw, model, online: true, ..Default::default() },
        })
    })
}

/// Hands everything that comes in to `other` too, which answers on the second channel.
fn tee(rx: Receiver<Cmd>, other: Option<Live>) -> (Receiver<Cmd>, Option<Receiver<Result<Heard, Error>>>) {
    let Some(other) = other else { return (rx, None) };
    let (tx, both) = channel();
    let Live { tx: also, done } = other;
    std::thread::spawn(move || {
        for cmd in rx {
            let _ = also.send(match &cmd {
                Cmd::Audio(pcm) => Cmd::Audio(pcm.clone()),
                Cmd::End => Cmd::End,
            });
            if tx.send(cmd).is_err() {
                return;
            }
        }
    });
    (both, Some(done))
}

/// The whole recording in one request, transcribed and cleaned.
pub fn batch(agent: &ureq::Agent, job: &Job, key: &str, pcm: &[i16]) -> Result<Heard, Error> {
    let system = if job.settings.cleanup { prompt::cleanup(job) } else { "You transcribe dictation verbatim.".into() };
    let audio = base64::engine::general_purpose::STANDARD.encode(crate::audio::wav(pcm));
    let parts = json!([{ "text": prompt::transcribe(&job.settings.languages, job.settings.cleanup) }, { "inlineData": { "mimeType": "audio/wav", "data": audio } }]);
    let mut last = Error::Other("no model to ask".into());
    for model in &job.settings.cleanup_models {
        let t = Instant::now();
        match generate(agent, key, model, &system, parts.clone(), Duration::from_secs(25)) {
            Ok(text) if text.is_empty() => return Err(Error::Silence),
            Ok(text) => {
                crate::log!("{model} transcribed the recording in {} ms", t.elapsed().as_millis());
                return Ok(Heard { text, cleaned: job.settings.cleanup, model: model.clone(), online: true, ..Default::default() });
            }
            Err(e) => {
                crate::log!("{model}: {e}");
                last = e;
            }
        }
    }
    Err(last)
}

/// A finished recording, as if it had just been spoken.
pub fn file(models: &local::Cache, job: &Job, pcm: &[i16], on: OnUpdate) -> Result<Heard, Error> {
    let live = start(models, job.clone(), on);
    for chunk in pcm.chunks(1600) {
        live.push(chunk);
    }
    live.finish(Duration::from_secs(60 + pcm.len() as u64 / 16_000))
}
