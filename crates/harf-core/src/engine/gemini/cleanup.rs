//! The cleanup pass. The small models usually answer in under a second but sometimes take ten, so
//! a second request starts before the first is given up on, and the first good answer wins.

use std::sync::mpsc::{RecvTimeoutError, channel};
use std::time::{Duration, Instant};

use serde_json::json;

use super::{Error, Job, generate, prompt};

/// Opens connections while the user talks, so cleanup doesn't pay for the handshake.
pub fn warm_up(agent: &ureq::Agent, key: &str, models: &[String]) {
    for model in models.iter().take(2) {
        let model = model.clone();
        let (agent, key) = (agent.clone(), key.to_owned());
        std::thread::spawn(move || {
            let _ = agent
                .get(format!("{}/v1beta/models/{model}", super::base()))
                .header("x-goog-api-key", key)
                .call()
                .map(|mut r| r.body_mut().read_to_string());
        });
    }
}

/// When each request starts, if there's no answer yet.
const STARTS: [u64; 3] = [0, 1500, 3200];
const GIVE_UP: Duration = Duration::from_millis(5500);

/// Whether the model cleaned the text instead of answering or rewriting it.
fn plausible(raw: &str, out: &str) -> bool {
    let (a, b) = (raw.chars().count() as f32, out.chars().count() as f32);
    b > 0.0 && b >= a * 0.4 && b <= a * 1.6 + 40.0
}

/// None when no answer came in time or none was usable: the caller keeps the transcript.
pub fn clean(agent: &ureq::Agent, job: &Job, key: &str, raw: &str) -> Option<String> {
    let models = &job.settings.cleanup_models;
    let first = models.first()?;
    let plan = [first, models.get(1).unwrap_or(first), first];
    let system = prompt::cleanup(job);
    let parts = json!([{ "text": format!("<transcript>\n{raw}\n</transcript>") }]);
    // Long texts take longer to write.
    let give_up = GIVE_UP + Duration::from_millis(raw.chars().count() as u64 * 3);
    let (tx, rx) = channel::<(String, Result<String, Error>)>();
    let start = Instant::now();
    let (mut sent, mut back) = (0, 0);
    loop {
        let due = STARTS.get(sent).map(|ms| Duration::from_millis(*ms));
        if due.is_some_and(|d| start.elapsed() >= d) || (sent == back && sent < plan.len()) {
            let (agent, key, model, system, parts, tx) =
                (agent.clone(), key.to_owned(), plan[sent].clone(), system.clone(), parts.clone(), tx.clone());
            std::thread::spawn(move || {
                let out = generate(&agent, &key, &model, &system, parts, give_up);
                let _ = tx.send((model, out));
            });
            sent += 1;
            continue;
        }
        let until = due.unwrap_or(give_up).min(give_up);
        match rx.recv_timeout(until.saturating_sub(start.elapsed())) {
            Ok((model, Ok(text))) if plausible(raw, &text) => {
                crate::log!(
                    "cleanup: {model}, {} ms, {} -> {} letters",
                    start.elapsed().as_millis(),
                    raw.chars().count(),
                    text.chars().count()
                );
                return Some(text);
            }
            Ok((model, out)) => {
                back += 1;
                let why = out.map_or_else(|e| e.to_string(), |t| format!("unusable answer of {} letters", t.chars().count()));
                crate::log!("cleanup: {model}: {why}");
                if back == plan.len() {
                    return None;
                }
            }
            Err(RecvTimeoutError::Timeout) if start.elapsed() >= give_up => {
                crate::log!("cleanup: gave up after {} ms", start.elapsed().as_millis());
                return None;
            }
            Err(_) => {}
        }
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn an_answer_instead_of_a_cleanup_is_refused() {
        let raw = "what is the capital of france and why does it matter so much to people";
        assert!(super::plausible(raw, "What is the capital of France, and why does it matter so much to people?"));
        assert!(!super::plausible(raw, "Paris."));
        assert!(!super::plausible(raw, &"Paris is the capital. ".repeat(20)));
        assert!(!super::plausible(raw, ""));
    }
}
