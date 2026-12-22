//! Whether everything is ready, a place to try it, and what it has done for you.

use harf_core::settings::{Mode, Trigger};
use rune::{El, TextEdit, col, el, row, text};
use rune_kit::{ButtonVariant, Kit, TextArea};

use crate::dictation::Doing;
use crate::gesture::Kind;

use crate::ui::mark::meter;
use crate::ui::parts::{button, caps, card, label, page, segments};
use crate::ui::window::{Page, Ui};

pub fn view(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    page(
        k,
        l.t("Speak. It's written.", "بگو تا نوشته شود."),
        l.t("Put the cursor in any app and use your shortcut.", "نشانگر را در هر برنامه‌ای بگذار و کلید میان‌برت را بزن."),
        vec![hero(s, k), trial(s, k), numbers(s, k)],
    )
}

fn hero(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let line = |a: &str, b: &str| {
        row()
            .key("line")
            .gap(8.0)
            .center_y()
            .child(text(a.to_owned()).font(k.ty.body).color(k.c.text_base))
            .child(caps(k, &s.settings.shortcut))
            .child(text(b.to_owned()).font(k.ty.body).color(k.c.text_base))
    };
    let kind = s.settings.shortcut.parse::<crate::platform::shortcuts::Shortcut>().map_or(Kind::Key, |x| x.kind());
    let tap = kind == Kind::TappedModifier || (kind == Kind::Key && s.settings.trigger == Trigger::Tap);
    let what = if !s.ready() {
        let (words, to) = match s.settings.mode {
            Mode::Local => (l.t("The speech model isn't here yet.", "مدل گفتار هنوز اینجا نیست."), l.t("Get it", "دریافت")),
            Mode::Online => (l.t("Gemini needs your API key.", "Gemini کلید API تو را لازم دارد."), l.t("Add it", "افزودن")),
        };
        row().key("setup").gap(14.0).center_y().child(text(words).font(k.ty.body).color(k.c.text_base)).child(button(
            k,
            "fix",
            to,
            ButtonVariant::Contrast,
            |s, _| s.go(Page::Speech),
        ))
    } else if !s.settings.enabled {
        row()
            .key("off")
            .gap(14.0)
            .center_y()
            .child(text(l.t("Dictation is switched off.", "دیکته خاموش است.")).font(k.ty.body).color(k.c.text_base))
            .child(button(k, "on", l.t("Switch on", "روشن کن"), ButtonVariant::Contrast, |s, _| s.change(|x| x.enabled = true)))
    } else {
        match (s.doing, tap) {
            (Doing::Recording, _) => {
                row().key("now").child(text(l.t("Listening…", "می‌شنوم…")).font(k.ty.body_medium).color(k.c.text_accent))
            }
            (Doing::Working, _) => row().key("now").child(text(l.t("Writing…", "می‌نویسم…")).font(k.ty.body_medium).color(k.c.text_accent)),
            (_, true) => line(l.t("Press", "کلید"), l.t("to start, and again to finish.", "را بزن تا شروع شود و دوباره بزن تا تمام شود.")),
            _ => line(l.t("Hold", "کلید"), l.t("and talk. Let go when you're done.", "را نگه دار و حرف بزن. وقتی تمام شد رها کن.")),
        }
    };
    let mode = segments(
        k,
        "mode",
        l.t("Where speech is recognized", "محل تشخیص گفتار"),
        &[l.t("On this computer", "روی همین کامپیوتر"), "Gemini"],
        usize::from(s.settings.mode == Mode::Online),
        |s, i| s.change(|x| x.mode = if i == 0 { Mode::Local } else { Mode::Online }),
    );
    card(k).key("hero").padding(28.0).gap(22.0).items_center().child(meter(&s.meter, k.c.text_base, k.c.bg_accent)).child(what).child(mode)
}

fn trial(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let area = TextArea::new(&s.trial)
        .label(l.t("Try it here", "همین‌جا امتحان کن"))
        .placeholder(l.t("Click here, use your shortcut and say something.", "اینجا کلیک کن، کلید میان‌بر را بزن و چیزی بگو."))
        .return_inserts_newline(true)
        .on_edit(|s: &mut Ui| &mut s.trial)
        .build(k)
        .key("trial")
        .min_h(84.0);
    let head = row().key("head").center_y().justify_between().child(label(k, l.t("Try it here", "همین‌جا امتحان کن")));
    let head = if s.trial.text.is_empty() {
        head
    } else {
        head.child(button(k, "empty", l.t("Clear", "پاک کردن"), ButtonVariant::GhostMuted, |s, _| s.trial = TextEdit::new("")))
    };
    col().key("trial-box").w_full().gap(8.0).child(head).child(area.w_full())
}

fn numbers(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let total = s.stats.total();
    let time = {
        let m = (total.saved() / 60.0).round() as u32;
        if m < 60 { l.with("{} min", "{} دقیقه", m) } else { l.with("{} h", "{} ساعت", format!("{:.1}", f64::from(m) / 60.0)) }
    };
    let number = |key: &'static str, value: String, what: &'static str| {
        card(k)
            .key(key)
            .grow(1.0)
            .padding(16.0)
            .gap(2.0)
            .child(text(value).font(crate::ui::parts::big(k, 24.0, 650.0)).color(k.c.text_base))
            .child(text(what).font(k.ty.ui).color(k.c.text_muted))
    };
    let days = s.stats.last(14, harf_core::paths::now_ms());
    let most = days.iter().map(|(_, d)| d.words).max().unwrap_or(0).max(1);
    let bars = days.iter().enumerate().map(|(i, (day, d))| {
        let h = if d.words == 0 { 3.0 } else { (56.0 * d.words as f32 / most as f32).max(6.0) };
        let today = i == days.len() - 1;
        let about = format!("{}: {}", l.digits(day.replace('-', "/")), l.with("{} words", "{} کلمه", d.words));
        col().key(format!("day-{i}")).grow(1.0).h(58.0).justify_end().help(about).child(el().key("bar").w_full().h(h).radius(3.0).fill(
            if d.words == 0 {
                k.c.layer_04
            } else if today {
                k.c.bg_accent
            } else {
                k.c.bg_accent.alpha(0.45)
            },
        ))
    });
    let chart = card(k)
        .key("chart")
        .padding(16.0)
        .gap(12.0)
        .child(text(l.t("Words a day, last two weeks", "کلمه در روز، دو هفته‌ی اخیر")).font(k.ty.ui).color(k.c.text_muted))
        .child(row().key("bars").w_full().gap(6.0).items_end().children(bars));
    col()
        .key("numbers")
        .w_full()
        .gap(12.0)
        .child(
            row()
                .key("totals")
                .w_full()
                .gap(12.0)
                .child(number("words", l.digits(group_digits(total.words)), l.t("words spoken", "کلمه گفته‌شده")))
                .child(number("saved", time, l.t("saved over typing", "زمان صرفه‌جویی")))
                .child(number("speed", l.digits(format!("{:.0}", total.wpm())), l.t("words a minute", "کلمه در دقیقه"))),
        )
        .child(chart)
}

/// 12345 as 12,345.
fn group_digits(n: u32) -> String {
    let s = n.to_string();
    s.as_bytes().rchunks(3).rev().map(|c| std::str::from_utf8(c).unwrap_or_default()).collect::<Vec<_>>().join(",")
}
