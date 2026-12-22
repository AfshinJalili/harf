//! What happens to the words before they land, and how they land.

use harf_core::settings::{AppRule, Digits, Insert, Mode};
use rune::{El, col, row};
use rune_kit::{ButtonVariant, Kit};

use crate::ui::icons;
use crate::ui::pages::history::app_name;
use crate::ui::parts::{button_with, group, icon_button, page, segments, select, setting, toggle};
use crate::ui::window::Ui;

pub fn view(s: &Ui, k: &Kit, layer: &mut Vec<El>) -> El {
    let l = s.l;
    let x = &s.settings;
    let mut tidy = vec![
        toggle(k, "fillers", l.t("Drop \"um\" and \"uh\"", "حذف «اِ» و «اوم»"), "", x.drop_fillers, |s| {
            s.change(|x| x.drop_fillers = !x.drop_fillers)
        }),
        toggle(
            k,
            "spoken",
            l.t("Spoken line breaks and marks", "نشانه‌ها و سطرهای گفتنی"),
            l.t("Say \"new line\", \"new paragraph\" or \"question mark\".", "بگو «خط جدید»، «پاراگراف جدید» یا «علامت سوال»."),
            x.spoken_punctuation,
            |s| s.change(|x| x.spoken_punctuation = !x.spoken_punctuation),
        ),
    ];
    if x.languages.iter().any(|c| harf_core::lang::base(c) == "fa") {
        tidy.push(toggle(
            k,
            "zwnj",
            l.t("Persian half-spaces", "نیم‌فاصله"),
            l.t("Writes می‌خوام, not می خوام.", "«می‌خوام» می‌نویسد، نه «می خوام»."),
            x.half_spaces,
            |s| s.change(|x| x.half_spaces = !x.half_spaces),
        ));
        let now = match x.digits {
            Digits::Auto => 0,
            Digits::Latin => 1,
            Digits::Persian => 2,
        };
        tidy.push(setting(
            k,
            "digits",
            l.t("Digits", "رقم‌ها"),
            "",
            segments(k, "digits-pick", l.t("Digits", "رقم‌ها"), &[l.t("As heard", "خودکار"), "123", "۱۲۳"], now, |s, i| {
                s.change(|x| x.digits = [Digits::Auto, Digits::Latin, Digits::Persian][i])
            }),
        ));
    }
    let land = vec![
        setting(
            k,
            "insert",
            l.t("When the text is ready", "وقتی متن آماده شد"),
            "",
            segments(
                k,
                "insert-pick",
                l.t("When the text is ready", "وقتی متن آماده شد"),
                &[l.t("Paste it", "بچسبان"), l.t("Only copy it", "فقط کپی کن")],
                usize::from(x.insert == Insert::Clipboard),
                |s, i| s.change(|x| x.insert = [Insert::Paste, Insert::Clipboard][i]),
            ),
        ),
        toggle(
            k,
            "restore",
            l.t("Put the clipboard back after pasting", "برگرداندن کلیپ‌بورد بعد از چسباندن"),
            "",
            x.restore_clipboard,
            |s| s.change(|x| x.restore_clipboard = !x.restore_clipboard),
        ),
        toggle(
            k,
            "space",
            l.t("Add a space after the text", "یک فاصله بعد از متن"),
            l.t("Handy for one sentence after another.", "برای وقتی که چند جمله پشت سر هم می‌گویی."),
            x.trailing_space,
            |s| s.change(|x| x.trailing_space = !x.trailing_space),
        ),
    ];
    page(
        k,
        l.t("Text", "متن"),
        l.t(
            "What happens to your words before they land, and how they land.",
            "پیش از رسیدن متن چه اتفاقی برایش می‌افتد و چطور به مقصد می‌رسد.",
        ),
        vec![
            group(k, "tidy", Some(l.t("Tidying", "مرتب‌سازی")), tidy),
            group(k, "land", Some(l.t("Inserting", "درج")), land),
            apps(s, k, layer),
        ],
    )
}

/// Different settings in some apps.
fn apps(s: &Ui, k: &Kit, layer: &mut Vec<El>) -> El {
    let l = s.l;
    let mut rows: Vec<El> = Vec::new();
    for (i, r) in s.settings.apps.iter().enumerate() {
        let now = if r.off {
            3
        } else {
            match r.mode {
                None => 0,
                Some(Mode::Local) => 1,
                Some(Mode::Online) => 2,
            }
        };
        let pick = segments(
            k,
            &format!("rule-{i}"),
            &app_name(&r.app),
            &[l.t("As usual", "مثل همیشه"), l.t("Here", "همین‌جا"), "Gemini", l.t("Off", "خاموش")],
            now,
            move |s, n| {
                s.change(|x| {
                    if let Some(r) = x.apps.get_mut(i) {
                        (r.off, r.mode) = (n == 3, [None, Some(Mode::Local), Some(Mode::Online), None][n]);
                    }
                });
            },
        );
        let app = r.app.clone();
        rows.push(setting(
            k,
            &format!("app-{}", r.app),
            &app_name(&r.app),
            "",
            row().gap(6.0).center_y().child(pick).child(icon_button(k, "remove", &icons::CLOSE, l.t("Remove", "حذف"), move |s, _| {
                s.change(|x| x.apps.retain(|r| r.app != app))
            })),
        ));
    }
    // The apps someone dictated into are the ones worth a rule.
    let mut seen: Vec<(String, String)> = Vec::new();
    for e in s.history.iter() {
        if !e.app.is_empty() && s.settings.rule(&e.app).is_none() && !seen.iter().any(|(a, _)| *a == e.app) && seen.len() < 20 {
            seen.push((e.app.clone(), app_name(&e.app)));
        }
    }
    let add = if seen.is_empty() {
        button_with(k, "add-app", &icons::PLUS, l.t("Add an app", "افزودن برنامه"), ButtonVariant::Ghost, |s, _| {
            s.say(s.l.t("Dictate into the app once, then it's listed here.", "یک بار در آن برنامه دیکته کن تا اینجا بیاید."))
        })
    } else {
        select(s, k, layer, "add-app", l.t("Add an app", "افزودن برنامه"), &seen, "", 190.0, |s, app| {
            s.change(|x| x.apps.push(AppRule { app: app.into(), ..Default::default() }))
        })
    };
    rows.push(setting(
        k,
        "add-row",
        l.t("Another app", "یک برنامه‌ی دیگر"),
        l.t("Use another engine there, or switch Harf off.", "موتور دیگری در آن استفاده کن یا حرف را در آن خاموش کن."),
        add,
    ));
    col().key("apps").w_full().child(group(k, "rules", Some(l.t("In some apps", "در بعضی برنامه‌ها")), rows))
}
