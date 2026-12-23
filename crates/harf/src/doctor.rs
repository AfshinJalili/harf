//! Is everything there that Harf needs? For the About page and `harf doctor`.

use std::time::Duration;

use harf_core::settings::{self, Mode, Settings};
use harf_core::{engine, ipc, models};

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

    // Only the running Harf knows how its shortcut fared.
    let (state, what) = match ipc::ask(&ipc::Request::Status, Duration::from_secs(3)).map(|r| r.data["shortcut"].clone()) {
        None => (State::Note, "Harf isn't running.".into()),
        Some(x) => match (x["error"].as_str(), x["conflict"].as_str(), x["how"].as_str()) {
            (Some(e), ..) => (State::Bad, format!("{}: {e}", s.shortcut)),
            (_, Some(c), _) => (State::Note, format!("{} also does \"{c}\".", s.shortcut)),
            (.., Some("by hand")) => (State::Note, "Bind \"harf toggle\" in your desktop's keyboard settings.".into()),
            (.., Some("portal")) => (State::Good, "Set by your desktop.".into()),
            _ => (State::Good, s.shortcut.clone()),
        },
    };
    add("shortcut", ("Shortcut", "کلید میان‌بر"), state, what);

    let missing = models::missing(&models::dir(), &s.languages);
    let mut names: Vec<&str> = models::pick(&s.languages).iter().map(|(m, _)| m.id).collect();
    let accurate = models::accurate_for(&s.languages).filter(|_| s.accurate && engine::big::possible()).unwrap_or_default();
    let here = |m: &&models::Model| models::installed(&models::dir(), m);
    names.extend(accurate.iter().copied().filter(here).map(|m| m.id));
    let (state, what) = if missing.is_empty() {
        if accurate.iter().all(here) {
            (State::Good, names.join(", "))
        } else {
            (State::Note, format!("{}. The accurate models aren't downloaded yet: harf models get", names.join(", ")))
        }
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
    use std::io::IsTerminal;
    let colours = std::io::stdout().is_terminal() && std::env::var_os("NO_COLOR").is_none();
    let checks = checks();
    for c in &checks {
        let (sign, colour) = match c.state {
            State::Good => ("✓", 32),
            State::Note => ("!", 33),
            State::Bad => ("✗", 31),
        };
        let sign = if colours { format!("\x1b[{colour}m{sign}\x1b[0m") } else { sign.into() };
        println!("{sign} {:<14} {}", c.name.0, c.what);
    }
    checks.iter().all(|c| c.state != State::Bad)
}
