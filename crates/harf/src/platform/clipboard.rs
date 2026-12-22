//! The clipboard, through the compositor's data-control protocol: no window, no helper program.

use std::io::Read;
use std::os::fd::AsRawFd;
use std::time::{Duration, Instant};

use wl_clipboard_rs::copy::{self, MimeSource, MimeType, Options, Source};
use wl_clipboard_rs::paste;

/// Everything that was on the clipboard, in every form it was offered.
pub struct Saved(pub(crate) Vec<(String, Box<[u8]>)>);

/// More than this isn't worth holding up a paste for.
const MOST: u64 = 32 << 20;
/// An app that doesn't hand over what it copied in this time has hung.
const PATIENCE: Duration = Duration::from_millis(800);
/// Tells clipboard managers not to keep it: dictations have their own history.
const PRIVATE: &str = "x-kde-passwordManagerHint";

/// Everything from the pipe. None when it's too much, or its app doesn't answer.
fn read(mut pipe: impl Read + AsRawFd) -> Option<Vec<u8>> {
    let mut out = Vec::new();
    let mut buf = vec![0; 1 << 16];
    let mut until = Instant::now() + PATIENCE;
    loop {
        let left = until.saturating_duration_since(Instant::now()).as_millis() as i32;
        let mut p = libc::pollfd { fd: pipe.as_raw_fd(), events: libc::POLLIN, revents: 0 };
        if left == 0 || unsafe { libc::poll(&mut p, 1, left) } <= 0 {
            return None;
        }
        match pipe.read(&mut buf) {
            Ok(0) => return Some(out),
            Ok(n) => out.extend_from_slice(&buf[..n]),
            Err(e) if e.kind() == std::io::ErrorKind::Interrupted => {}
            Err(_) => return None,
        }
        if out.len() as u64 > MOST {
            return None;
        }
        // It's coming along.
        until = Instant::now() + PATIENCE;
    }
}

/// What's on the clipboard. None when it's empty, too big, or can't be read.
pub fn save() -> Option<Saved> {
    let types = paste::get_mime_types_ordered(paste::ClipboardType::Regular, paste::Seat::Unspecified).ok()?;
    let mut out = Vec::new();
    let mut total = 0;
    for mime in types {
        // Names X11 programs add for the same text, and the mark of a password.
        if !mime.contains('/') && !matches!(mime.as_str(), "UTF8_STRING" | "STRING" | "TEXT" | PRIVATE) {
            continue;
        }
        let Ok((pipe, _)) = paste::get_contents(paste::ClipboardType::Regular, paste::Seat::Unspecified, paste::MimeType::Specific(&mime))
        else {
            continue;
        };
        let data = read(pipe)?;
        total += data.len() as u64;
        if total > MOST {
            return None;
        }
        out.push((mime, data.into_boxed_slice()));
    }
    (!out.is_empty()).then_some(Saved(out))
}

pub fn restore(saved: Saved) -> bool {
    let sources =
        saved.0.into_iter().map(|(mime, data)| MimeSource { source: Source::Bytes(data), mime_type: MimeType::Specific(mime) }).collect();
    let mut options = Options::new();
    // Exactly what was offered: an image copied with its HTML isn't text.
    options.omit_additional_text_mime_types(true);
    options.copy_multi(sources).is_ok()
}

/// The text on the clipboard.
pub fn text() -> Option<String> {
    let (pipe, _) = paste::get_contents(paste::ClipboardType::Regular, paste::Seat::Unspecified, paste::MimeType::Text).ok()?;
    String::from_utf8(read(pipe)?).ok()
}

/// Puts text on the clipboard. `private`: only passing through, on its way into a window.
pub fn copy(text: &str, private: bool) -> Result<(), String> {
    let bytes = || Source::Bytes(text.as_bytes().into());
    let mut sources = vec![MimeSource { source: bytes(), mime_type: MimeType::Text }];
    if private {
        sources.push(MimeSource { source: Source::Bytes(b"secret".as_slice().into()), mime_type: MimeType::Specific(PRIVATE.into()) });
    }
    match Options::new().copy_multi(sources) {
        Err(copy::Error::MissingProtocol { .. }) => {
            super::x11_clipboard::copy(text).map_err(|e| format!("this desktop has no clipboard for apps in the background ({e})"))
        }
        r => r.map_err(|e| e.to_string()),
    }
}
