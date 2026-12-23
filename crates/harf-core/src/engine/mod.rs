//! What turns speech into text. An engine runs on its own thread: audio goes in while you talk,
//! words come back as they settle, and `finish` gives the text.

pub mod big;
pub mod gemini;
pub mod local;
pub mod vote;

use std::sync::Arc;
use std::sync::mpsc::{Receiver, RecvTimeoutError, Sender, channel};
use std::time::Duration;

use crate::settings::Settings;
use crate::words::Word;

/// What there is to show while someone talks.
#[derive(Clone, Debug, PartialEq)]
pub enum Update {
    /// The text so far; `tail` may still change.
    Text { text: String, tail: String },
    /// The language it's hearing.
    Lang(String),
    /// The recording is over; this is what's happening to it now.
    Step(Step),
    /// Online didn't work out, so the local engine took over.
    FellBack,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Step {
    Transcribing,
    CleaningUp,
}

pub type OnUpdate = Arc<dyn Fn(Update) + Send + Sync>;

/// What an engine heard.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Heard {
    pub text: String,
    /// The transcript before cleanup, if there was one.
    pub raw: String,
    pub cleaned: bool,
    pub lang: String,
    pub model: String,
    pub online: bool,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Error {
    /// There was no speech in it.
    Silence,
    /// The speech model isn't on this computer.
    NoModel,
    NoKey,
    /// Gemini refused the key.
    BadKey,
    /// The key's quota is used up.
    Quota,
    /// No connection, or it broke.
    Network(String),
    Other(String),
}
impl std::fmt::Display for Error {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Silence => f.write_str("no speech"),
            Self::NoModel => f.write_str("no speech model"),
            Self::NoKey => f.write_str("no API key"),
            Self::BadKey => f.write_str("the API key was refused"),
            Self::Quota => f.write_str("the API key's quota is used up"),
            Self::Network(e) => write!(f, "network: {e}"),
            Self::Other(e) => f.write_str(e),
        }
    }
}
impl Error {
    /// Whether the local engine could still do it.
    pub fn local_can_help(&self) -> bool {
        !matches!(self, Self::Silence | Self::NoModel)
    }
}

/// Everything an engine needs to know about one dictation.
#[derive(Clone, Debug, Default)]
pub struct Job {
    pub settings: Settings,
    pub words: Vec<Word>,
    pub key: Option<String>,
    /// The window it's for: class and title.
    pub window: (String, String),
}

pub(crate) enum Cmd {
    Audio(Vec<i16>),
    End,
}

/// An engine at work.
pub struct Live {
    tx: Sender<Cmd>,
    done: Receiver<Result<Heard, Error>>,
}

impl Live {
    pub(crate) fn spawn(name: &str, f: impl FnOnce(Receiver<Cmd>) -> Result<Heard, Error> + Send + 'static) -> Self {
        let (tx, rx) = channel();
        let (out, done) = channel();
        let run = move || {
            let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| f(rx)));
            let _ = out.send(result.unwrap_or_else(|_| Err(Error::Other("the engine crashed".into()))));
        };
        if let Err(e) = std::thread::Builder::new().name(name.into()).stack_size(8 << 20).spawn(run) {
            crate::log!("couldn't start {name}: {e}");
        }
        Self { tx, done }
    }

    /// Gives it more audio. Dropping a `Live` ends it.
    pub fn push(&self, pcm: &[i16]) {
        let _ = self.tx.send(Cmd::Audio(pcm.to_vec()));
    }

    /// No more audio: waits for the text.
    pub fn finish(self, limit: Duration) -> Result<Heard, Error> {
        let _ = self.tx.send(Cmd::End);
        match self.done.recv_timeout(limit) {
            Ok(r) => r,
            Err(RecvTimeoutError::Timeout) => Err(Error::Other("it took too long".into())),
            Err(RecvTimeoutError::Disconnected) => Err(Error::Other("the engine stopped".into())),
        }
    }
}

/// `a` and `b` with one space between them where the script wants one.
pub(crate) fn join(a: &str, b: &str) -> String {
    match (a.trim(), b.trim()) {
        ("", x) | (x, "") => x.to_owned(),
        (a, b) => format!("{a} {b}"),
    }
}
