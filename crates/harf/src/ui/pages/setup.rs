//! The first run: five short steps to the first dictation.

use harf_core::settings::{Mode, UiLang};
use rune::{El, col, el, row, text};
use rune_kit::{Button, ButtonVariant, ControlSize, Kit};

use crate::platform::shortcuts::How;
use crate::ui::mark::{mark, meter};
use crate::ui::pages::{general, keys, speech};
use crate::ui::parts::{button, caps, card, segments};
use crate::ui::window::{Step, Ui};

pub fn view(s: &Ui, k: &Kit, layer: &mut Vec<El>) -> El {
    let l = s.l;
    let title = |a: &'static str, b: &'static str| {
        col()
            .key("title")
            .gap(8.0)
            .items_center()
            .child(
                text(a).role("heading").font(crate::ui::parts::big(k, 26.0, 680.0)).color(k.c.text_base).wrap().align(rune::Align::Center),
            )
            .child(text(b).key("about").font(k.ty.body).color(k.c.text_muted).wrap().align(rune::Align::Center).max_w(460.0))
    };
    let body = match s.step {
        Step::Welcome => vec![
            mark(84.0, k.c.text_base, k.c.bg_accent),
            title(
                l.t("Speak. It's written.", "بگو تا نوشته شود."),
                l.t(
                    "Hold a key in any app, talk, and let go. Harf writes what you said where your cursor is.",
                    "در هر برنامه‌ای کلیدی را نگه دار، حرف بزن و رها کن. حرف همان‌جا که نشانگر است می‌نویسد.",
                ),
            ),
            segments(
                k,
                "ui-language",
                l.t("Language", "زبان برنامه"),
                &["English", "فارسی"],
                usize::from(l == crate::ui::Lang::Fa),
                |s, i| s.change(|x| x.ui_language = [UiLang::En, UiLang::Fa][i]),
            ),
        ],
        Step::Engine => {
            let need = if s.settings.mode == Mode::Local { speech::files(s, k) } else { speech::key(s, k) };
            vec![
                title(
                    l.t("Where should it listen?", "کجا گوش کند؟"),
                    l.t("You can change this whenever you like, or per app.", "هر وقت خواستی، یا برای هر برنامه، می‌توانی عوضش کنی."),
                ),
                speech::engines(s, k),
                speech::languages(s, k, layer),
                need,
            ]
        }
        Step::Microphone => vec![
            title(
                l.t("Say hello", "سلام کن"),
                if s.mic_trouble {
                    l.t("This microphone can't be opened. Choose another one.", "این میکروفون باز نمی‌شود. یکی دیگر انتخاب کن.")
                } else if s.mic_heard {
                    l.t("Harf hears you well.", "حرف صدایت را خوب می‌شنود.")
                } else {
                    l.t("The bars should jump when you talk.", "وقتی حرف می‌زنی میله‌ها باید بالا و پایین بروند.")
                },
            ),
            card(k).key("hear").py(44.0).items_center().child(meter(&s.meter, k.c.text_base, k.c.bg_accent)),
            row().key("choose").justify_center().child(general::microphones(s, k, layer)),
        ],
        Step::Keys => {
            let mut v = vec![
                title(
                    l.t("Choose your key", "کلیدت را انتخاب کن"),
                    if s.shortcuts.how == How::Portal {
                        l.t("Your desktop may ask whether Harf can have it.", "شاید میزکارت بپرسد که حرف اجازه‌اش را دارد یا نه.")
                    } else {
                        l.t(
                            "Right Ctrl is a good one: it's under your hand and rarely used.",
                            "Ctrl راست انتخاب خوبی است: زیر دستت است و کمتر استفاده می‌شود.",
                        )
                    },
                ),
                keys::dictate(s, k),
            ];
            v.extend(keys::warning(s, k));
            v
        }
        Step::Done => vec![
            mark(64.0, k.c.text_base, k.c.bg_accent),
            title(
                l.t("That's it", "تمام شد"),
                l.t("Click into any text field, hold your key and talk.", "در هر جای نوشتنی کلیک کن، کلیدت را نگه دار و حرف بزن."),
            ),
            caps(k, &s.settings.shortcut),
        ],
    };
    let steps = Step::ALL.iter().map(|x| {
        let (w, ink) = if *x == s.step {
            (22.0, k.c.bg_accent)
        } else {
            (7.0, if (*x as usize) < s.step as usize { k.c.bg_accent.alpha(0.5) } else { k.c.layer_04 })
        };
        el().key(format!("step-{}", *x as usize)).size(w, 7.0).radius(3.5).fill(ink)
    });
    let first = s.step == Step::Welcome;
    let last = s.step == Step::Done;
    let ready = s.step != Step::Engine || s.ready();
    let next = Button::new(if last {
        l.t("Start", "شروع")
    } else if first {
        l.t("Set up", "راه‌اندازی")
    } else {
        l.t("Next", "بعدی")
    })
    .variant(ButtonVariant::Contrast)
    .control_size(ControlSize::ExtraLarge)
    .disabled(!ready)
    .on_press(|s: &mut Ui, _: &mut rune::Tx| if s.step == Step::Done { s.set_up_done() } else { s.go_to_step(s.step.next()) })
    .build(k)
    .key("next")
    .default_button();
    let mut left = row().key("left").w(150.0);
    if !first {
        left = left.child(button(k, "back", l.t("Back", "قبلی"), ButtonVariant::Ghost, |s, _| s.go_to_step(s.step.back())));
    }
    let mut right = row().key("right").w(150.0).justify_end().gap(8.0);
    if !ready {
        right = right.child(button(k, "later", l.t("Later", "بعداً"), ButtonVariant::GhostMuted, |s, _| s.go_to_step(s.step.next())));
    }
    col()
        .key("setup")
        .w_full()
        .h_full()
        .child(row().key("grab").w_full().h(28.0).window_drag())
        .child(
            col().key(format!("setup-{}", s.step as usize)).w_full().grow(1.0).min_h(0.0).scroll(rune::ScrollSpec::default()).child(
                col()
                    .key("middle")
                    .w_full()
                    .min_h_frac(1.0)
                    .items_center()
                    .justify_center()
                    .px(40.0)
                    .py(24.0)
                    .child(col().key("steps").w_full().max_w(600.0).gap(24.0).items_center().children(body)),
            ),
        )
        .child(
            row()
                .key("feet")
                .w_full()
                .h(76.0)
                .px(28.0)
                .center_y()
                .justify_between()
                .child(left)
                .child(row().key("dots").gap(6.0).center_y().children(steps))
                .child(right.child(next)),
        )
}
