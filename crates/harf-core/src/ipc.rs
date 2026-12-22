//! How the `harf` command talks to the running app: one line of JSON each way over a socket only
//! the user can open. Small on purpose: a dictation key runs this on every press.

use std::io::{BufRead, BufReader, Write};
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::PathBuf;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "do", rename_all = "kebab-case")]
pub enum Request {
    /// The dictation key went down or up, on desktops that run a command for it.
    Key {
        up: bool,
    },
    Start,
    Stop,
    Toggle,
    Cancel,
    PasteLast,
    /// Open the window, on a page if one is named. `token` lets it take the focus.
    Show {
        page: Option<String>,
        token: Option<String>,
    },
    /// Open or close the tray panel.
    Panel,
    /// Transcribe a saved recording again.
    Retry {
        id: String,
    },
    /// Paste an entry of the history.
    Paste {
        id: String,
    },
    /// Settings, words or history changed on disk.
    Reload,
    Status,
    Quit,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Response {
    pub ok: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
    #[serde(skip_serializing_if = "Value::is_null")]
    pub data: Value,
}
impl Response {
    pub fn ok() -> Self {
        Self { ok: true, ..Default::default() }
    }
    pub fn with(data: Value) -> Self {
        Self { ok: true, data, ..Default::default() }
    }
    pub fn error(e: impl Into<String>) -> Self {
        Self { error: Some(e.into()), ..Default::default() }
    }
}

pub fn path() -> PathBuf {
    crate::paths::runtime().join("control.sock")
}

/// Asks the running app. None when there is none.
pub fn ask(request: &Request, limit: Duration) -> Option<Response> {
    let mut s = UnixStream::connect(path()).ok()?;
    s.set_read_timeout(Some(limit)).ok()?;
    s.set_write_timeout(Some(limit)).ok()?;
    let mut line = serde_json::to_vec(request).ok()?;
    line.push(b'\n');
    s.write_all(&line).ok()?;
    let mut answer = String::new();
    BufReader::new(s).read_line(&mut answer).ok()?;
    Some(serde_json::from_str(&answer).unwrap_or_else(|_| Response::error("the app didn't answer")))
}

pub fn running() -> bool {
    UnixStream::connect(path()).is_ok()
}

/// Takes the socket, unless another app answers on it.
pub fn listen() -> std::io::Result<UnixListener> {
    let path = path();
    crate::paths::private_dir(path.parent().expect("it has a folder"))?;
    if running() {
        return Err(std::io::ErrorKind::AddrInUse.into());
    }
    let _ = std::fs::remove_file(&path);
    UnixListener::bind(path)
}

/// Answers one caller, in order, so a press is handled before its release.
pub fn answer(stream: UnixStream, handle: impl FnOnce(Request) -> Response) {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(2)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(2)));
    let mut line = String::new();
    let mut reader = BufReader::new(&stream);
    if std::io::Read::take(&mut reader, 1 << 16).read_line(&mut line).is_err() || line.is_empty() {
        return;
    }
    let response = match serde_json::from_str(&line) {
        Ok(request) => handle(request),
        Err(e) => Response::error(format!("not understood: {e}")),
    };
    let mut out = serde_json::to_vec(&response).unwrap_or_default();
    out.push(b'\n');
    let _ = (&stream).write_all(&out);
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn requests_have_stable_names() {
        let json = |r: &Request| serde_json::to_string(r).unwrap();
        assert_eq!(json(&Request::PasteLast), r#"{"do":"paste-last"}"#);
        assert_eq!(serde_json::from_str::<Request>(r#"{"do":"show"}"#).unwrap(), Request::Show { page: None, token: None });
        assert_eq!(serde_json::to_string(&Response::ok()).unwrap(), r#"{"ok":true}"#);
    }
}
