//! The clipboard, through the compositor's data-control protocol: no window, no helper program.

use std::io::Read;

use wl_clipboard_rs::copy::{self, MimeSource, MimeType, Options, Source};
use wl_clipboard_rs::paste;

/// Everything that was on the clipboard, in every form it was offered.
pub struct Saved(pub(crate) Vec<(String, Box<[u8]>)>);

/// More than this isn't worth holding up a paste for.
const MOST: u64 = 32 << 20;
/// Tells clipboard managers not to keep it: dictations have their own history.
const PRIVATE: &str = "x-kde-passwordManagerHint";

/// What's on the clipboard. None when it's empty, too big, or can't be read.
pub fn save() -> Option<Saved> {
    let types = paste::get_mime_types(paste::ClipboardType::Regular, paste::Seat::Unspecified).ok()?;
    let mut out = Vec::new();
    let mut total = 0;
    for mime in types {
        // Names X11 programs add for the same text.
        if !mime.contains('/') && !matches!(mime.as_str(), "UTF8_STRING" | "STRING" | "TEXT") {
            continue;
        }
        let Ok((pipe, _)) = paste::get_contents(paste::ClipboardType::Regular, paste::Seat::Unspecified, paste::MimeType::Specific(&mime))
        else {
            continue;
        };
        let mut data = Vec::new();
        pipe.take(MOST + 1).read_to_end(&mut data).ok()?;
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
    Options::new().copy_multi(sources).is_ok()
}

/// The text on the clipboard.
pub fn text() -> Option<String> {
    let (pipe, _) = paste::get_contents(paste::ClipboardType::Regular, paste::Seat::Unspecified, paste::MimeType::Text).ok()?;
    let mut out = String::new();
    pipe.take(MOST).read_to_string(&mut out).ok()?;
    Some(out)
}

/// Puts text on the clipboard. `private`: only passing through, on its way into a window.
pub fn copy(text: &str, private: bool) -> Result<(), String> {
    let bytes = || Source::Bytes(text.as_bytes().into());
    let mut sources = vec![MimeSource { source: bytes(), mime_type: MimeType::Text }];
    if private {
        sources.push(MimeSource { source: Source::Bytes(b"secret".as_slice().into()), mime_type: MimeType::Specific(PRIVATE.into()) });
    }
    Options::new().copy_multi(sources).map_err(|e| match e {
        copy::Error::MissingProtocol { .. } => "this desktop doesn't let apps set the clipboard in the background".into(),
        e => e.to_string(),
    })
}
