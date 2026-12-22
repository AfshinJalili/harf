//! What Harf is, whether everything works, and where to look.

use rune::{Cursor, El, col, icon, row, text};
use rune_kit::{ButtonVariant, Kit, Spinner};

use crate::doctor::State;
use crate::ui::icons;
use crate::ui::mark::mark;
use crate::ui::parts::{button_with, card, group, page};
use crate::ui::window::Ui;

pub const HOME: &str = "https://github.com/AfshinJalili/harf";

pub fn view(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let name = card(k).key("name").padding(28.0).gap(16.0).items_center().child(mark(52.0, k.c.text_base, k.c.bg_accent)).child(
        col()
            .items_center()
            .gap(4.0)
            .child(text("Harf  حرف").font(crate::ui::parts::big(k, 20.0, 650.0)).color(k.c.text_base))
            .child(text(l.with("Version {}", "نسخه‌ی {}", env!("CARGO_PKG_VERSION"))).font(k.ty.ui).color(k.c.text_muted))
            .child(
                text(l.t(
                    "In Persian, \"harf\" means both speech and a letter of the alphabet.",
                    "«حرف» هم گفتار است و هم نشانه‌ی نوشتار: همان کاری که این برنامه می‌کند.",
                ))
                .font(k.ty.ui)
                .color(k.c.text_muted)
                .wrap()
                .align(rune::Align::Center)
                .max_w(380.0),
            ),
    );
    let checks = match &s.checks {
        None => card(k).key("checking").padding(20.0).items_center().child(Spinner::new().size(18.0).build(k)),
        Some(c) => group(
            k,
            "checks",
            None,
            c.iter()
                .map(|c| {
                    let (glyph, ink) = match c.state {
                        State::Good => (&icons::CHECK, k.c.success.fg),
                        State::Note => (&icons::INFO, k.c.warning.fg),
                        State::Bad => (&icons::ALERT, k.c.danger.fg),
                    };
                    row()
                        .key(c.id)
                        .w_full()
                        .px(16.0)
                        .py(11.0)
                        .gap(12.0)
                        .center_y()
                        .child(icon(glyph, 16.0).color(ink))
                        .child(text(l.t(c.name.0, c.name.1)).font(k.ty.body).color(k.c.text_base))
                        .child(text(c.what.clone()).key("what").font(k.ty.ui).color(k.c.text_muted).grow(1.0).min_w(0.0).wrap())
                })
                .collect(),
        ),
    };
    let link = |key: &'static str, name: &'static str, url: &'static str| {
        row()
            .key(key)
            .role("link")
            .label(name)
            .focusable(true)
            .w_full()
            .px(16.0)
            .h(44.0)
            .gap(12.0)
            .center_y()
            .justify_between()
            .cursor(Cursor::Pointer)
            .on_press(move |_: &mut Ui, tx: &mut rune::Tx| {
                let _ = tx.open_url(url);
            })
            .child(text(name).font(k.ty.body).color(k.c.text_base))
            .child(icon(&icons::LINK, 14.0).color(k.c.icon_muted))
    };
    page(
        k,
        l.t("About", "درباره"),
        l.t("Free software, under the GPL.", "نرم‌افزار آزاد، با مجوز GPL."),
        vec![
            name,
            col()
                .key("health")
                .w_full()
                .gap(10.0)
                .child(
                    row()
                        .w_full()
                        .justify_between()
                        .center_y()
                        .child(crate::ui::parts::label(k, l.t("Is everything working?", "همه‌چیز درست کار می‌کند؟")))
                        .child(button_with(
                            k,
                            "again",
                            &icons::RETRY,
                            l.t("Check again", "بررسی دوباره"),
                            ButtonVariant::GhostMuted,
                            |s, _| s.check_up(),
                        )),
                )
                .child(checks),
            group(
                k,
                "links",
                None,
                vec![
                    link("source", l.t("Source code and help", "کد منبع و راهنما"), HOME),
                    link(
                        "tinyasr",
                        l.t("tinyasr, the local speech recognizer", "tinyasr، موتور تشخیص گفتار محلی"),
                        "https://github.com/dkaraush/tinyasr",
                    ),
                    link(
                        "rune",
                        l.t("Rune, what this window is drawn with", "Rune، چیزی که این پنجره با آن کشیده شده"),
                        "https://github.com/anomalyco/rune",
                    ),
                ],
            ),
        ],
    )
}
