//! The shortcuts.

use harf_core::settings::Trigger;
use rune::{El, Key, col, el, icon, row, text};
use rune_kit::{ButtonVariant, Kit};

use crate::gesture::Kind;
use crate::platform::shortcuts::{Bad, How, Shortcut};
use crate::ui::icons;
use crate::ui::parts::{button, caps, card, group, page, segments, setting};
use crate::ui::window::{Recorder, Ui};

/// A pressed key's name as shortcuts write it; None for modifiers and what can't be bound.
pub fn name(key: &Key) -> Option<String> {
    Some(match key {
        Key::Text(t) if t == " " => "Space".into(),
        Key::Text(t) if t.chars().count() == 1 && !t.chars().any(char::is_control) => unshifted(t).to_uppercase(),
        Key::Command(c) if *c == ' ' => "Space".into(),
        Key::Command(c) if !c.is_control() => unshifted(&c.to_string()).to_uppercase(),
        Key::Function(n) => format!("F{n}"),
        Key::Enter => "Enter".into(),
        Key::Tab => "Tab".into(),
        Key::Backspace => "Backspace".into(),
        Key::Delete => "Delete".into(),
        Key::Insert => "Insert".into(),
        Key::Home => "Home".into(),
        Key::End => "End".into(),
        Key::PageUp => "Page Up".into(),
        Key::PageDown => "Page Down".into(),
        Key::Up => "Up".into(),
        Key::Down => "Down".into(),
        Key::Left => "Left".into(),
        Key::Right => "Right".into(),
        Key::Pause => "Pause".into(),
        Key::ScrollLock => "Scroll Lock".into(),
        Key::PrintScreen => "Print".into(),
        Key::ContextMenu => "Menu".into(),
        _ => return None,
    })
}
/// Shift+1 arrives as "!" on a US layout, but the key is 1.
fn unshifted(t: &str) -> String {
    const PAIRS: &str = "!1@2#3$4%5^6&7*8(9)0_-+={[}]|\\:;\"'<,>.?/~`";
    let chars: Vec<char> = PAIRS.chars().collect();
    let c = t.chars().next().unwrap_or(' ');
    chars.chunks(2).find(|p| p[0] == c).map_or(c, |p| p[1]).to_string()
}
/// A modifier key's name when it's a shortcut by itself.
pub fn modifier(m: rune::Modifier) -> Option<&'static str> {
    use rune::Modifier::*;
    Some(match m {
        ShiftRight => "Right Shift",
        ControlLeft => "Left Ctrl",
        ControlRight => "Right Ctrl",
        AltLeft => "Left Alt",
        AltRight | AltGraph => "Right Alt",
        SuperLeft => "Left Super",
        SuperRight => "Right Super",
        _ => return None,
    })
}

pub fn view(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let mut parts = vec![dictate(s, k)];
    if let Some(w) = warning(s, k) {
        parts.push(w);
    }
    let again = if s.recorder == Some(Recorder::PasteLast) {
        recording(s, k)
    } else if s.settings.paste_last_shortcut.is_empty() {
        button(k, "set-paste", l.t("Set", "تعیین"), ButtonVariant::Ghost, |s, _| s.record(Recorder::PasteLast))
    } else {
        row()
            .key("paste-keys")
            .gap(10.0)
            .center_y()
            .child(caps(k, &s.settings.paste_last_shortcut))
            .child(button(k, "set-paste", l.t("Change", "تغییر"), ButtonVariant::Ghost, |s, _| s.record(Recorder::PasteLast)))
            .child(button(k, "no-paste", l.t("Remove", "حذف"), ButtonVariant::GhostMuted, |s, _| {
                s.change(|x| x.paste_last_shortcut.clear())
            }))
    };
    let mut more = vec![setting(k, "paste-last", l.t("Paste the last dictation again", "چسباندن دوباره‌ی آخرین دیکته"), "", again)];
    // Taking Escape from every app for a moment is something only Harf's own binds can do.
    if s.shortcuts.how == How::Bound {
        more.push(setting(
            k,
            "cancel",
            l.t("Cancel", "لغو"),
            l.t("While recording, throws the dictation away.", "هنگام ضبط، دیکته را دور می‌اندازد."),
            caps(k, "Esc"),
        ));
    }
    parts.push(group(k, "more", None, more));
    let command = |c: &'static str, what: &'static str| {
        row()
            .key(c)
            .w_full()
            .px(16.0)
            .h(42.0)
            .gap(16.0)
            .center_y()
            .child(text(c).font(k.ty.mono).color(k.c.text_base).selectable(true).w(190.0))
            .child(text(what).font(k.ty.ui).color(k.c.text_muted).grow(1.0).truncate())
    };
    parts.push(group(
        k,
        "commands",
        Some(l.t("Commands, for your own key bindings", "دستورها، برای کلیدهای دلخواه خودت")),
        vec![
            command("harf toggle", l.t("Start, or stop and write", "شروع، یا پایان و نوشتن")),
            command("harf start", l.t("Start recording", "شروع ضبط")),
            command("harf stop", l.t("Stop and write", "پایان و نوشتن")),
            command("harf cancel", l.t("Throw it away", "دور انداختن")),
            command("harf panel", l.t("Open the small panel", "باز کردن پنل کوچک")),
        ],
    ));
    page(k, l.t("Shortcut", "کلید میان‌بر"), l.t("Works everywhere while Harf runs.", "تا وقتی حرف روشن است همه‌جا کار می‌کند."), parts)
}

fn recording(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let mut c = col().key("recording").gap(4.0).items_end().child(
        row().key("wait").h(34.0).px(14.0).radius(9.0).gap(8.0).center().border(1.5, k.c.bg_accent).fill(k.c.bg_accent.alpha(0.1)).child(
            text(s.recorder_alone.map_or_else(|| l.t("Press the keys…", "کلیدها را بزن…").to_owned(), |a| format!("{a}…")))
                .font(k.ty.ui_medium)
                .color(k.c.text_accent),
        ),
    );
    let note = match s.recorder_error {
        Some(Bad::Bare) => {
            Some(l.t("Add Ctrl, Alt or Super: this key is for typing.", "کلید Ctrl یا Alt یا Super را هم بزن؛ این کلید برای تایپ است."))
        }
        Some(Bad::Alone) => {
            Some(l.t("Here it takes another key too, like Ctrl+Alt+Space.", "اینجا کلید دیگری هم لازم دارد، مثل Ctrl+Alt+Space."))
        }
        Some(Bad::Unknown) => Some(l.t("That key can't be used.", "این کلید قابل استفاده نیست.")),
        None => None,
    };
    if let Some(n) = note {
        c = c.child(text(n).key("note").role("alert").font(k.ty.small).color(k.c.danger.fg));
    }
    c
}

/// The dictation key, its way of working, and changing both. Setup shows this too.
pub fn dictate(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let control = if s.recorder == Some(Recorder::Dictate) {
        recording(s, k)
    } else {
        row().key("dictate-keys").gap(12.0).center_y().child(caps(k, &s.settings.shortcut)).child(button(
            k,
            "change",
            l.t("Change", "تغییر"),
            ButtonVariant::Ghost,
            |s, _| s.record(Recorder::Dictate),
        ))
    };
    let kind = s.settings.shortcut.parse::<Shortcut>().map_or(Kind::Key, |x| x.kind());
    let mut rows = vec![setting(k, "dictate", l.t("Dictate", "دیکته"), "", control)];
    let how = l.t("How it works", "روش کار");
    if kind != Kind::Key {
        rows.push(setting(
            k,
            "how",
            how,
            if kind == Kind::TappedModifier {
                l.t(
                    "Tap it to start, and again to finish. To hold a key instead, choose one like F9.",
                    "یک بار بزن تا شروع شود و دوباره بزن تا تمام شود. برای نگه داشتن، کلیدی مثل F9 انتخاب کن.",
                )
            } else {
                l.t(
                    "Hold it and talk. It still works in other shortcuts, like Ctrl+C.",
                    "نگهش دار و حرف بزن. در میان‌برهای دیگر مثل Ctrl+C هم مثل قبل کار می‌کند.",
                )
            },
            el(),
        ));
    } else {
        let now = match s.settings.trigger {
            Trigger::Smart => 0,
            Trigger::Hold => 1,
            Trigger::Tap => 2,
        };
        let about = [
            l.t(
                "Hold to talk, or tap to start and tap again to finish.",
                "نگه دار و حرف بزن، یا یک بار بزن تا شروع شود و دوباره بزن تا تمام شود.",
            ),
            l.t("Records while you hold it.", "تا وقتی نگهش داشته‌ای ضبط می‌کند."),
            l.t("Press to start, press again to finish.", "یک بار بزن تا شروع شود، دوباره بزن تا تمام شود."),
        ][now];
        rows.push(setting(
            k,
            "how",
            how,
            about,
            segments(
                k,
                "trigger",
                how,
                &[l.t("Both", "هر دو"), l.t("Hold", "نگه داشتن"), l.t("Tap", "زدن")],
                now,
                |s, i| s.change(|x| x.trigger = [Trigger::Smart, Trigger::Hold, Trigger::Tap][i]),
            ),
        ));
    }
    group(k, "dictation", None, rows)
}

/// What stands in the way of the shortcut, if anything does.
pub fn warning(s: &Ui, k: &Kit) -> Option<El> {
    let l = s.l;
    let words = match (&s.shortcuts.how, &s.shortcuts.conflict, &s.shortcuts.error) {
        (_, _, Some(_)) => {
            l.t("Your desktop refused this shortcut. Choose another one.", "میزکارت این کلید را نپذیرفت. یکی دیگر انتخاب کن.").to_owned()
        }
        (_, Some(c), _) => {
            l.with("This key also does something else: {}. Both will happen.", "این کلید کار دیگری هم می‌کند: {}. هر دو انجام می‌شوند.", c)
        }
        (How::ByHand, ..) => l
            .t(
                "Harf can't set shortcuts on this desktop. Bind the commands below in its keyboard settings.",
                "حرف روی این میزکار نمی‌تواند میان‌بر بسازد. دستورهای پایین را در تنظیمات صفحه‌کلید آن وصل کن.",
            )
            .to_owned(),
        _ => return None,
    };
    Some(
        card(k).key("warning").role("alert").child(
            row()
                .w_full()
                .padding(14.0)
                .gap(12.0)
                .center_y()
                .child(icon(&icons::ALERT, 18.0).color(k.c.warning.fg))
                .child(text(words).font(k.ty.ui).color(k.c.text_base).wrap().grow(1.0).min_w(0.0)),
        ),
    )
}
