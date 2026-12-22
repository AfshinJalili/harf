//! What was dictated: find it, copy it, paste it, try it again.

use harf_core::history::{Entry, Status};
use harf_core::ipc::Request;
use rune::{Cursor, El, col, el, icon, row, text};
use rune_kit::{Button, ButtonVariant, ControlSize, Kit, TextInput};

use crate::ui::parts::{button, card, icon_button, page};
use crate::ui::window::Ui;
use crate::ui::{Lang, icons};

pub fn view(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let about = if s.settings.history {
        match s.settings.history_days {
            0 => l
                .t(
                    "Your dictations stay on this computer until you delete them.",
                    "دیکته‌هایت تا وقتی پاکشان نکنی روی همین کامپیوتر می‌مانند.",
                )
                .to_owned(),
            d => l.with("Your dictations stay on this computer for {} days.", "دیکته‌هایت {} روز روی همین کامپیوتر می‌مانند.", d),
        }
    } else {
        l.t("History is off: new dictations aren't kept.", "تاریخچه خاموش است و دیکته‌های تازه نگه داشته نمی‌شوند.").to_owned()
    };
    let search = TextInput::new(&s.search)
        .label(l.t("Search your dictations", "جستجو در دیکته‌ها"))
        .placeholder(l.t("Search", "جستجو"))
        .leading(icon(&icons::SEARCH, 15.0).color(k.c.icon_muted))
        .on_edit(|s: &mut Ui| &mut s.search)
        .build(k)
        .key("search")
        .grow(1.0);
    let clear: El = if s.sure_clear {
        row()
            .key("sure")
            .gap(8.0)
            .child(button(k, "no", l.t("Keep them", "نگه دار"), ButtonVariant::Ghost, |s, _| s.sure_clear = false))
            .child(button(k, "yes", l.t("Delete all", "همه را پاک کن"), ButtonVariant::Danger, |s, _| s.clear_history()))
    } else {
        Button::new(l.t("Delete all…", "پاک کردن همه…"))
            .variant(ButtonVariant::Ghost)
            .control_size(ControlSize::Large)
            .disabled(s.history.is_empty())
            .on_press(|s: &mut Ui, _: &mut rune::Tx| s.sure_clear = true)
            .build(k)
            .key("clear")
    };
    let found = s.found();
    let list: El = if found.is_empty() {
        let (what, more) = if s.history.is_empty() {
            (
                l.t("Nothing here yet", "هنوز چیزی اینجا نیست"),
                l.t(
                    "What you dictate shows up here, also when it was pasted into the wrong place.",
                    "هرچه دیکته کنی اینجا می‌آید، حتی اگر جای اشتباهی چسبانده شده باشد.",
                ),
            )
        } else {
            (l.t("Nothing found", "چیزی پیدا نشد"), l.t("Try another word.", "کلمه‌ی دیگری را امتحان کن."))
        };
        col()
            .key("nothing")
            .w_full()
            .py(56.0)
            .gap(6.0)
            .items_center()
            .child(text(what).font(k.ty.body_medium).color(k.c.text_base))
            .child(text(more).font(k.ty.ui).color(k.c.text_muted).wrap().max_w(360.0).align(rune::Align::Center))
    } else {
        let mut out = col().key("days").w_full().gap(18.0);
        let mut day = String::new();
        let mut group: Option<El> = None;
        // Long histories show their newest; the rest is a search away.
        for e in found.iter().take(200) {
            let name = day_name(l, e.at);
            if name != day {
                if let Some(g) = group.take() {
                    out = out.child(g);
                }
                group = Some(
                    col()
                        .key(format!("day-{name}"))
                        .w_full()
                        .gap(8.0)
                        .child(text(name.clone()).font(k.ty.ui_medium).color(k.c.text_muted).px(2.0)),
                );
                day = name;
            }
            group = group.map(|g| g.child(entry(s, k, e)));
        }
        out.child(group.unwrap_or_else(el))
    };
    page(k, l.t("History", "تاریخچه"), &about, vec![row().key("bar").w_full().gap(10.0).center_y().child(search).child(clear), list])
}

fn day_name(l: Lang, at: u64) -> String {
    let now = harf_core::paths::now_ms();
    let day = harf_core::stats::day;
    if day(at) == day(now) {
        l.t("Today", "امروز").into()
    } else if day(at) == day(now.saturating_sub(86_400_000)) {
        l.t("Yesterday", "دیروز").into()
    } else {
        l.digits(day(at).replace('-', "/"))
    }
}

fn entry(s: &Ui, k: &Kit, e: &Entry) -> El {
    let l = s.l;
    let open = s.open_entry.as_deref() == Some(&e.id);
    let failed = e.status == Status::Failed;
    let t = harf_core::log::local(e.at);
    let mut about = vec![l.digits(format!("{:02}:{:02}", t.tm_hour, t.tm_min))];
    if !e.app.is_empty() {
        about.push(app_name(&e.app));
    }
    about.push(l.with("{} s", "{} ثانیه", e.secs.round() as u32));
    let line = match e.status {
        Status::Working => text(l.t("Writing…", "می‌نویسم…")).color(k.c.text_muted),
        Status::Failed => text(l.t("This one didn't work out.", "این یکی به نتیجه نرسید.")).color(k.c.danger.fg),
        _ => text(e.text.clone()).color(k.c.text_base).dir_by_paragraph().selectable(true),
    };
    let line = line.key("text").font(k.ty.body).wrap();
    let line = if open { line } else { line.max_lines(3) };
    let id = |f: fn(&mut Ui, String)| {
        let id = e.id.clone();
        move |s: &mut Ui, _: &mut rune::Tx| f(s, id.clone())
    };
    let mut tools = row().key("tools").gap(2.0).center_y();
    if e.audio && e.status != Status::Working {
        tools = tools.child(icon_button(
            k,
            "retry",
            &icons::RETRY,
            l.t("Transcribe again", "دوباره بنویس"),
            id(|s, id| s.ask(Request::Retry { id })),
        ));
    }
    if !failed && e.status != Status::Working {
        let what = e.text.clone();
        tools = tools.child(icon_button(k, "copy", &icons::COPY, l.t("Copy", "کپی"), move |s, tx| {
            tx.copy(what.clone());
            s.say(s.l.t("Copied", "کپی شد"));
        }));
    }
    tools = tools.child(icon_button(k, "delete", &icons::TRASH, l.t("Delete", "پاک کردن"), id(|s, id| s.delete(&id))));
    let mut c = card(k).key(e.id.clone()).padding(14.0).gap(8.0).child(line).child(
        row()
            .key("foot")
            .w_full()
            .center_y()
            .gap(10.0)
            .child(text(about.join("  ·  ")).key("about").font(k.ty.small).color(k.c.text_faint).grow(1.0).truncate())
            .child(tools),
    );
    let more = failed || !e.heard.is_empty() || e.text.chars().count() > 220;
    if open {
        let mut d = col().key("details").w_full().gap(6.0).pt(4.0);
        if failed {
            d = d.child(text(reason(l, &e.error)).font(k.ty.ui).color(k.c.text_muted).wrap());
        }
        if !e.heard.is_empty() {
            d = d
                .child(text(l.t("As it was heard", "آن‌طور که شنیده شد")).font(k.ty.small_medium).color(k.c.text_faint))
                .child(text(e.heard.clone()).key("heard").font(k.ty.ui).color(k.c.text_muted).wrap().dir_by_paragraph().selectable(true));
        }
        if e.took > 0 {
            let engine = if e.engine == "online" { "Gemini" } else { l.t("this computer", "همین کامپیوتر") };
            let took = format!("{:.1}", f64::from(e.took) / 1000.0);
            let words = match l {
                Lang::En => format!("Written by {engine} in {took} s"),
                Lang::Fa => l.digits(format!("نوشته‌شده با {engine} در {took} ثانیه")),
            };
            d = d.child(text(words).font(k.ty.small).color(k.c.text_faint));
        }
        c = c.child(d);
    }
    if more {
        let id = e.id.clone();
        c = c
            .cursor(Cursor::Pointer)
            .on_press(move |s: &mut Ui| s.open_entry = if s.open_entry.as_deref() == Some(&id) { None } else { Some(id.clone()) });
    }
    c
}

/// `com.mitchellh.ghostty` as Ghostty, and a browser's `chrome-contacts.google.com__-Default` as Google Contacts.
pub fn app_name(class: &str) -> String {
    let big = |w: &str| {
        let mut c = w.chars();
        c.next().map_or_else(String::new, |f| f.to_uppercase().chain(c).collect::<String>())
    };
    let web = ["chrome-", "chromium-", "brave-", "msedge-", "vivaldi-"].iter().find_map(|b| class.strip_prefix(b)?.split_once("__"));
    if let Some((site, path)) = web {
        let mut names: Vec<&str> = site.split('.').collect();
        names.pop();
        names.retain(|n| !matches!(*n, "www" | "web" | "app"));
        if !names.is_empty() {
            return names.iter().rev().map(|n| big(n)).collect::<Vec<_>>().join(" ");
        }
        // A page on this computer.
        if let Some(page) = path.split(".htm").next().and_then(|p| p.rsplit('_').next()).filter(|p| !p.is_empty()) {
            return big(page);
        }
    }
    big(class.rsplit('.').find(|p| !matches!(p.to_lowercase().as_str(), "desktop" | "app" | "client" | "")).unwrap_or(class))
}

/// Why it failed, for people.
fn reason(l: Lang, error: &str) -> String {
    let known = [
        ("API key was refused", l.t("Gemini refused the API key.", "Gemini کلید API را نپذیرفت.")),
        ("quota", l.t("The API key's quota is used up.", "سهمیه‌ی کلید API تمام شده است.")),
        (
            "network",
            l.t(
                "Gemini couldn't be reached. The recording is kept, so you can try again.",
                "دسترسی به Gemini ممکن نشد. صدا نگه داشته شده و می‌توانی دوباره امتحان کنی.",
            ),
        ),
        (
            "interrupted",
            l.t("Harf stopped before it was written. The recording is kept.", "حرف پیش از نوشتن بسته شد. صدا نگه داشته شده است."),
        ),
        ("no speech model", l.t("The speech model wasn't there.", "مدل گفتار در دسترس نبود.")),
    ];
    known.iter().find(|(e, _)| error.contains(e)).map_or_else(|| error.to_owned(), |(_, t)| (*t).to_owned())
}

#[cfg(test)]
mod tests {
    #[test]
    fn names_apps_as_people_do() {
        for (class, name) in [
            ("com.mitchellh.ghostty", "Ghostty"),
            ("foot", "Foot"),
            ("org.telegram.desktop", "Telegram"),
            ("chrome-web.telegram.org__k_-Default", "Telegram"),
            ("chrome-contacts.google.com__-Default", "Google Contacts"),
            ("brave-app.hey.com__-Profile_1", "Hey"),
            ("chrome-__home_me_mail.html-Default", "Mail"),
            ("chrome-", "Chrome-"),
        ] {
            assert_eq!(super::app_name(class), name, "{class}");
        }
    }
}
