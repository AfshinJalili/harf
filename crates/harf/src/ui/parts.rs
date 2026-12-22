//! Pieces the pages are made of.

use rune::{Cursor, El, Icon, Tx, col, el, icon, row, text};
use rune_kit::{Button, ButtonVariant, ControlSize, IconButton, IconButtonVariant, Kit, Select, Switch};

use super::window::Ui;

pub const WIDTH: f32 = 640.0;

/// The body face, larger.
pub fn big(k: &Kit, size: f32, weight: f32) -> rune::TextStyle {
    rune::TextStyle { size, weight, line_height: size * 1.3, tracking: -0.012 * size, ..k.ty.body_medium }
}

/// A page: its title, one line about it, and what's on it.
pub fn page(k: &Kit, title: &str, about: &str, parts: Vec<El>) -> El {
    let head = col()
        .key("head")
        .gap(4.0)
        .child(text(title.to_owned()).key("title").role("heading").font(crate::ui::parts::big(k, 22.0, 650.0)).color(k.c.text_base))
        .child(text(about.to_owned()).key("about").font(k.ty.body).color(k.c.text_muted).wrap());
    col().key("page").w_full().max_w(WIDTH).gap(22.0).child(head).children(parts)
}

pub fn card(k: &Kit) -> El {
    col().w_full().radius(14.0).fill(k.c.layer_01).border(1.0, k.c.border_muted)
}

/// Settings that belong together, with a line between them.
pub fn group(k: &Kit, key: &str, title: Option<&str>, rows: Vec<El>) -> El {
    let mut c = card(k).key("rows");
    for (i, r) in rows.into_iter().enumerate() {
        if i > 0 {
            c = c.child(el().key(format!("line-{i}")).h(1.0).mx(16.0).fill(k.c.border_muted));
        }
        c = c.child(r);
    }
    let mut g = col().key(key.to_owned()).w_full().gap(8.0);
    if let Some(t) = title {
        g = g.child(label(k, t));
    }
    g.child(c)
}
pub fn label(k: &Kit, t: &str) -> El {
    text(t.to_owned()).font(k.ty.ui_medium).color(k.c.text_muted).px(2.0)
}

fn words(k: &Kit, title: &str, about: &str) -> El {
    let mut w = col()
        .key("words")
        .grow(1.0)
        .min_w(0.0)
        .gap(3.0)
        .child(text(title.to_owned()).key("title").font(k.ty.body_medium).color(k.c.text_base).wrap());
    if !about.is_empty() {
        w = w.child(text(about.to_owned()).key("about").font(k.ty.ui).color(k.c.text_muted).wrap());
    }
    w
}

/// One setting: what it is, and the control for it.
pub fn setting(k: &Kit, key: &str, title: &str, about: &str, control: El) -> El {
    row().key(key.to_owned()).w_full().px(16.0).py(13.0).gap(20.0).center_y().child(words(k, title, about)).child(control)
}

/// A setting that's on or off. The whole row is the switch.
pub fn toggle(k: &Kit, key: &str, title: &str, about: &str, on: bool, f: impl Fn(&mut Ui) + Clone + 'static) -> El {
    // One switch for screen readers and the keyboard: the row.
    let switch = Switch::new(on).label(title).hide_label().build(k).key("switch").focusable(false).a11y_hidden();
    let words = row().key("said").grow(1.0).min_w(0.0).a11y_hidden().child(words(k, title, about));
    row()
        .key(key.to_owned())
        .role("switch")
        .label(title)
        .description(about)
        .checked(on)
        .focusable(true)
        .w_full()
        .px(16.0)
        .py(13.0)
        .gap(20.0)
        .center_y()
        .cursor(Cursor::Pointer)
        .on_press(f)
        .child(words)
        .child(switch)
}

pub fn button(k: &Kit, key: &str, words: &str, variant: ButtonVariant, f: impl Fn(&mut Ui, &mut Tx) + 'static) -> El {
    Button::new(words).variant(variant).control_size(ControlSize::Large).on_press(f).build(k).key(key.to_owned())
}
pub fn button_with(
    k: &Kit,
    key: &str,
    glyph: &'static Icon,
    words: &str,
    variant: ButtonVariant,
    f: impl Fn(&mut Ui, &mut Tx) + 'static,
) -> El {
    Button::new(words)
        .leading_with(move |c| icon(glyph, 15.0).color(c))
        .variant(variant)
        .control_size(ControlSize::Large)
        .on_press(f)
        .build(k)
        .key(key.to_owned())
}
pub fn icon_button(k: &Kit, key: &str, glyph: &'static Icon, help: &str, f: impl Fn(&mut Ui, &mut Tx) + 'static) -> El {
    IconButton::from_el_with(move |c| icon(glyph, 16.0).color(c))
        .variant(IconButtonVariant::GhostMuted)
        .label(help)
        .help(help)
        .side(30.0)
        .on_press(f)
        .build(k)
        .key(key.to_owned())
}

/// A choice from a list that opens. `options`: value and what's shown.
pub fn select(
    s: &Ui,
    k: &Kit,
    layer: &mut Vec<El>,
    key: &'static str,
    what: &str,
    options: &[(String, String)],
    current: &str,
    width: f32,
    f: impl Fn(&mut Ui, &str) + Clone + 'static,
) -> El {
    let shown: Vec<&str> = options.iter().map(|(_, l)| l.as_str()).collect();
    let now = options.iter().find(|(v, _)| v == current).map(|(_, l)| l.as_str());
    let values: Vec<(String, String)> = options.to_vec();
    Select::new(key, &shown)
        .label(what)
        .placeholder(what)
        .appearance(rune_kit::SelectAppearance::Field)
        .width(width)
        .max_height(320.0)
        .current(now)
        .open(s.open == Some(key))
        .on_toggle(move |s: &mut Ui| s.open = if s.open == Some(key) { None } else { Some(key) })
        .on_close(|s: &mut Ui| s.open = None)
        .on_choose(move |s: &mut Ui, label: &str, _: &mut Tx| {
            s.open = None;
            if let Some((v, _)) = values.iter().find(|(_, l)| l == label) {
                f(s, v);
            }
        })
        .build(k, layer)
}

/// A few choices side by side. `options`: what's shown, in order.
pub fn segments(k: &Kit, key: &str, what: &str, options: &[&str], current: usize, f: impl Fn(&mut Ui, usize) + Clone + 'static) -> El {
    let control = rune_kit::SegmentedControl::new(options, Some(current))
        .key(key)
        .label(what)
        .fit()
        .on_pick(move |s: &mut Ui, i, _: &mut Tx| f(s, i));
    (0..options.len()).fold(control, |c, i| c.segment_key(i, format!("{key}-{i}"))).build(k)
}

/// A keyboard key.
pub fn cap(k: &Kit, name: &str) -> El {
    row()
        .key(format!("cap-{name}"))
        .h(24.0)
        .px(8.0)
        .radius(6.0)
        .center()
        .fill(k.c.layer_03)
        .border(1.0, k.c.border_base)
        .child(text(name.to_owned()).font(k.ty.ui_medium).color(k.c.text_base))
}
/// `Super+Shift+V` as keys.
pub fn caps(k: &Kit, shortcut: &str) -> El {
    let names: Vec<&str> = match shortcut.strip_suffix("++") {
        Some(m) => m.split('+').chain(["+"]).collect(),
        None => shortcut.split('+').collect(),
    };
    row().key("caps").dir(rune::Direction::Ltr).gap(4.0).center_y().children(names.into_iter().map(|n| cap(k, n)))
}

/// An icon on a soft square.
pub fn tile(k: &Kit, glyph: &'static Icon, on: bool) -> El {
    let (back, ink) = if on { (k.c.bg_accent.alpha(0.16), k.c.text_accent) } else { (k.c.layer_03, k.c.icon_muted) };
    el().key("tile").size(36.0, 36.0).radius(10.0).center().fill(back).child(icon(glyph, 18.0).color(ink))
}
