//! What people can change. Saved as JSON; a missing or broken field falls back to its default
//! instead of losing the rest, and unknown fields survive a save by an older version.

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

/// Which engine writes the text.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Mode {
    /// On this computer. Nothing leaves it.
    #[default]
    Local,
    /// Gemini, with the user's own key.
    Online,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Trigger {
    /// Talk while the key is held.
    Hold,
    /// Press once to start and again to finish.
    Tap,
    /// Both: a short press starts and stays, a long one ends on release.
    #[default]
    Smart,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Insert {
    /// Paste at the cursor, then put the old clipboard back.
    #[default]
    Paste,
    /// Leave the text on the clipboard.
    Clipboard,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Digits {
    /// As the engine writes them.
    #[default]
    Auto,
    /// 123
    Latin,
    /// ۱۲۳
    Persian,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Theme {
    #[default]
    System,
    Light,
    Dark,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum UiLang {
    #[default]
    System,
    En,
    Fa,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum PillPlace {
    #[default]
    Bottom,
    Top,
}

/// What to do differently in one app.
#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct AppRule {
    /// The app's window class, matched without case.
    pub app: String,
    /// `None`: as everywhere else.
    pub mode: Option<Mode>,
    pub cleanup: Option<bool>,
    /// The key does nothing here.
    pub off: bool,
}

macro_rules! settings {
    ($($(#[$doc:meta])* $name:ident: $ty:ty = $default:expr;)*) => {
        #[derive(Clone, Debug, PartialEq)]
        pub struct Settings {
            $($(#[$doc])* pub $name: $ty,)*
            /// Fields this version doesn't know.
            #[doc(hidden)]
            pub extra: Map<String, Value>,
        }
        impl Default for Settings {
            fn default() -> Self {
                Self { $($name: $default,)* extra: Map::new() }
            }
        }
        /// Every setting's name, in the order `harf settings` prints them.
        pub const KEYS: &[&str] = &[$(stringify!($name)),*];
        impl Settings {
            /// Reads what it can and names the fields it couldn't.
            pub fn from_json(value: Value) -> (Self, Vec<String>) {
                let mut s = Self::default();
                let mut bad = Vec::new();
                let Value::Object(mut map) = value else { return (s, vec!["file".into()]) };
                $(if let Some(v) = map.remove(stringify!($name)) {
                    match serde_json::from_value(v) {
                        Ok(v) => s.$name = v,
                        Err(_) => bad.push(stringify!($name).to_owned()),
                    }
                })*
                s.extra = map;
                (s, bad)
            }
            pub fn to_json(&self) -> Value {
                let mut map = Map::new();
                $(map.insert(stringify!($name).into(), serde_json::to_value(&self.$name).unwrap_or(Value::Null));)*
                map.extend(self.extra.clone());
                Value::Object(map)
            }
            /// Sets one field from the command line: JSON, or plain text for strings and choices.
            pub fn set(&mut self, key: &str, value: &str) -> Result<(), String> {
                let json: Value = match value {
                    "on" | "yes" => Value::Bool(true),
                    "off" | "no" => Value::Bool(false),
                    v => serde_json::from_str(v).unwrap_or_else(|_| Value::String(v.into())),
                };
                match key {
                    $(stringify!($name) => {
                        self.$name = serde_json::from_value(json)
                            .or_else(|_| serde_json::from_value(Value::String(value.into())))
                            .map_err(|_| format!("{key} can't be {value}"))?;
                        Ok(())
                    })*
                    _ => Err(format!("no setting called {key}")),
                }
            }
        }
    };
}

settings! {
    /// The main switch: off, the dictation key does nothing.
    enabled: bool = true;
    mode: Mode = Mode::Local;
    /// Local: large models write the text, for the languages that have one. They're a big download.
    accurate: bool = false;
    /// When Online can't be reached, use the local model instead.
    fall_back: bool = true;
    /// The languages spoken, as BCP 47 codes.
    languages: Vec<String> = vec!["en".into()];
    /// The shortcut, as `Right Ctrl`, `F9` or `Super+D`.
    shortcut: String = "Right Ctrl".into();
    trigger: Trigger = Trigger::Smart;
    /// Pastes the last dictation again.
    paste_last_shortcut: String = String::new();
    /// The PulseAudio source; empty: the default one.
    microphone: String = String::new();
    /// Caps the laptop microphone's hardware boost at this step (10 dB each).
    mic_boost: Option<u8> = None;
    /// Pauses music and videos while recording.
    pause_media: bool = false;
    insert: Insert = Insert::Paste;
    /// Puts the clipboard back after pasting.
    restore_clipboard: bool = true;
    /// Adds a space after the text, for dictating one sentence after another.
    trailing_space: bool = false;
    /// Online: a second, fast model fixes punctuation, half-spaces and technical terms.
    cleanup: bool = true;
    /// Online: tells the cleanup which window the text is for, to spell names right.
    window_context: bool = true;
    /// Drops "um", "uh", «اِ» and «اوم».
    drop_fillers: bool = true;
    /// Writes «می خوام» as «می‌خوام».
    half_spaces: bool = true;
    /// "new line", "comma" and «خط جدید» become what they name.
    spoken_punctuation: bool = true;
    digits: Digits = Digits::Auto;
    pill: bool = true;
    pill_place: PillPlace = PillPlace::Bottom;
    /// The words in the pill while talking.
    live_words: bool = true;
    sounds: bool = true;
    /// 0 to 100.
    sound_volume: u8 = 60;
    tray: bool = true;
    launch_at_login: bool = true;
    theme: Theme = Theme::System;
    /// Takes the accent colour from the Omarchy theme.
    omarchy_accent: bool = false;
    ui_language: UiLang = UiLang::System;
    history: bool = true;
    /// 0: for ever.
    history_days: u32 = 30;
    history_max: u32 = 500;
    /// Keeps the recording of every dictation, not only of failed ones.
    keep_audio: bool = false;
    apps: Vec<AppRule> = Vec::new();
    transcribe_model: String = "gemini-transcribe-live-1".into();
    cleanup_models: Vec<String> = vec!["gemini-3.5-flash-lite".into(), "gemini-3.1-flash-lite".into()];
    /// Whether the first-run setup is behind us.
    set_up: bool = false;
}

pub fn path() -> std::path::PathBuf {
    crate::paths::config().join("settings.json")
}

impl Settings {
    /// The saved settings. A broken file is kept beside the new one instead of being overwritten.
    pub fn load() -> Self {
        let path = path();
        let Ok(text) = std::fs::read_to_string(&path) else { return Self::default() };
        let (mut settings, bad) = match serde_json::from_str(&text) {
            Ok(v) => Self::from_json(v),
            Err(_) => (Self::default(), vec!["file".into()]),
        };
        // The model before this one, which nobody chose: it was written down as the default.
        if settings.transcribe_model == "gemini-3.5-transcribe-live" {
            settings.transcribe_model = Self::default().transcribe_model;
        }
        if !bad.is_empty() {
            let keep = path.with_extension("json.unreadable");
            let _ = std::fs::write(&keep, text);
            crate::log!("settings: couldn't read {}; the old file is {}", bad.join(", "), keep.display());
        }
        settings
    }

    pub fn save(&self) -> std::io::Result<()> {
        let mut text = serde_json::to_string_pretty(&self.to_json()).unwrap_or_default();
        text.push('\n');
        crate::paths::write_atomic(&path(), text.as_bytes())
    }

    /// The rule for an app, if it has one.
    pub fn rule(&self, app: &str) -> Option<&AppRule> {
        self.apps.iter().find(|r| !r.app.is_empty() && r.app.eq_ignore_ascii_case(app))
    }

    /// These settings with an app's rule applied.
    pub fn for_app(&self, app: &str) -> Self {
        let mut s = self.clone();
        if let Some(rule) = self.rule(app).cloned() {
            s.mode = rule.mode.unwrap_or(s.mode);
            s.cleanup = rule.cleanup.unwrap_or(s.cleanup);
            s.enabled = s.enabled && !rule.off;
        }
        s
    }
}

/// The Gemini key: `GEMINI_API_KEY`, else the first line of `~/.config/harf/key`.
pub fn api_key() -> Option<String> {
    let clean = |s: String| s.lines().next().map(|l| l.trim().to_owned()).filter(|l| !l.is_empty());
    std::env::var("GEMINI_API_KEY")
        .ok()
        .and_then(clean)
        .or_else(|| std::fs::read_to_string(crate::paths::config().join("key")).ok().and_then(clean))
}

/// Saves the key, readable only by its owner; an empty one deletes it.
pub fn set_api_key(key: &str) -> std::io::Result<()> {
    let path = crate::paths::config().join("key");
    match key.trim() {
        "" => match std::fs::remove_file(path) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(e),
            _ => Ok(()),
        },
        key => crate::paths::write_atomic(&path, format!("{key}\n").as_bytes()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn a_broken_field_doesnt_take_the_others_with_it() {
        let (s, bad) = Settings::from_json(json!({"mode": "online", "sound_volume": "loud", "from_the_future": 3}));
        assert_eq!(s.mode, Mode::Online);
        assert_eq!(s.sound_volume, 60);
        assert_eq!(bad, ["sound_volume"]);
        assert_eq!(s.to_json()["from_the_future"], 3, "a newer version's field survives");
    }

    #[test]
    fn every_key_can_be_read_and_written_back() {
        let json = Settings::default().to_json();
        for key in KEYS {
            let mut s = Settings::default();
            s.set(key, &json[key].to_string()).unwrap();
            assert_eq!(s, Settings::default(), "{key}");
        }
    }

    #[test]
    fn set_takes_plain_words() {
        let mut s = Settings::default();
        s.set("mode", "online").unwrap();
        s.set("sounds", "off").unwrap();
        s.set("shortcut", "F9").unwrap();
        s.set("languages", r#"["fa","en"]"#).unwrap();
        assert_eq!((s.mode, s.sounds, s.shortcut.as_str(), s.languages.len()), (Mode::Online, false, "F9", 2));
        assert!(s.set("mode", "psychic").is_err());
        assert!(s.set("nope", "1").is_err());
    }

    #[test]
    fn an_apps_rule_changes_only_what_it_names() {
        let rule = AppRule { app: "Foot".into(), cleanup: Some(false), ..Default::default() };
        let mut s = Settings { apps: vec![rule], ..Default::default() };
        assert!(!s.for_app("foot").cleanup);
        assert_eq!(s.for_app("foot").mode, Mode::Local);
        assert!(s.for_app("firefox").cleanup);
        s.apps[0].off = true;
        assert!(!s.for_app("foot").enabled);
    }
}
