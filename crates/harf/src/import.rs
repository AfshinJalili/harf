//! The first run: sensible languages, and what someone already set up in gemini-dictate, the
//! script Harf grew out of.

use std::path::PathBuf;

use harf_core::settings::{self, Mode, Settings};
use harf_core::{lang, log, models, words};

fn old(name: &str) -> Option<String> {
    let dir =
        std::env::var_os("XDG_CONFIG_HOME").map_or_else(|| harf_core::paths::home().join(".config"), PathBuf::from).join("gemini-dictate");
    std::fs::read_to_string(dir.join(name)).ok()
}
fn switch(name: &str) -> Option<bool> {
    old(name).map(|v| v.trim() != "off")
}

/// The languages of this desktop that Harf can hear, English last.
fn system_languages() -> Vec<String> {
    let list = ["LANGUAGE", "LC_ALL", "LC_MESSAGES", "LANG"].iter().filter_map(|v| std::env::var(v).ok()).collect::<Vec<_>>().join(":");
    let known = models::languages();
    let mut out: Vec<String> = Vec::new();
    for l in list.split(':').map(|l| lang::base(l.split('.').next().unwrap_or(l)).to_lowercase()) {
        if known.contains(&l.as_str()) && !out.contains(&l) {
            out.push(l);
        }
    }
    if !out.contains(&"en".to_owned()) {
        out.push("en".into());
    }
    out
}

pub fn first_run(s: &mut Settings) {
    s.languages = system_languages();
    if crate::platform::desktop::portal() {
        s.shortcut = "Ctrl+Alt+Space".into();
    }
    if let Some(key) = old("key").and_then(|k| k.lines().next().map(|l| l.trim().to_owned())).filter(|k| !k.is_empty()) {
        // It was in use there, so it's what this person wants here too.
        s.mode = Mode::Online;
        // gemini-dictate was made for Persian and English, and says so when nothing else is set.
        let set = old("langs").unwrap_or_else(|| "fa,en".into());
        s.languages = set.split([',', ' ', '\n']).map(|l| lang::base(l.trim()).to_owned()).filter(|l| lang::known(l)).collect();
        s.cleanup = switch("postprocess").unwrap_or(s.cleanup);
        s.sounds = switch("sounds").unwrap_or(s.sounds);
        s.pill = switch("overlay").unwrap_or(s.pill);
        s.window_context = switch("context").unwrap_or(s.window_context);
        s.mic_boost = old("mic-boost").and_then(|b| b.trim().parse().ok());
        if settings::api_key().is_none() {
            let _ = settings::set_api_key(&key);
        }
        if !words::path().exists()
            && let Some(w) = old("words.txt")
        {
            let _ = harf_core::paths::write_atomic(&words::path(), w.as_bytes());
        }
        log!("took over the settings of gemini-dictate");
    }
    let _ = s.save();
}
