//! The icon in the system tray.

use rune::{Tray, TrayEvent, TrayIcon, TrayItem, TraySpec};

use crate::dictation::Doing;
use crate::ui::Lang;

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Pick {
    /// The icon itself.
    Panel,
    Open,
    Toggle,
    PasteLast,
    Quit,
}

const SIZE: u32 = 44;

/// The small mark, drawn here: three bars on a 16-grid. While recording they swap, tall in the
/// middle, so the state shows without colour.
fn pixels(doing: Doing, light: bool) -> Vec<u8> {
    let ink: [u8; 3] = match doing {
        Doing::Recording | Doing::Working => [0x2B, 0xC8, 0xB7],
        _ if light => [0x1A, 0x1F, 0x26],
        _ => [0xF6, 0xF3, 0xEC],
    };
    let bars: [(f32, f32); 3] =
        if doing == Doing::Recording { [(4.5, 7.0), (1.5, 13.0), (4.5, 7.0)] } else { [(1.5, 13.0), (5.5, 5.0), (1.5, 13.0)] };
    let fade = if doing == Doing::Off { 0.4 } else { 1.0 };
    let k = SIZE as f32 / 16.0;
    let mut out = Vec::with_capacity((SIZE * SIZE * 4) as usize);
    for y in 0..SIZE {
        for x in 0..SIZE {
            let (px, py) = ((x as f32 + 0.5) / k, (y as f32 + 0.5) / k);
            // How deep inside a rounded bar this pixel is, in pixels: its coverage at the edge.
            let inside = bars.iter().enumerate().map(|(i, (top, h))| {
                let cx = 3.25 + 4.75 * i as f32;
                let cy = py.clamp(top + 1.5, top + h - 1.5);
                (1.5 - (px - cx).hypot(py - cy)) * k + 0.5
            });
            let a = inside.fold(0.0f32, f32::max).clamp(0.0, 1.0) * fade;
            out.extend([ink[0], ink[1], ink[2], (a * 255.0) as u8]);
        }
    }
    out
}

fn icon(doing: Doing, light: bool) -> TrayIcon {
    TrayIcon::rgba(SIZE, SIZE, pixels(doing, light))
}

fn menu(l: Lang, enabled: bool) -> Vec<TrayItem> {
    let action = |id: &str, label: &str| TrayItem::Action { id: id.into(), label: label.into(), enabled: true };
    vec![
        action("open", l.t("Open Harf", "باز کردن حرف")),
        TrayItem::Separator,
        TrayItem::Check { id: "toggle".into(), label: l.t("Dictation", "دیکته").into(), enabled: true, checked: enabled },
        action("paste-last", l.t("Paste the last dictation again", "چسباندن دوباره‌ی آخرین دیکته")),
        TrayItem::Separator,
        action("quit", l.t("Quit", "خروج")),
    ]
}

pub struct Icon {
    tray: Tray,
    light: bool,
}

impl Icon {
    pub fn new(l: Lang, enabled: bool, light: bool, on: impl Fn(Pick) + Send + Sync + 'static) -> Option<Self> {
        let spec = TraySpec::new(crate::APP_ID, "Harf", icon(if enabled { Doing::Idle } else { Doing::Off }, light))
            .tooltip("Harf")
            .menu(menu(l, enabled));
        let tray = Tray::new(spec, move |e| match e {
            TrayEvent::Activate { .. } => on(Pick::Panel),
            TrayEvent::Menu(id) => match id.as_str() {
                "open" => on(Pick::Open),
                "toggle" => on(Pick::Toggle),
                "paste-last" => on(Pick::PasteLast),
                "quit" => on(Pick::Quit),
                _ => {}
            },
            _ => {}
        });
        match tray {
            Ok(tray) => Some(Self { tray, light }),
            Err(e) => {
                harf_core::log!("tray: {e}");
                None
            }
        }
    }
    pub fn doing(&self, l: Lang, doing: Doing) {
        let _ = self.tray.set_icon(icon(doing, self.light));
        self.tray.set_tooltip(match doing {
            Doing::Idle => l.t("Harf: ready", "حرف: آماده"),
            Doing::Recording => l.t("Harf: listening", "حرف: می‌شنوم"),
            Doing::Working => l.t("Harf: writing", "حرف: می‌نویسم"),
            Doing::Off => l.t("Harf: off", "حرف: خاموش"),
        });
    }
    pub fn settings(&self, l: Lang, enabled: bool) {
        self.tray.set_menu(menu(l, enabled));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn the_icon_shows_the_state() {
        let at = |p: &[u8], x: u32, y: u32| p[((y * SIZE + x) * 4 + 3) as usize];
        let idle = pixels(Doing::Idle, false);
        let mid = (3.25 * SIZE as f32 / 16.0) as u32;
        assert_eq!((at(&idle, mid, SIZE / 2), at(&idle, 0, 0)), (255, 0));
        assert!(at(&pixels(Doing::Off, false), mid, SIZE / 2) < 120);
        assert_ne!(pixels(Doing::Recording, false), idle);
    }
}
