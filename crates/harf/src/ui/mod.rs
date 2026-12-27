//! What Harf looks like: the window, the pill while you talk, and the tray panel. Drawn with Rune.

pub mod icons;
pub mod mark;
pub mod pages;
pub mod panel;
pub mod parts;
pub mod pill;
pub mod window;

use harf_core::settings::{Settings, Theme, UiLang};
use rune::{Color, Direction};
use rune_kit::{Kit, PaletteSeed};

/// Inter comes with Rune; Vazirmatn fills in the Persian letters.
pub const FONTS: &[&[u8]] = &[include_bytes!("../../assets/Vazirmatn.ttf")];
pub const FAMILIES: (&str, &str) = ("Inter, Vazirmatn", "JetBrains Mono, JetBrainsMono Nerd Font, ui-monospace, monospace");

pub fn hex(v: u32) -> Color {
    Color::srgb(v)
}
pub const FIRUZEH: u32 = 0x2B_C8B7;

/// The interface's language.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Lang {
    #[default]
    En,
    Fa,
}
impl Lang {
    pub fn of(s: &Settings) -> Self {
        match s.ui_language {
            UiLang::En => Self::En,
            UiLang::Fa => Self::Fa,
            UiLang::System => {
                let set = ["LC_ALL", "LC_MESSAGES", "LANG"].iter().find_map(|v| std::env::var(v).ok().filter(|s| !s.is_empty()));
                if set.is_some_and(|l| l.starts_with("fa")) { Self::Fa } else { Self::En }
            }
        }
    }
    /// Both texts side by side, so neither gets forgotten.
    pub fn t(self, en: &'static str, fa: &'static str) -> &'static str {
        match self {
            Self::En => en,
            Self::Fa => fa,
        }
    }
    /// A text with a number or name in it, for `{}`.
    pub fn with(self, en: &'static str, fa: &'static str, value: impl std::fmt::Display) -> String {
        self.digits(self.t(en, fa).replacen("{}", &value.to_string(), 1))
    }
    /// Numbers in the language's own digits.
    pub fn digits(self, s: impl Into<String>) -> String {
        let s = s.into();
        match self {
            Self::En => s,
            Self::Fa => s
                .chars()
                .map(|c| if c.is_ascii_digit() { char::from_u32('۰' as u32 + c as u32 - '0' as u32).unwrap_or(c) } else { c })
                .collect(),
        }
    }
    pub fn dir(self) -> Direction {
        match self {
            Self::En => Direction::Ltr,
            Self::Fa => Direction::Rtl,
        }
    }
    pub fn name_of(self, code: &str) -> String {
        match self {
            Self::Fa if code == "fa" => "فارسی".into(),
            Self::Fa if code == "en" => "انگلیسی".into(),
            Self::En => harf_core::lang::english(code).into(),
            Self::Fa => harf_core::lang::own(code).into(),
        }
    }
}

/// Colours and sizes for this theme.
pub fn kit(s: &Settings, system_dark: bool) -> Kit {
    let dark = match s.theme {
        Theme::System => system_dark,
        Theme::Light => false,
        Theme::Dark => true,
    };
    let own = if dark { hex(FIRUZEH) } else { hex(0x0C_8678) };
    let accent = s.omarchy_accent.then(omarchy_accent).flatten().unwrap_or(own);
    let mut k = Kit::from_palette(if dark {
        PaletteSeed { bg: hex(0x12_161B), fg: hex(0xEE_EBE4), accent }
    } else {
        PaletteSeed { bg: hex(0xFA_F8F3), fg: hex(0x1A_1F26), accent }
    });
    k.c.border_focus = accent;
    if !dark {
        // Warm paper all the way up; the derived layers lean towards the ink's blue.
        (k.c.layer_01, k.c.layer_02, k.c.layer_03, k.c.layer_04) = (hex(0xFF_FFFF), hex(0xFB_F9F5), hex(0xF1_EDE4), hex(0xE4_DFD4));
        (k.c.border_muted, k.c.border_base, k.c.bg_deep) = (hex(0xE9_E4DA), hex(0xDB_D5C9), hex(0xF4_F1EA));
    }
    // Knobs are light on both themes, as people know them.
    (k.c.knob, k.c.knob_on) = (hex(0xFF_FFFF), hex(0xFF_FFFF));
    k
}

/// The accent of the current Omarchy theme, cached by modification time so 60 fps animations don't
/// hit disk every frame.
pub fn omarchy_accent() -> Option<Color> {
    use std::sync::Mutex;
    use std::time::{Instant, SystemTime};
    struct Cache {
        checked: Instant,
        mtime: Option<SystemTime>,
        color: Option<Color>,
    }
    static CACHE: Mutex<Option<Cache>> = Mutex::new(None);
    let path = omarchy_colors();
    let mut guard = CACHE.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    if let Some(c) = guard.as_ref()
        && c.checked.elapsed() < std::time::Duration::from_secs(1)
    {
        return c.color;
    }
    let mtime = std::fs::metadata(&path).and_then(|m| m.modified()).ok();
    if let Some(c) = guard.as_mut()
        && c.mtime == mtime
    {
        c.checked = Instant::now();
        return c.color;
    }
    let color = std::fs::read_to_string(&path).ok().and_then(|toml| {
        let value = toml.lines().find_map(|l| {
            l.split_once('=')
                .filter(|(k, _)| k.trim() == "accent")
                .map(|(_, v)| v.trim().trim_matches(['"', '\'']).trim_start_matches('#').to_owned())
        })?;
        u32::from_str_radix(value.get(..6)?, 16).ok().map(hex)
    });
    *guard = Some(Cache { checked: Instant::now(), mtime, color });
    color
}
pub fn omarchy_colors() -> std::path::PathBuf {
    harf_core::paths::home().join(".local/state/omarchy/current/theme/colors.toml")
}

/// How things that float come and go: they slide a little and fade.
pub fn rise(y: f32) -> rune::Transition {
    rune::Transition::offset(0.0, y).combined(rune::Transition::opacity())
}
