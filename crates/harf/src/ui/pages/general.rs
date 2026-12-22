//! The microphone, sounds, looks and housekeeping.

use harf_core::settings::{PillPlace, Theme, UiLang};
use rune::{El, row};
use rune_kit::{Kit, Slider};

use crate::ui::mark::meter;
use crate::ui::parts::{group, page, segments, select, setting, toggle};
use crate::ui::window::Ui;

/// The microphones to choose from.
pub fn microphones(s: &Ui, k: &Kit, layer: &mut Vec<El>) -> El {
    let l = s.l;
    let default = s.sources.iter().find(|x| x.default).map_or_else(String::new, |x| format!(" ({})", x.label));
    let mut options = vec![(String::new(), format!("{}{default}", l.t("Default", "پیش‌فرض")))];
    options.extend(s.sources.iter().map(|x| (x.name.clone(), x.label.clone())));
    if !options.iter().any(|(n, _)| *n == s.settings.microphone) {
        options.push((s.settings.microphone.clone(), l.t("The one you chose (not connected)", "انتخاب تو (وصل نیست)").into()));
    }
    let now = s.settings.microphone.clone();
    select(s, k, layer, "microphone", l.t("Microphone", "میکروفون"), &options, &now, 280.0, |s, name| {
        s.change(|x| x.microphone = name.into());
        s.mic = None;
        s.listen();
    })
}

pub fn view(s: &Ui, k: &Kit, layer: &mut Vec<El>) -> El {
    let l = s.l;
    let x = &s.settings;
    let level = row().key("level").h(56.0).center().child(meter(&s.meter, k.c.icon_muted, k.c.bg_accent));
    let mic = vec![
        setting(
            k,
            "mic",
            l.t("Microphone", "میکروفون"),
            if s.mic_trouble { l.t("It can't be opened.", "باز نمی‌شود.") } else { "" },
            microphones(s, k, layer),
        ),
        setting(
            k,
            "level-row",
            l.t("Level", "بلندی صدا"),
            if s.mic_heard {
                l.t("Harf hears you well.", "حرف صدایت را خوب می‌شنود.")
            } else {
                l.t("Say something to check.", "چیزی بگو تا امتحان شود.")
            },
            level,
        ),
        toggle(k, "pause", l.t("Pause music while recording", "توقف موسیقی هنگام ضبط"), "", x.pause_media, |s| {
            s.change(|x| x.pause_media = !x.pause_media)
        }),
    ];
    let volume = Slider::new("volume", f32::from(x.sound_volume) / 100.0)
        .label(l.t("Volume", "بلندی"))
        .hide_label()
        .value_text(l.digits(format!("{}%", x.sound_volume)))
        .width(150.0)
        .on_change(|s: &mut Ui, v: f32, done: bool| {
            s.settings.sound_volume = (v * 100.0).round() as u8;
            if done {
                s.change(|_| {});
            }
        })
        .build(k);
    let feel = vec![
        toggle(
            k,
            "pill",
            l.t("Show the pill while you talk", "نمایش کادر هنگام حرف زدن"),
            l.t("Your voice, the words as they come, and what's happening.", "صدایت، کلمه‌ها همان‌طور که می‌آیند، و این‌که چه خبر است."),
            x.pill,
            |s| s.change(|x| x.pill = !x.pill),
        ),
        toggle(k, "live", l.t("Words in the pill", "کلمه‌ها داخل کادر"), "", x.live_words, |s| {
            s.change(|x| x.live_words = !x.live_words)
        }),
        setting(
            k,
            "place",
            l.t("Where", "جای آن"),
            "",
            segments(
                k,
                "place-pick",
                l.t("Where", "جای آن"),
                &[l.t("Bottom", "پایین"), l.t("Top", "بالا")],
                usize::from(x.pill_place == PillPlace::Top),
                |s, i| s.change(|x| x.pill_place = [PillPlace::Bottom, PillPlace::Top][i]),
            ),
        ),
        toggle(
            k,
            "sounds",
            l.t("Sounds", "صداها"),
            l.t("When it starts, when it stops, and when something goes wrong.", "وقتی شروع می‌شود، تمام می‌شود یا مشکلی پیش می‌آید."),
            x.sounds,
            |s| s.change(|x| x.sounds = !x.sounds),
        ),
        setting(k, "volume-row", l.t("Volume", "بلندی"), "", volume),
    ];
    let mut look = vec![
        setting(
            k,
            "language",
            l.t("Language", "زبان برنامه"),
            "",
            segments(
                k,
                "language-pick",
                l.t("Language", "زبان برنامه"),
                &[l.t("Automatic", "خودکار"), "English", "فارسی"],
                x.ui_language as usize,
                |s, i| s.change(|x| x.ui_language = [UiLang::System, UiLang::En, UiLang::Fa][i]),
            ),
        ),
        setting(
            k,
            "theme",
            l.t("Theme", "پوسته"),
            "",
            segments(
                k,
                "theme-pick",
                l.t("Theme", "پوسته"),
                &[l.t("Automatic", "خودکار"), l.t("Light", "روشن"), l.t("Dark", "تیره")],
                x.theme as usize,
                |s, i| s.change(|x| x.theme = [Theme::System, Theme::Light, Theme::Dark][i]),
            ),
        ),
    ];
    if crate::ui::omarchy_accent().is_some() {
        look.push(toggle(
            k,
            "omarchy",
            l.t("Colour from the Omarchy theme", "رنگ از پوسته‌ی Omarchy"),
            "",
            x.omarchy_accent,
            |s| s.change(|x| x.omarchy_accent = !x.omarchy_accent),
        ));
    }
    let keep =
        [(1u32, l.t("A day", "یک روز")), (7, l.t("A week", "یک هفته")), (30, l.t("A month", "یک ماه")), (0, l.t("For ever", "همیشه"))];
    let now = keep.iter().position(|(d, _)| *d == x.history_days).unwrap_or(2);
    let names: Vec<&str> = keep.iter().map(|(_, n)| *n).collect();
    let house = vec![
        toggle(k, "login", l.t("Start with the computer", "اجرا با روشن شدن کامپیوتر"), "", x.launch_at_login, |s| {
            s.change(|x| x.launch_at_login = !x.launch_at_login);
            let on = s.settings.launch_at_login;
            s.later(move || crate::platform::autostart::set(on), |_, ()| {});
        }),
        toggle(k, "tray", l.t("Icon in the tray", "آیکون در نوار سیستم"), "", x.tray, |s| s.change(|x| x.tray = !x.tray)),
        toggle(k, "history", l.t("Keep a history", "نگه داشتن تاریخچه"), "", x.history, |s| {
            s.change(|x| x.history = !x.history)
        }),
        setting(
            k,
            "keep",
            l.t("Keep it for", "مدت نگه‌داری"),
            "",
            segments(k, "keep-pick", l.t("Keep it for", "مدت نگه‌داری"), &names, now, move |s, i| {
                s.change(|x| x.history_days = [1, 7, 30, 0][i])
            }),
        ),
        toggle(
            k,
            "audio",
            l.t("Keep recordings too", "نگه داشتن صداها"),
            l.t("Otherwise only of dictations that failed.", "وگرنه فقط صدای دیکته‌هایی که به نتیجه نرسیده‌اند می‌ماند."),
            x.keep_audio,
            |s| s.change(|x| x.keep_audio = !x.keep_audio),
        ),
    ];
    page(
        k,
        l.t("General", "عمومی"),
        l.t("The microphone, sounds, looks and housekeeping.", "میکروفون، صداها، ظاهر و کارهای خانه."),
        vec![
            group(k, "mic-group", Some(l.t("Microphone", "میکروفون")), mic),
            group(k, "feel", Some(l.t("While you talk", "هنگام حرف زدن")), feel),
            group(k, "look", Some(l.t("Looks", "ظاهر")), look),
            group(k, "house", Some(l.t("Housekeeping", "نگه‌داری")), house),
        ],
    )
}
