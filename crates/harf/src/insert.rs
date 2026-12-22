//! Puts the text where the cursor is.

use std::time::Duration;

use harf_core::settings::{Insert, Settings};

use crate::platform::{clipboard, desktop, keyboard};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Landed {
    /// The paste keys were pressed with a window focused.
    Pasted,
    /// It's on the clipboard and nowhere else.
    Copied,
}

/// The parts of the desktop pasting needs, so it can be tested without one.
pub trait Hands: Send + Sync {
    fn window(&self) -> Option<desktop::Window>;
    fn save(&self) -> Option<clipboard::Saved>;
    fn restore(&self, saved: clipboard::Saved);
    fn text(&self) -> Option<String>;
    fn copy(&self, text: &str, private: bool) -> Result<(), String>;
    fn press_paste(&self, shift: bool) -> Result<(), String>;
}

pub struct Real;
impl Hands for Real {
    fn window(&self) -> Option<desktop::Window> {
        desktop::focused_window()
    }
    fn save(&self) -> Option<clipboard::Saved> {
        clipboard::save()
    }
    fn restore(&self, saved: clipboard::Saved) {
        clipboard::restore(saved);
    }
    fn text(&self) -> Option<String> {
        clipboard::text()
    }
    fn copy(&self, text: &str, private: bool) -> Result<(), String> {
        clipboard::copy(text, private)
    }
    fn press_paste(&self, shift: bool) -> Result<(), String> {
        keyboard::paste(shift)
    }
}

/// How long an app gets to read the clipboard before the old one comes back. Electron is slow.
const READ_TIME: Duration = Duration::from_millis(700);

/// One at a time: a second paste would take the first one's text for what you had copied.
static PASTING: std::sync::Mutex<()> = std::sync::Mutex::new(());

/// Err only when the text could be put nowhere at all; it's still in the history then.
pub fn insert(hands: &dyn Hands, text: &str, s: &Settings) -> Result<Landed, String> {
    let _one = PASTING.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    if s.insert == Insert::Clipboard {
        return hands.copy(text, false).map(|()| Landed::Copied);
    }
    let window = hands.window();
    // With no window focused a paste goes nowhere: keep the text at hand.
    if window.as_ref().is_some_and(|w| w.id.is_empty()) {
        return hands.copy(text, false).map(|()| Landed::Copied);
    }
    // Which app has the focus isn't known on every desktop. If it's a terminal, Ctrl+V does nothing there,
    // so the text stays on the clipboard.
    let old = (s.restore_clipboard && window.is_some()).then(|| hands.save()).flatten();
    let text = if s.trailing_space && !text.ends_with(char::is_whitespace) { format!("{text} ") } else { text.to_owned() };
    hands.copy(&text, old.is_some())?;
    let shift = window.is_some_and(|w| desktop::is_terminal(&w.class));
    if let Err(e) = hands.press_paste(shift) {
        harf_core::log!("paste: {e}");
        // Whoever pastes it by hand shouldn't find it hidden from their clipboard history.
        return hands.copy(text.trim_end(), false).map(|()| Landed::Copied);
    }
    if let Some(old) = old {
        std::thread::sleep(READ_TIME);
        // Only if nobody has copied something else in the meantime.
        if hands.text().as_deref() == Some(&text) {
            hands.restore(old);
        }
    }
    Ok(Landed::Pasted)
}
