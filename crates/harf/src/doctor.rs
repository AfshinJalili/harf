//! Is everything there that Harf needs? For the About page and `harf doctor`.

use harf_core::settings::{self, Mode, Settings};
use harf_core::{engine, models};

use crate::platform::{desktop, keyboard, mic};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum State {
    Good,
    /// Works, but not all of it.
    Note,
    Bad,
}
#[derive(Clone, Debug)]
pub struct Check {
    pub id: &'static str,
    /// In English and Persian.
    pub name: (&'static str, &'static str),
    pub state: State,
    pub what: String,
}

pub fn checks() -> Vec<Check> {
    let s = Settings::load();
    let mut out = Vec::new();
    let mut add = |id, name, state, what: String| out.push(Check { id, name, state, what });

    let (state, what) = match desktop::desktop() {
        desktop::Desktop::Hyprland => (State::Good, "Hyprland".into()),
        desktop::Desktop::Sway => (State::Good, "Sway".into()),
        desktop::Desktop::Wayland if keyboard::available() => {
            (State::Note, "Wayland. Harf can't tell which window has the focus here.".into())
        }
        desktop::Desktop::Wayland => {
            (State::Note, "This desktop doesn't let apps paste. The text stays on the clipboard, for Ctrl+V.".into())
        }
        desktop::Desktop::X11 => (State::Bad, "X11. Harf needs a Wayland desktop.".into()),
        desktop::Desktop::None => (State::Bad, "No desktop session.".into()),
    };
    add("desktop", ("Desktop", "میزکار"), state, what);

    let sources = mic::sources();
    let chosen = sources.iter().find(|x| x.name == s.microphone || (s.microphone.is_empty() && x.default));
    match (sources.is_empty(), chosen) {
        (true, _) => add("microphone", ("Microphone", "میکروفون"), State::Bad, "None found.".into()),
        (_, Some(m)) => add("microphone", ("Microphone", "میکروفون"), State::Good, m.label.clone()),
        (_, None) => {
            add("microphone", ("Microphone", "میکروفون"), State::Note, "The one you chose isn't connected; the default one is used.".into())
        }
    }

    let missing = models::missing(&models::dir(), &s.languages);
    let names: Vec<&str> = models::pick(&s.languages).iter().map(|(m, _)| m.id).collect();
    let (state, what) = if missing.is_empty() {
        (State::Good, names.join(", "))
    } else if s.mode == Mode::Local {
        (State::Bad, "Not downloaded yet: harf models get".into())
    } else {
        (State::Note, "Not downloaded, so there's nothing to fall back on.".into())
    };
    add("model", ("Speech model", "مدل گفتار"), state, what);

    if s.mode == Mode::Online {
        let (state, what) = match settings::api_key() {
            None => (State::Bad, "No API key: harf key".into()),
            Some(key) => match engine::gemini::check_key(&key) {
                Ok(()) => (State::Good, s.transcribe_model.clone()),
                Err(engine::Error::Network(e)) => (State::Bad, format!("Can't be reached: {e}")),
                Err(e) => (State::Bad, e.to_string()),
            },
        };
        add("gemini", ("Gemini", "Gemini"), state, what);
    }
    out
}

/// Prints the checks; false if something is wrong.
pub fn print() -> bool {
    let checks = checks();
    for c in &checks {
        let sign = match c.state {
            State::Good => "\x1b[32m✓\x1b[0m",
            State::Note => "\x1b[33m!\x1b[0m",
            State::Bad => "\x1b[31m✗\x1b[0m",
        };
        println!("{sign} {:<14} {}", c.name.0, c.what);
    }
    checks.iter().all(|c| c.state != State::Bad)
}
