//! Where speech is recognized, in which languages, and what each engine needs.

use harf_core::models;
use harf_core::settings::Mode;
use rune::{Cursor, El, col, el, icon, row, text};
use rune_kit::{ButtonVariant, Kit, Progress, TextInput};

use crate::ui::parts::{button, button_with, card, group, icon_button, page, select, setting, tile, toggle};
use crate::ui::window::{KeyCheck, Ui};
use crate::ui::{Lang, icons};

pub fn view(s: &Ui, k: &Kit, layer: &mut Vec<El>) -> El {
    let l = s.l;
    let mut parts = vec![engines(s, k), languages(s, k, layer)];
    if s.settings.mode == Mode::Local {
        parts.extend(accurate(s, k));
        parts.push(files(s, k));
    } else {
        parts.push(key(s, k));
        parts.push(group(
            k,
            "online",
            None,
            vec![
                toggle(
                    k,
                    "cleanup",
                    l.t("Clean up the text", "مرتب کردن متن"),
                    l.t(
                        "A second, fast model fixes punctuation, half-spaces and technical terms.",
                        "یک مدل سریع دیگر نشانه‌گذاری، نیم‌فاصله و اصطلاح‌های فنی را درست می‌کند.",
                    ),
                    s.settings.cleanup,
                    |s| s.change(|x| x.cleanup = !x.cleanup),
                ),
                toggle(
                    k,
                    "context",
                    l.t("Tell it which window it's for", "گفتن نام پنجره"),
                    l.t(
                        "Sends the window's app and title, so names in it are spelled right.",
                        "نام برنامه و عنوان پنجره را می‌فرستد تا اسم‌های داخلش درست نوشته شوند.",
                    ),
                    s.settings.window_context,
                    |s| s.change(|x| x.window_context = !x.window_context),
                ),
                toggle(
                    k,
                    "fall-back",
                    l.t("Use this computer when Gemini can't be reached", "اگر Gemini در دسترس نبود، همین کامپیوتر بنویسد"),
                    if s.missing().is_empty() {
                        ""
                    } else {
                        l.t("Needs the local speech model.", "به مدل گفتار محلی نیاز دارد.")
                    },
                    s.settings.fall_back,
                    |s| s.change(|x| x.fall_back = !x.fall_back),
                ),
            ],
        ));
        if s.settings.fall_back && !s.missing().is_empty() {
            parts.push(files(s, k));
        }
    }
    page(
        k,
        l.t("Speech", "گفتار"),
        l.t("Where your voice becomes text, and in which languages.", "صدایت کجا و به چه زبان‌هایی متن می‌شود."),
        parts,
    )
}

/// The two engines, side by side. Setup shows them too.
pub fn engines(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let one = |key: &'static str, mode: Mode, glyph: &'static rune::Icon, name: &'static str, about: &'static str| {
        let on = s.settings.mode == mode;
        let ring = if on { (1.5, k.c.bg_accent) } else { (1.0, k.c.border_muted) };
        col()
            .key(key)
            .role("radio")
            .label(name)
            .checked(on)
            .focusable(true)
            .grow(1.0)
            .min_w(0.0)
            .padding(16.0)
            .gap(12.0)
            .radius(14.0)
            .fill(if on { k.c.layer_01.mix(k.c.bg_accent, if k.dark { 0.018 } else { 0.05 }) } else { k.c.layer_01 })
            .border(ring.0, ring.1)
            .hover(k.c.hover)
            .cursor(Cursor::Pointer)
            .on_press(move |s: &mut Ui| s.change(|x| x.mode = mode))
            .child(row().key("top").w_full().justify_between().child(tile(k, glyph, on)).child(if on {
                icon(&icons::CHECK, 18.0).color(k.c.text_accent)
            } else {
                el()
            }))
            .child(
                col()
                    .key("words")
                    .gap(4.0)
                    .child(text(name).font(k.ty.body_medium).color(k.c.text_base))
                    .child(text(about).font(k.ty.ui).color(k.c.text_muted).wrap()),
            )
    };
    row()
        .key("engines")
        .role("radiogroup")
        .label(l.t("Where speech is recognized", "محل تشخیص گفتار"))
        .w_full()
        .gap(12.0)
        .child(one(
            "local",
            Mode::Local,
            &icons::LAPTOP,
            l.t("On this computer", "روی همین کامپیوتر"),
            l.t("Private and offline. Your voice never leaves this computer.", "خصوصی و بدون اینترنت. صدایت از این کامپیوتر بیرون نمی‌رود."),
        ))
        .child(one(
            "online",
            Mode::Online,
            &icons::CLOUD,
            "Gemini",
            l.t(
                "Best at mixing languages and at technical terms. Uses your own API key.",
                "بهترین برای ترکیب زبان‌ها و اصطلاح‌های فنی. با کلید API خودت کار می‌کند.",
            ),
        ))
}

pub fn languages(s: &Ui, k: &Kit, layer: &mut Vec<El>) -> El {
    let l = s.l;
    let chips = s.settings.languages.iter().map(|code| {
        let own = code.clone();
        let mut c = row()
            .key(format!("lang-{code}"))
            .h(34.0)
            .pl(14.0)
            .pr(4.0)
            .gap(4.0)
            .radius(17.0)
            .center_y()
            .fill(k.c.layer_03)
            .child(text(l.name_of(code)).font(k.ty.ui_medium).color(k.c.text_base));
        c = if s.settings.languages.len() > 1 {
            c.child(icon_button(k, "remove", &icons::CLOSE, l.t("Remove", "حذف"), move |s, _| {
                let rest = s.settings.languages.iter().filter(|x| **x != own).cloned().collect();
                s.set_languages(rest);
            }))
        } else {
            c.pr(14.0)
        };
        c
    });
    let mut options: Vec<(String, String)> = models::languages()
        .into_iter()
        .filter(|c| !s.settings.languages.iter().any(|x| x == c))
        .map(|c| (c.to_owned(), l.name_of(c)))
        .collect();
    if l == Lang::En {
        options.sort_by(|a, b| a.1.cmp(&b.1));
    }
    let add = select(s, k, layer, "add-language", l.t("Add a language", "افزودن زبان"), &options, "", 170.0, |s, code| {
        let mut all = s.settings.languages.clone();
        all.push(code.into());
        s.set_languages(all);
    });
    let several = s.settings.languages.len() > 1;
    let hint = if several {
        l.t(
            "Harf hears which one you speak, also when you switch halfway.",
            "حرف خودش می‌فهمد به کدام زبان حرف می‌زنی، حتی اگر وسط حرف عوضش کنی.",
        )
    } else {
        l.t("Add every language you dictate in.", "همه‌ی زبان‌هایی را که با آن‌ها دیکته می‌کنی اضافه کن.")
    };
    card(k)
        .key("languages")
        .padding(16.0)
        .gap(12.0)
        .child(
            col()
                .gap(3.0)
                .child(text(l.t("Languages you speak", "زبان‌هایی که حرف می‌زنی")).font(k.ty.body_medium).color(k.c.text_base))
                .child(text(hint).key("hint").font(k.ty.ui).color(k.c.text_muted).wrap()),
        )
        .child(row().key("chips").w_full().flex_wrap().gap(8.0).center_y().children(chips).child(add))
}

fn mb(bytes: u64) -> String {
    format!("{:.0}", bytes as f64 / 1e6)
}

/// Fewer mistakes for more gigabytes.
fn accurate(s: &Ui, k: &Kit) -> Option<El> {
    let l = s.l;
    let models = s.accurate()?;
    let gb = format!("{:.1}", models.iter().map(|m| m.size).sum::<u64>() as f64 / 1e9);
    Some(group(
        k,
        "accurate",
        None,
        vec![toggle(
            k,
            "on",
            l.t("Accurate models", "مدل‌های دقیق"),
            &l.with(
                "About half the mistakes, and still on this computer. {} GB, best with a graphics card.",
                "خطای تقریباً نصف، باز هم روی همین کامپیوتر. {} گیگابایت، بهتر است کارت گرافیک داشته باشی.",
                gb,
            ),
            s.settings.accurate,
            |s| s.change(|x| x.accurate = !x.accurate),
        )],
    ))
}

/// The speech models these languages need, and getting them. Setup shows this too.
pub fn files(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let missing = s.wanted();
    if !missing.is_empty() {
        let (have, all) = s.progress();
        let trouble = missing.iter().find_map(|m| s.downloads.get(m.id).and_then(|d| d.trouble.clone()));
        let busy = s.downloading();
        let about = if busy {
            let a = l.digits(mb(have));
            match l {
                Lang::En => format!("{a} of {} MB", mb(all)),
                Lang::Fa => l.digits(format!("{a} از {} مگابایت", mb(all))),
            }
        } else if trouble.is_some() {
            l.t("The download stopped. It goes on where it was.", "دریافت قطع شد. از همان‌جا ادامه پیدا می‌کند.").into()
        } else {
            l.with(
                "One download of {} MB. After that it works without the internet.",
                "یک بار دریافت، {} مگابایت. بعد از آن بدون اینترنت کار می‌کند.",
                mb(all),
            )
        };
        let title = if s.missing().is_empty() {
            l.t("Accurate models", "مدل‌های دقیق")
        } else {
            l.t("Speech model", "مدل گفتار")
        };
        let act = if busy {
            button(k, "stop", l.t("Stop", "توقف"), ButtonVariant::Ghost, |s, _| s.stop_download())
        } else {
            button_with(
                k,
                "download",
                &icons::DOWNLOAD,
                if trouble.is_some() { l.t("Go on", "ادامه") } else { l.t("Download", "دریافت") },
                ButtonVariant::Contrast,
                |s, _| s.download(),
            )
        };
        let mut c = card(k).key("files").child(setting(k, "model", title, &about, act));
        if busy {
            c = c.child(
                el().key("bar").px(16.0).pb(16.0).child(
                    Progress::new(Some(have as f32 / all.max(1) as f32))
                        .height(6.0)
                        .color(k.c.bg_accent)
                        .label(l.t("Downloading", "در حال دریافت"))
                        .build(k)
                        .w_full(),
                ),
            );
        }
        return c;
    }
    let rows = models::pick(&s.settings.languages).into_iter().map(|(m, langs)| {
        let names: Vec<String> = langs.iter().map(|c| l.name_of(c)).collect();
        let done = row()
            .gap(6.0)
            .center_y()
            .child(icon(&icons::CHECK, 16.0).color(k.c.success.fg))
            .child(text(l.with("{} MB", "{} مگابایت", mb(m.size))).font(k.ty.ui).color(k.c.text_muted));
        setting(
            k,
            m.id,
            &names.join(l.t(" and ", " و ")),
            l.t("tinyasr, the recognizer Telegram uses on phones", "tinyasr، همان موتوری که تلگرام روی گوشی استفاده می‌کند"),
            done,
        )
    });
    let mut parts = vec![group(k, "models", Some(l.t("Speech model", "مدل گفتار")), rows.collect())];
    let needed: Vec<&str> = models::needed(&s.settings.languages).iter().map(|m| m.id).collect();
    let accurate = s.accurate().filter(|_| s.settings.accurate).unwrap_or_default();
    let spare: Vec<&models::Model> = models::ALL
        .iter()
        .chain(models::ACCURATE)
        .filter(|m| s.installed.contains(&m.id) && !needed.contains(&m.id) && !accurate.contains(m))
        .collect();
    if !spare.is_empty() {
        let rows = spare.into_iter().map(|m| {
            let names: Vec<String> = m.langs.iter().map(|c| l.name_of(c)).collect();
            setting(
                k,
                m.id,
                &names.join(l.t(", ", "، ")),
                "",
                button(k, "delete", l.t("Delete", "پاک کردن"), ButtonVariant::Ghost, move |s, _| s.delete_model(m)),
            )
        });
        parts.push(group(k, "spare", Some(l.t("Not in use", "بدون استفاده")), rows.collect()));
    }
    col().key("files").w_full().gap(22.0).children(parts)
}

/// The Gemini key. Setup shows this too.
pub fn key(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let title = l.t("Gemini API key", "کلید API برای Gemini");
    if s.has_key {
        let from_env = std::env::var("GEMINI_API_KEY").is_ok_and(|v| !v.trim().is_empty());
        let about = if from_env {
            l.t("Taken from GEMINI_API_KEY.", "از GEMINI_API_KEY خوانده شده.")
        } else {
            l.t("Saved on this computer. Only you can read it.", "روی همین کامپیوتر ذخیره شده و فقط خودت می‌توانی بخوانی‌اش.")
        };
        let act = if from_env {
            icon(&icons::CHECK, 18.0).color(k.c.success.fg)
        } else {
            button(k, "forget", l.t("Remove", "حذف"), ButtonVariant::Ghost, |s, _| s.forget_key())
        };
        return card(k).key("key").child(setting(k, "have-key", title, about, act));
    }
    let input = TextInput::new(&s.key)
        .label(title)
        .placeholder("AIza…")
        .secure()
        .on_edit(|s: &mut Ui| &mut s.key)
        .on_submit(|s: &mut Ui, _: &mut rune::Tx| s.save_key())
        .build(k)
        .key("api-key")
        .grow(1.0);
    let checking = s.key_check == KeyCheck::Checking;
    let mut c = card(k)
        .key("key")
        .padding(16.0)
        .gap(12.0)
        .child(
            col().gap(3.0).child(text(title).font(k.ty.body_medium).color(k.c.text_base)).child(
                text(l.t(
                    "Free to get. Google bills what goes over the free tier to you.",
                    "گرفتنش رایگان است. مصرف بیشتر از سهمیه‌ی رایگان را گوگل با خودت حساب می‌کند.",
                ))
                .font(k.ty.ui)
                .color(k.c.text_muted)
                .wrap(),
            ),
        )
        .child(row().key("entry").w_full().gap(10.0).center_y().dir(rune::Direction::Ltr).child(input).child(button(
            k,
            "save-key",
            if checking { l.t("Checking…", "بررسی…") } else { l.t("Save", "ذخیره") },
            ButtonVariant::Contrast,
            |s, _| s.save_key(),
        )));
    if let KeyCheck::Bad(e) = &s.key_check {
        use harf_core::engine::Error;
        let why = match e {
            Error::BadKey => {
                l.t("Gemini doesn't know this key. Check that you copied all of it.", "Gemini این کلید را نمی‌شناسد. مطمئن شو کامل کپی شده.")
            }
            Error::Network(_) => l.t(
                "Gemini couldn't be reached, so the key wasn't checked. It's saved.",
                "دسترسی به Gemini ممکن نشد و کلید بررسی نشد، ولی ذخیره شد.",
            ),
            Error::Quota => l.t("The key works, but its quota is used up right now.", "کلید درست است ولی سهمیه‌اش فعلاً تمام شده."),
            _ => l.t("Something went wrong. Try again.", "مشکلی پیش آمد. دوباره امتحان کن."),
        };
        c = c.child(text(why).key("why").role("alert").font(k.ty.ui).color(k.c.danger.fg).wrap());
    }
    c.child(
        row()
            .key("get")
            .gap(6.0)
            .center_y()
            .role("link")
            .label(l.t("Get a key at Google AI Studio", "گرفتن کلید از Google AI Studio"))
            .focusable(true)
            .cursor(Cursor::Pointer)
            .on_press(|_: &mut Ui, tx: &mut rune::Tx| {
                let _ = tx.open_url("https://aistudio.google.com/apikey");
            })
            .child(text(l.t("Get a key at Google AI Studio", "گرفتن کلید از Google AI Studio")).font(k.ty.ui_medium).color(k.c.text_accent))
            .child(icon(&icons::LINK, 13.0).color(k.c.text_accent)),
    )
}
