//! Names and jargon to spell exactly.

use rune::{El, TextEdit, col, icon, row, text};
use rune_kit::{ButtonVariant, Field, Kit, TextInput};

use crate::ui::icons;
use crate::ui::parts::{button_with, card, group, icon_button, page};
use crate::ui::window::Ui;

pub fn view(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let field = |edit: &TextEdit, key: &'static str, label: &'static str, hint: &'static str, at: fn(&mut Ui) -> &mut TextEdit| {
        let input = TextInput::new(edit)
            .label(label)
            .placeholder(hint)
            .on_edit(at)
            .on_submit(|s: &mut Ui, _: &mut rune::Tx| s.add_word())
            .build(k)
            .key(key)
            .w_full();
        Field::new().label(label).control(input).build(k).grow(1.0)
    };
    let error = s.word_error.map(|e| match e {
        "long" => l.t("That's too long for a word.", "برای یک واژه زیادی بلند است."),
        "symbol" => l.t("A word can't start with # or contain \" = \".", "واژه نمی‌تواند با # شروع شود یا « = » داشته باشد."),
        _ => l.t("Write the word first.", "اول واژه را بنویس."),
    });
    let mut add = card(k).key("add").padding(16.0).gap(14.0).child(
        row()
            .key("fields")
            .w_full()
            .gap(12.0)
            .items_end()
            .child(field(&s.word, "word", l.t("Word", "واژه"), "Hyprland", |s| &mut s.word))
            .child(field(
                &s.heard,
                "heard",
                l.t("Often heard as (optional)", "معمولاً شنیده می‌شود (اختیاری)"),
                l.t("hyper land, high per land", "هایپرلند، هایپر لند"),
                |s| &mut s.heard,
            ))
            .child(button_with(k, "add-word", &icons::PLUS, l.t("Add", "افزودن"), ButtonVariant::Contrast, |s, _| s.add_word())),
    );
    if let Some(e) = error {
        add = add.child(text(e).key("error").role("alert").font(k.ty.ui).color(k.c.danger.fg));
    }
    let mut parts = vec![add];
    if s.words.is_empty() {
        parts.push(
            col().key("none").w_full().py(40.0).gap(6.0).items_center().child(icon(&icons::BOOK, 22.0).color(k.c.icon_faint)).child(
                text(l.t(
                    "Add the names you say often: people, projects, tools.",
                    "اسم‌هایی را که زیاد می‌گویی اضافه کن: آدم‌ها، پروژه‌ها، ابزارها.",
                ))
                .font(k.ty.ui)
                .color(k.c.text_muted)
                .wrap()
                .align(rune::Align::Center),
            ),
        );
    } else {
        let rows = s.words.iter().map(|w| {
            let own = w.written.clone();
            let mut r = row()
                .key(format!("word-{own}"))
                .w_full()
                .px(16.0)
                .h(46.0)
                .gap(12.0)
                .center_y()
                .child(text(w.written.clone()).font(k.ty.body_medium).color(k.c.text_base));
            r = r.child(
                text(if w.heard.is_empty() { String::new() } else { w.heard.join(l.t(", ", "، ")) })
                    .key("heard")
                    .font(k.ty.ui)
                    .color(k.c.text_faint)
                    .grow(1.0)
                    .truncate(),
            );
            r.child(icon_button(k, "remove", &icons::CLOSE, l.t("Remove", "حذف"), move |s, _| s.remove_word(&own)))
        });
        parts.push(group(k, "list", None, rows.collect()));
    }
    page(
        k,
        l.t("Words", "واژه‌ها"),
        l.t(
            "Names and terms to spell exactly. Both engines listen for them.",
            "نام‌ها و اصطلاح‌هایی که باید دقیق نوشته شوند. هر دو موتور به آن‌ها گوش می‌دهند.",
        ),
        parts,
    )
}
