//! One live transcription session. The server splits speech at pauses: each segment streams
//! interim text and then one final version, so a pause in the middle never loses the rest.

use std::sync::mpsc::{Receiver, RecvTimeoutError, TryRecvError};
use std::time::{Duration, Instant};

use base64::Engine as _;
use serde_json::{Value, json};

use super::socket::{Got, Socket};
use super::{Error, Job, OnUpdate, Step, Update};
use crate::engine::Cmd;

const PATH: &str = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";

/// What the server has said so far.
#[derive(Default)]
struct Session {
    segments: Vec<String>,
    interim: String,
    /// The server hears someone talking.
    active: bool,
    ever_active: bool,
    /// Something was finished after the audio ended.
    settled: bool,
    last: Option<Instant>,
}

impl Session {
    fn text(&self) -> String {
        self.segments.iter().map(|s| s.trim()).filter(|s| !s.is_empty()).collect::<Vec<_>>().join(" ")
    }
    /// True if the words changed.
    fn apply(&mut self, m: &Value, now: Instant, ended: bool) -> bool {
        let content = &m["serverContent"];
        let activity = m["voiceActivity"]["type"].as_str().or_else(|| content["voiceActivity"]["type"].as_str());
        match activity {
            Some("ACTIVITY_START") => (self.active, self.ever_active, self.last) = (true, true, Some(now)),
            Some("ACTIVITY_END") => {
                (self.active, self.last) = (false, Some(now));
                self.settled |= ended;
            }
            _ => {}
        }
        let part = |k: &str| content[k]["text"].as_str().filter(|t| !t.is_empty()).map(str::to_owned);
        let mut changed = false;
        if let Some(t) = part("interimInputTranscription") {
            (self.interim, self.last, changed) = (t, Some(now), true);
        }
        if let Some(t) = part("inputTranscription") {
            self.segments.push(t);
            self.interim.clear();
            (self.last, changed) = (Some(now), true);
            self.settled |= ended;
        }
        changed
    }

    /// The text, once nothing more is coming. `ended`: when the audio did; `late`: it was still
    /// catching up with audio from before the connection.
    fn verdict(&self, now: Instant, ended: Instant, late: bool) -> Option<Result<String, Error>> {
        let since = |t: Instant| now.duration_since(t);
        let quiet = since(self.last.map_or(ended, |l| l.max(ended)));
        let text = self.text();
        let result = |t: String| if t.is_empty() { Err(Error::Silence) } else { Ok(t) };
        let closed = self.interim.is_empty() && !self.active;
        // The segment that was open on release has been finalized.
        if closed && self.settled && !late && self.last.is_some_and(|l| since(l) > Duration::from_millis(150)) {
            return Some(result(text));
        }
        // Nothing open and nothing new for a moment.
        if closed
            && quiet > Duration::from_millis(if late { 1500 } else { 700 })
            && (!text.is_empty() || !self.ever_active || since(ended) > Duration::from_secs(6))
        {
            return Some(result(text));
        }
        // The server never closed the segment: keep what there is once it goes quiet.
        if quiet > Duration::from_millis(2500) && !(text.is_empty() && self.interim.is_empty()) {
            return Some(Ok(super::super::join(&text, &self.interim)));
        }
        (since(ended) > Duration::from_secs(12)).then(|| if text.is_empty() { Err(Error::Network("no answer".into())) } else { Ok(text) })
    }
}

fn setup(job: &Job) -> String {
    let mut t = json!({ "languageCodes": job.settings.languages.iter().map(|l| crate::lang::regional(l)).collect::<Vec<_>>() });
    if !job.words.is_empty() {
        t["customVocabulary"] = job.words.iter().map(|w| w.written.clone()).collect();
    }
    json!({ "setup": { "model": format!("models/{}", job.settings.transcribe_model), "inputAudioTranscription": t } }).to_string()
}
fn audio(pcm: &[i16]) -> String {
    let bytes: Vec<u8> = pcm.iter().flat_map(|s| s.to_le_bytes()).collect();
    let data = base64::engine::general_purpose::STANDARD.encode(bytes);
    json!({ "realtimeInput": { "audio": { "mimeType": "audio/pcm;rate=16000", "data": data } } }).to_string()
}

fn refused(why: &str) -> Error {
    let w = why.to_lowercase();
    if w.contains("api key") || w.contains("401") || w.contains("403") {
        Error::BadKey
    } else if w.contains("quota") || w.contains("429") || w.contains("exceeded") {
        Error::Quota
    } else {
        Error::Network(why.chars().take(200).collect())
    }
}

/// All of the audio, and the transcript or why there is none.
type Outcome = (Vec<i16>, Result<String, Error>);

/// Returns only once the audio has ended; Err when the dictation was cancelled.
pub fn run(rx: &Receiver<Cmd>, job: &Job, key: &str, on: &OnUpdate) -> Result<Outcome, Error> {
    let cancelled = || Error::Other("cancelled".into());
    let mut pcm: Vec<i16> = Vec::new();
    let begun = Instant::now();
    // Connecting takes a second or more, so it happens beside the recording.
    let (tx, connected) = std::sync::mpsc::channel();
    let url = format!("{}{PATH}?key={key}", super::base().replacen("http", "ws", 1));
    let hello = setup(job);
    std::thread::spawn(move || {
        let r = Socket::open(&url).and_then(|mut s| {
            crate::log!("live: socket open after {} ms", begun.elapsed().as_millis());
            s.send(hello)?;
            let until = Instant::now() + Duration::from_secs(8);
            loop {
                match s.read() {
                    Got::Text(t) if t.contains("setupComplete") => return Ok(s),
                    Got::Text(_) | Got::Nothing if Instant::now() < until => {}
                    Got::Closed(why) => return Err(why),
                    _ => return Err("no answer".into()),
                }
            }
        });
        let _ = tx.send(r);
    });

    let mut socket: Option<Socket> = None;
    let mut failed: Option<Error> = None;
    let mut session = Session::default();
    let (mut sent, mut ended): (usize, Option<Instant>) = (0, None);
    let mut finished = false;
    let mut ready_at = begun;
    loop {
        // The microphone: one wait at most, so audio that keeps coming can't hold up the rest.
        let mut wait = socket.is_none() && !finished;
        loop {
            let cmd = if std::mem::take(&mut wait) {
                rx.recv_timeout(Duration::from_millis(20))
                    .map_err(|e| if e == RecvTimeoutError::Timeout { TryRecvError::Empty } else { TryRecvError::Disconnected })
            } else {
                rx.try_recv()
            };
            match cmd {
                Ok(Cmd::Audio(a)) => pcm.extend(a),
                Ok(Cmd::End) => {
                    finished = true;
                    on(Update::Step(Step::Transcribing));
                }
                Err(TryRecvError::Empty) => break,
                Err(TryRecvError::Disconnected) if finished => break,
                Err(TryRecvError::Disconnected) => return Err(cancelled()),
            }
        }
        // The connection.
        if socket.is_none() && failed.is_none() {
            match connected.try_recv() {
                Ok(Ok(s)) => {
                    ready_at = Instant::now();
                    crate::log!("live: connected in {} ms", begun.elapsed().as_millis());
                    socket = Some(s);
                }
                Ok(Err(why)) => failed = Some(refused(&why)),
                Err(_) if finished => std::thread::sleep(Duration::from_millis(5)),
                Err(_) => {}
            }
        }
        if let Some(why) = failed.take() {
            if finished {
                return Ok((pcm, Err(why)));
            }
            // Nothing to do but listen to the end; the recording is what counts now.
            failed = Some(why);
            continue;
        }
        let Some(s) = socket.as_mut() else { continue };
        // What was said, in pieces of a tenth of a second.
        let mut trouble = None;
        while trouble.is_none() && (pcm.len() - sent >= 1600 || (finished && ended.is_none() && sent < pcm.len())) {
            let end = pcm.len().min(sent + 1600);
            trouble = s.send(audio(&pcm[sent..end])).err();
            sent = end;
        }
        if trouble.is_none() && finished && ended.is_none() {
            trouble = s.send(json!({ "realtimeInput": { "audioStreamEnd": true } }).to_string()).err();
            ended = Some(Instant::now());
        }
        match s.read() {
            Got::Text(t) => {
                if session.apply(&serde_json::from_str(&t).unwrap_or(Value::Null), Instant::now(), ended.is_some()) {
                    on(Update::Text { text: session.text(), tail: session.interim.trim().into() });
                }
                if ended.is_none() {
                    continue;
                }
            }
            Got::Closed(why) => trouble = trouble.or(Some(why)),
            Got::Nothing => {}
        }
        if let Some(why) = trouble {
            let text = super::super::join(&session.text(), &session.interim);
            // Whatever came before it broke may be all there was, but only after the end.
            if ended.is_some() && !text.is_empty() && session.interim.is_empty() && !session.active {
                return Ok((pcm, Ok(text)));
            }
            socket = None;
            failed = Some(refused(&why));
            continue;
        }
        if let Some(end) = ended {
            let late = end.duration_since(ready_at) < Duration::from_secs(2);
            if let Some(result) = session.verdict(Instant::now(), end, late) {
                if let Some(s) = socket.take() {
                    s.close();
                }
                return Ok((pcm, result));
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn at(s: &Session, ms: u64, ended: Instant, late: bool) -> Option<Result<String, Error>> {
        s.verdict(ended + Duration::from_millis(ms), ended, late)
    }

    #[test]
    fn ends_as_soon_as_the_open_segment_is_final() {
        let t = Instant::now();
        let mut s = Session::default();
        s.apply(&json!({"voiceActivity": {"type": "ACTIVITY_START"}}), t, false);
        assert!(s.apply(&json!({"serverContent": {"interimInputTranscription": {"text": "hel"}}}), t, false));
        assert!(at(&s, 400, t, false).is_none(), "still talking");
        s.apply(&json!({"serverContent": {"inputTranscription": {"text": " hello "}}}), t + Duration::from_millis(100), true);
        s.apply(&json!({"voiceActivity": {"type": "ACTIVITY_END"}}), t + Duration::from_millis(110), true);
        assert!(at(&s, 200, t, false).is_none());
        assert_eq!(at(&s, 300, t, false), Some(Ok("hello".into())));
        assert!(at(&s, 300, t, true).is_none(), "more may come while it catches up");
    }

    #[test]
    fn a_segment_that_never_closes_isnt_lost() {
        let t = Instant::now();
        let mut s = Session::default();
        s.apply(&json!({"voiceActivity": {"type": "ACTIVITY_START"}}), t, false);
        s.apply(&json!({"serverContent": {"inputTranscription": {"text": "one"}}}), t, false);
        s.apply(&json!({"serverContent": {"interimInputTranscription": {"text": "two"}}}), t, false);
        assert_eq!(at(&s, 2600, t, false), Some(Ok("one two".into())));
    }

    #[test]
    fn silence_is_silence() {
        let t = Instant::now();
        assert_eq!(at(&Session::default(), 800, t, false), Some(Err(Error::Silence)));
    }

    #[test]
    fn refusals_have_names() {
        assert_eq!(refused("closed 1007 API key not valid"), Error::BadKey);
        assert_eq!(refused("closed 1011 You exceeded your current quota"), Error::Quota);
        assert!(matches!(refused("connection reset"), Error::Network(_)));
    }
}
