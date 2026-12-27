//! The tray panel: the last dictations and the switches people reach for most.

use std::sync::Arc;
use std::sync::mpsc::Sender;

use harf_core::history::{Entry, Status};
use harf_core::settings::{Mode, Settings};
use rune::{
    Align, Cursor, Cx, El, KeyPolicy, OverlayInput, OverlayOptions, OverlayPlacement, OverlaySpec, ScreenEdge, col, el, icon, row, text,
};
use rune_kit::{Kit, SegmentedControl, Switch};

use super::mark::mark;
use super::{Lang, icons, kit};
use crate::dictation::{Doing, Msg};

const WIDTH: f32 = 348.0;
const MARGIN: f32 = 14.0;
const HEIGHT: f32 = 560.0;
/// How many dictations fit.
const RECENT: usize = 5;

pub struct State {
    pub settings: Settings,
    pub history: Arc<Vec<Entry>>,
    pub doing: Doing,
    pub open: bool,
    /// The entry that was just copied.
    pub copied: Option<String>,
    pub ctl: Option<Sender<Msg>>,
    /// Closes the panel; opens the window on a page.
    pub close: Option<Arc<dyn Fn() + Send + Sync>>,
    pub window: Option<Arc<dyn Fn(Option<&'static str>) + Send + Sync>>,
}

pub fn blank() -> State {
    State {
        settings: Settings::default(),
        history: Arc::default(),
        doing: Doing::Idle,
        open: false,
        copied: None,
        ctl: None,
        close: None,
        window: None,
    }
}

impl State {
    fn change(&mut self, f: impl FnOnce(&mut Settings)) {
        f(&mut self.settings);
        if let Some(ctl) = &self.ctl {
            let _ = self.settings.save();
            let _ = ctl.send(Msg::Settings(self.settings.clone()));
        }
    }
    fn leave(&self) {
        if let Some(c) = &self.close {
            c();
        }
    }
    fn to_window(&self, page: Option<&'static str>) {
        self.leave();
        if let Some(w) = &self.window {
            w(page);
        }
    }
}

pub fn overlay() -> OverlaySpec<State> {
    OverlaySpec::new("harf-panel", (WIDTH + 2.0 * MARGIN, HEIGHT), view)
        .options(OverlayOptions {
            placement: Some(OverlayPlacement::Edge { edge: ScreenEdge::Top, margin: 0.0, align: Align::End, inset: 0.0 }),
            keys: KeyPolicy::OnDemand,
            input: OverlayInput::Regions,
            ..OverlayOptions::default()
        })
        .release_gpu_when_hidden()
        // Clicks beside the panel are caught one layer below it: on the same one the catcher may end up
        // above the panel and take its clicks too.
        .outside_layer(rune::WaylandLayer::Top)
        .outside("harf-panel-outside", |s: &mut State, _, _| s.leave())
        .on_key(|s: &mut State, e: &rune::KeyEvent, _: &mut rune::Tx| {
            let escape = e.key == rune::Key::Escape;
            if escape {
                s.leave();
            }
            escape
        })
}

pub fn view(s: &State, cx: &mut Cx<State>) -> El {
    let k = &kit(&s.settings, cx.system_dark());
    let l = Lang::of(&s.settings);
    let head = row()
        .key("head")
        .w_full()
        .h(52.0)
        .px(16.0)
        .gap(10.0)
        .center_y()
        .child(mark(18.0, k.c.text_base, k.c.bg_accent))
        .child(
            text(match s.doing {
                Doing::Recording => l.t("Listening…", "می‌شنوم…"),
                Doing::Working => l.t("Writing…", "می‌نویسم…"),
                Doing::Off => l.t("Off", "خاموش"),
                Doing::Idle => l.t("Ready", "آماده"),
            })
            .key("state")
            .font(k.ty.body_medium)
            .color(k.c.text_base)
            .grow(1.0),
        )
        .child(
            Switch::new(s.settings.enabled)
                .label(l.t("Dictation", "دیکته"))
                .hide_label()
                .on_toggle(|s: &mut State| s.change(|x| x.enabled = !x.enabled))
                .build(k)
                .key("enabled"),
        );
    let mode = el().key("mode").px(16.0).pb(14.0).child(
        SegmentedControl::new(
            &[l.t("On this computer", "روی همین کامپیوتر"), "Gemini"],
            Some(usize::from(s.settings.mode == Mode::Online)),
        )
        .label(l.t("Where speech is recognized", "محل تشخیص گفتار"))
        .width(Some(WIDTH - 32.0))
        .on_pick(|s: &mut State, i, _: &mut rune::Tx| s.change(|x| x.mode = if i == 0 { Mode::Local } else { Mode::Online }))
        .build(k),
    );
    let rule = |key: &'static str| el().key(key).w_full().h(1.0).fill(k.c.border_muted);
    let texts: Vec<&Entry> = s.history.iter().filter(|e| !e.text.is_empty() || e.status == Status::Failed).take(RECENT).collect();
    let list = if texts.is_empty() {
        col().key("none").w_full().py(34.0).px(24.0).items_center().child(
            text(l.t("Your last dictations show up here.", "آخرین دیکته‌هایت اینجا می‌آیند."))
                .font(k.ty.ui)
                .color(k.c.text_muted)
                .wrap()
                .align(rune::Align::Center),
        )
    } else {
        col().key("list").w_full().padding(6.0).gap(2.0).children(texts.into_iter().map(|e| recent(s, k, l, e)))
    };
    let foot = |key: &'static str, glyph: &'static rune::Icon, name: &'static str, f: fn(&mut State)| {
        row()
            .key(key)
            .role("button")
            .label(name)
            .focusable(true)
            .h(34.0)
            .px(10.0)
            .gap(8.0)
            .radius(8.0)
            .center_y()
            .hover(k.c.hover)
            .cursor(Cursor::Pointer)
            .on_press(f)
            .child(icon(glyph, 15.0).color(k.c.icon_muted))
            .child(text(name).font(k.ty.ui).color(k.c.text_base))
    };
    let feet = row()
        .key("feet")
        .w_full()
        .padding(6.0)
        .justify_between()
        .child(foot("open", &icons::WINDOW, l.t("Open Harf", "باز کردن حرف"), |s| s.to_window(None)))
        .child(foot("all", &icons::HISTORY, l.t("History", "تاریخچه"), |s| s.to_window(Some("history"))));
    let card = col()
        .key("card")
        .w(WIDTH)
        .radius(16.0)
        .fill(k.c.page)
        .border(1.0, k.c.border_base)
        .shadow(8.0, 28.0, rune::Color::BLACK.alpha(if k.dark { 0.5 } else { 0.2 }))
        .hit()
        .child(head)
        .child(mode)
        .child(rule("line-1"))
        .child(list)
        .child(rule("line-2"))
        .child(feet);
    let frame = row().w_full().h_full().padding(MARGIN).items_start().justify_center().dir(l.dir());
    if s.open { frame.child(card.transition(crate::ui::rise(-8.0))) } else { frame.child(el().key("none")) }
}

fn recent(s: &State, k: &Kit, l: Lang, e: &Entry) -> El {
    let failed = e.status == Status::Failed;
    let copied = s.copied.as_deref() == Some(&e.id);
    let t = harf_core::log::local(e.at);
    let what = if failed {
        l.t("This one didn't work out. Try it again in History.", "این یکی به نتیجه نرسید. در تاریخچه دوباره امتحانش کن.").to_owned()
    } else {
        e.text.clone()
    };
    let (id, words) = (e.id.clone(), e.text.clone());
    row()
        .key(e.id.clone())
        .role("button")
        .label(what.clone())
        .description(if failed { "" } else { l.t("Copies it", "کپی می‌کند") })
        .focusable(true)
        .w_full()
        .px(10.0)
        .py(9.0)
        .gap(10.0)
        .radius(10.0)
        .center_y()
        .hover(k.c.hover)
        .cursor(Cursor::Pointer)
        .on_press(move |s: &mut State| {
            if failed {
                return s.to_window(Some("history"));
            }
            if crate::platform::clipboard::copy(&words, false).is_ok() {
                s.copied = Some(id.clone());
            }
        })
        .child(
            text(what)
                .key("text")
                .font(k.ty.ui)
                .color(if failed { k.c.danger.fg } else { k.c.text_base })
                .wrap()
                .max_lines(2)
                .dir_by_paragraph()
                .grow(1.0)
                .min_w(0.0),
        )
        .child(if copied {
            icon(&icons::CHECK, 15.0).key("copied").color(k.c.text_accent)
        } else {
            text(l.digits(format!("{:02}:{:02}", t.tm_hour, t.tm_min))).key("time").font(k.ty.small).color(k.c.text_faint)
        })
}
