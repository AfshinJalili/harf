//! The window's state, and what its controls do to it.

use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{Sender, channel};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use harf_core::history::{Entry, History};
use harf_core::ipc::{Request, Response};
use harf_core::models::{self, Model};
use harf_core::settings::{self, Mode, Settings};
use harf_core::stats::Stats;
use harf_core::words::{self, Word};
use rune::{AppHandle, Cx, El, Key, KeyEvent, TextEdit, Tx, col, el, row, text};
use rune_kit::shell::{Sidebar, SidebarRow};
use rune_kit::{Kit, ScrollBar};

use super::mark::{Bars, mark};
use super::{Lang, icons, kit, pages};
use crate::dictation::{Doing, Msg};
use crate::platform::mic::{self, Mic, Source};
use crate::platform::shortcuts::{self, Shortcut};

pub const SIZE: (f32, f32) = (980.0, 720.0);

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Page {
    #[default]
    Home,
    History,
    Words,
    Speech,
    Text,
    Keys,
    General,
    About,
}
impl Page {
    pub const ALL: [Self; 8] = [Self::Home, Self::History, Self::Words, Self::Speech, Self::Text, Self::Keys, Self::General, Self::About];
    pub fn id(self) -> &'static str {
        ["home", "history", "words", "speech", "text", "keys", "general", "about"][self as usize]
    }
    pub fn from_id(id: &str) -> Option<Self> {
        Self::ALL.into_iter().find(|p| p.id() == id)
    }
    pub fn name(self, l: Lang) -> &'static str {
        match self {
            Self::Home => l.t("Home", "خانه"),
            Self::History => l.t("History", "تاریخچه"),
            Self::Words => l.t("Words", "واژه‌ها"),
            Self::Speech => l.t("Speech", "گفتار"),
            Self::Text => l.t("Text", "متن"),
            Self::Keys => l.t("Shortcut", "کلید میان‌بر"),
            Self::General => l.t("General", "عمومی"),
            Self::About => l.t("About", "درباره"),
        }
    }
    fn icon(self) -> &'static rune::Icon {
        match self {
            Self::Home => &icons::HOME,
            Self::History => &icons::HISTORY,
            Self::Words => &icons::BOOK,
            Self::Speech => &icons::MIC,
            Self::Text => &icons::TEXT,
            Self::Keys => &icons::KEYBOARD,
            Self::General => &icons::SLIDERS,
            Self::About => &icons::INFO,
        }
    }
}

/// The steps before the first dictation.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Step {
    #[default]
    Welcome,
    Engine,
    Microphone,
    Keys,
    Done,
}
impl Step {
    pub const ALL: [Self; 5] = [Self::Welcome, Self::Engine, Self::Microphone, Self::Keys, Self::Done];
    pub fn next(self) -> Self {
        Self::ALL[(self as usize + 1).min(4)]
    }
    pub fn back(self) -> Self {
        Self::ALL[(self as usize).saturating_sub(1)]
    }
}

/// A speech model on its way here.
#[derive(Clone)]
pub struct Download {
    pub bytes: u64,
    pub trouble: Option<models::Trouble>,
    pub stop: Arc<AtomicBool>,
}

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub enum KeyCheck {
    #[default]
    Idle,
    Checking,
    Good,
    Bad(harf_core::engine::Error),
}

/// Which shortcut is being recorded.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Recorder {
    Dictate,
    PasteLast,
}

pub struct Ui {
    pub settings: Settings,
    pub page: Page,
    pub step: Step,
    pub l: Lang,

    pub history: Arc<Vec<Entry>>,
    pub stats: Stats,
    pub search: TextEdit,
    /// The entry that shows its details.
    pub open_entry: Option<String>,
    pub sure_clear: bool,

    pub words: Vec<Word>,
    pub word: TextEdit,
    pub heard: TextEdit,
    pub word_error: Option<&'static str>,

    pub has_key: bool,
    pub key: TextEdit,
    pub key_check: KeyCheck,
    pub installed: Vec<&'static str>,
    pub downloads: HashMap<&'static str, Download>,

    pub sources: Vec<Source>,
    /// Open while a page shows the microphone's level.
    pub mic: Option<Mic>,
    pub meter: Bars,
    pub mic_heard: bool,
    pub mic_trouble: bool,

    pub shortcuts: shortcuts::Status,
    pub recorder: Option<Recorder>,
    pub recorder_error: Option<shortcuts::Bad>,
    /// A modifier went down while recording; released alone, it's the shortcut.
    pub recorder_alone: Option<&'static str>,

    pub doing: Doing,
    pub trial: TextEdit,
    pub open: Option<&'static str>,
    pub checks: Option<Vec<crate::doctor::Check>>,
    /// Said for a moment at the bottom: what, and until when.
    pub toast: Option<(String, Instant)>,

    pub handle: Option<AppHandle<Ui>>,
    pub ctl: Option<Sender<Msg>>,
    pub window_open: Option<Arc<AtomicBool>>,
}

/// Empty state, for pictures and tests: nothing on this computer is read or changed.
pub fn blank() -> Ui {
    Ui {
        settings: Settings { set_up: true, ..Default::default() },
        page: Page::Home,
        step: Step::Welcome,
        l: Lang::En,
        history: Arc::default(),
        stats: Stats::default(),
        search: TextEdit::new(""),
        open_entry: None,
        sure_clear: false,
        words: Vec::new(),
        word: TextEdit::new(""),
        heard: TextEdit::new(""),
        word_error: None,
        has_key: false,
        key: TextEdit::new(""),
        key_check: KeyCheck::Idle,
        installed: Vec::new(),
        downloads: HashMap::new(),
        sources: Vec::new(),
        mic: None,
        meter: Bars::new(56.0),
        mic_heard: false,
        mic_trouble: false,
        shortcuts: shortcuts::Status { how: shortcuts::How::Bound, ..Default::default() },
        recorder: None,
        recorder_error: None,
        recorder_alone: None,
        doing: Doing::Idle,
        trial: TextEdit::new(""),
        open: None,
        checks: None,
        toast: None,
        handle: None,
        ctl: None,
        window_open: None,
    }
}

impl Ui {
    pub fn load() -> Self {
        let mut s = blank();
        s.settings = Settings::load();
        s.l = Lang::of(&s.settings);
        s.words = words::load();
        s.has_key = settings::api_key().is_some();
        s.stats = Stats::load();
        s.look_for_models();
        s
    }

    /// Runs `f` off the interface's thread; what it returns is applied when it's done.
    pub fn later<T: Send + 'static>(&self, f: impl FnOnce() -> T + Send + 'static, then: impl FnOnce(&mut Self, T) + Send + 'static) {
        let Some(handle) = self.handle.clone() else { return };
        std::thread::spawn(move || {
            let value = f();
            handle.update(move |s, _| then(s, value));
        });
    }

    /// Changes the settings, here, on disk and in the running dictation.
    pub fn change(&mut self, f: impl FnOnce(&mut Settings)) {
        f(&mut self.settings);
        self.l = Lang::of(&self.settings);
        if let Some(ctl) = &self.ctl {
            // One writer, in order: two quick changes can't overtake each other.
            static WRITER: Mutex<()> = Mutex::new(());
            let (settings, ctl) = (self.settings.clone(), ctl.clone());
            let _turn = WRITER.lock();
            if let Err(e) = settings.save() {
                harf_core::log!("settings: {e}");
            }
            let _ = ctl.send(Msg::Settings(settings));
        }
    }

    pub fn ask(&mut self, r: Request) {
        let Some(ctl) = self.ctl.clone() else { return };
        let l = self.l;
        self.later(
            move || {
                let (tx, rx) = channel();
                let _ = ctl.send(Msg::Ask(r, tx));
                rx.recv_timeout(Duration::from_secs(3)).unwrap_or_else(|_| Response::error("no answer"))
            },
            move |s, r| {
                if r.error.is_some() {
                    s.say(l.t("That didn't work.", "نشد."));
                }
            },
        );
    }
    pub fn say(&mut self, what: impl Into<String>) {
        self.toast = Some((what.into(), Instant::now() + Duration::from_millis(2600)));
        if let Some(h) = self.handle.clone() {
            std::thread::spawn(move || {
                std::thread::sleep(Duration::from_millis(2650));
                h.update(|s, _| {
                    if s.toast.as_ref().is_some_and(|(_, until)| Instant::now() >= *until) {
                        s.toast = None;
                    }
                });
            });
        }
    }

    // -------------------------------------------------------- pages

    pub fn go(&mut self, page: Page) {
        self.page = page;
        self.open = None;
        self.recorder = None;
        self.sure_clear = false;
        self.tend_mic();
        match page {
            Page::About if self.checks.is_none() => self.check_up(),
            Page::General => self.later(mic::sources, |s, v| s.sources = v),
            _ => {}
        }
    }
    pub fn go_to_step(&mut self, step: Step) {
        self.step = step;
        self.recorder = None;
        self.tend_mic();
        if step == Step::Microphone {
            self.later(mic::sources, |s, v| s.sources = v);
        }
    }
    pub fn set_up_done(&mut self) {
        self.change(|s| s.set_up = true);
        self.go(Page::Home);
    }

    /// The microphone is only open while its level is on screen.
    fn tend_mic(&mut self) {
        let wanted = if self.settings.set_up { self.page == Page::General } else { self.step == Step::Microphone };
        if !wanted {
            self.mic = None;
            self.meter.rest();
        } else if self.mic.is_none() {
            self.listen();
        }
    }
    /// Shows the level of the chosen microphone.
    pub fn listen(&mut self) {
        let Some(handle) = self.handle.clone() else { return };
        self.mic_heard = false;
        self.mic_trouble = false;
        let (meter, start) = (self.meter.clone(), Instant::now());
        let filter = Mutex::new((harf_core::audio::HighPass::default(), false));
        self.mic = Some(Mic::open(&self.settings.microphone, move |h| match h {
            mic::Heard::Audio(mut pcm) => {
                let mut f = filter.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
                f.0.run(&mut pcm);
                let level = harf_core::audio::level(&pcm);
                meter.level(level, start.elapsed().as_secs_f32());
                if level > 0.42 && !std::mem::replace(&mut f.1, true) {
                    handle.update(|s, _| s.mic_heard = true);
                }
            }
            mic::Heard::Gone(_) => handle.update(|s, _| s.mic_trouble = true),
        }));
    }
    /// The window is closed: nothing in it may keep the microphone open or hold stale lists.
    pub fn closed(&mut self) {
        if let Some(open) = &self.window_open {
            open.store(false, Ordering::Relaxed);
        }
        self.mic = None;
        self.recorder = None;
        self.open = None;
        self.history = Arc::default();
        self.checks = None;
    }
    pub fn opened(&mut self) {
        if let Some(open) = &self.window_open {
            open.store(true, Ordering::Relaxed);
        }
        self.tend_mic();
        self.refresh();
    }

    pub fn check_up(&mut self) {
        self.checks = None;
        self.later(crate::doctor::checks, |s, c| s.checks = Some(c));
    }

    // -------------------------------------------------------- history and words

    pub fn refresh(&mut self) {
        self.later(|| (History::default().list(""), Stats::load()), |s, (h, st)| (s.history, s.stats) = (Arc::new(h), st));
    }
    pub fn found(&self) -> Vec<&Entry> {
        let q = self.search.text.trim().to_lowercase();
        self.history.iter().filter(|e| q.is_empty() || e.text.to_lowercase().contains(&q)).collect()
    }
    pub fn delete(&mut self, id: &str) {
        self.history = Arc::new(self.history.iter().filter(|e| e.id != id).cloned().collect());
        let id = id.to_owned();
        self.later(move || History::default().delete(&id), |s, _| s.refresh());
    }
    pub fn clear_history(&mut self) {
        self.sure_clear = false;
        self.history = Arc::default();
        self.later(|| History::default().clear(), |s, _| s.refresh());
    }

    pub fn add_word(&mut self) {
        let word = Word {
            written: self.word.text.trim().into(),
            heard: self.heard.text.split([',', '،']).map(|h| h.trim().to_owned()).filter(|h| !h.is_empty()).collect(),
        };
        match words::with("", &word) {
            Err(e) => self.word_error = Some(e),
            Ok(_) => {
                if self.ctl.is_some()
                    && let Err(e) = words::add(&word)
                {
                    return self.say(e);
                }
                self.words.retain(|w| w.written != word.written);
                self.words.push(word);
                (self.word, self.heard, self.word_error) = (TextEdit::new(""), TextEdit::new(""), None);
                self.word.focused = true;
            }
        }
    }
    pub fn remove_word(&mut self, written: &str) {
        self.words.retain(|w| w.written != written);
        if self.ctl.is_some() {
            let _ = words::remove(written);
        }
    }

    // -------------------------------------------------------- engines

    pub fn save_key(&mut self) {
        let key = self.key.text.trim().to_owned();
        if key.is_empty() || self.key_check == KeyCheck::Checking {
            return;
        }
        self.key_check = KeyCheck::Checking;
        self.later(
            move || {
                let r = harf_core::engine::gemini::check_key(&key);
                // Without a connection the key can't be checked, but it may well be right.
                if matches!(r, Ok(()) | Err(harf_core::engine::Error::Network(_) | harf_core::engine::Error::Quota)) {
                    let _ = settings::set_api_key(&key);
                }
                r
            },
            |s, r| {
                s.has_key = settings::api_key().is_some();
                s.key_check = r.map_or_else(KeyCheck::Bad, |()| KeyCheck::Good);
                if s.key_check == KeyCheck::Good {
                    s.key = TextEdit::new("");
                }
            },
        );
    }
    pub fn forget_key(&mut self) {
        if self.ctl.is_some() {
            let _ = settings::set_api_key("");
        }
        (self.has_key, self.key_check) = (false, KeyCheck::Idle);
    }

    pub fn look_for_models(&mut self) {
        let dir = models::dir();
        self.installed = models::ALL
            .iter()
            .chain([&models::VAD, &models::LID])
            .chain(models::ACCURATE)
            .filter(|m| models::installed(&dir, m))
            .map(|m| m.id)
            .collect();
    }
    pub fn missing(&self) -> Vec<&'static Model> {
        models::needed(&self.settings.languages).into_iter().filter(|m| !self.installed.contains(&m.id)).collect()
    }
    /// The accurate models for these languages, if there are any and this computer can run them.
    pub fn accurate(&self) -> Option<Vec<&'static Model>> {
        harf_core::engine::big::possible().then(|| models::accurate_for(&self.settings.languages)).flatten()
    }
    /// What to download next: what's needed, then what's wanted.
    pub fn wanted(&self) -> Vec<&'static Model> {
        let missing = self.missing();
        if !missing.is_empty() || !self.settings.accurate {
            return missing;
        }
        self.accurate().unwrap_or_default().into_iter().filter(|m| !self.installed.contains(&m.id)).collect()
    }
    /// Whether the chosen engine can work.
    pub fn ready(&self) -> bool {
        match self.settings.mode {
            Mode::Local => !self.settings.languages.is_empty() && self.missing().is_empty(),
            Mode::Online => self.has_key,
        }
    }
    /// Bytes here and bytes wanted, of what's missing.
    pub fn progress(&self) -> (u64, u64) {
        self.wanted().iter().fold((0, 0), |(a, b), m| (a + self.downloads.get(m.id).map_or(0, |d| d.bytes), b + m.size))
    }
    pub fn downloading(&self) -> bool {
        self.wanted().iter().any(|m| self.downloads.get(m.id).is_some_and(|d| d.trouble.is_none()))
    }
    pub fn download(&mut self) {
        let Some(handle) = self.handle.clone() else { return };
        let todo: Vec<&'static Model> =
            self.wanted().into_iter().filter(|m| self.downloads.get(m.id).is_none_or(|d| d.trouble.is_some())).collect();
        let stop = Arc::new(AtomicBool::new(false));
        for m in &todo {
            self.downloads.insert(m.id, Download { bytes: 0, trouble: None, stop: stop.clone() });
        }
        std::thread::spawn(move || {
            for m in todo {
                let (h, mut last) = (handle.clone(), Instant::now());
                let r = models::download(&models::dir(), m, &stop, move |bytes| {
                    if last.elapsed() > Duration::from_millis(80) {
                        last = Instant::now();
                        h.update(move |s, _| {
                            if let Some(d) = s.downloads.get_mut(m.id) {
                                d.bytes = bytes;
                            }
                        });
                    }
                });
                handle.update(move |s, _| {
                    match r {
                        Ok(()) => {
                            s.downloads.remove(m.id);
                            s.look_for_models();
                        }
                        Err(models::Trouble::Cancelled) => {
                            s.downloads.remove(m.id);
                        }
                        Err(e) => {
                            if let Some(d) = s.downloads.get_mut(m.id) {
                                d.trouble = Some(e);
                            }
                        }
                    }
                    // Have it loaded by the time the key is pressed.
                    if s.wanted().is_empty()
                        && let Some(ctl) = &s.ctl
                    {
                        let _ = ctl.send(Msg::Settings(s.settings.clone()));
                    }
                });
            }
        });
    }
    pub fn stop_download(&mut self) {
        for d in self.downloads.values() {
            d.stop.store(true, Ordering::Relaxed);
        }
    }
    pub fn delete_model(&mut self, m: &'static Model) {
        if self.ctl.is_some() {
            models::remove(&models::dir(), m);
        }
        self.installed.retain(|i| *i != m.id);
    }
    pub fn set_languages(&mut self, languages: Vec<String>) {
        self.change(|s| s.languages = languages);
    }

    // -------------------------------------------------------- shortcuts

    pub fn record(&mut self, what: Recorder) {
        (self.recorder, self.recorder_error, self.recorder_alone) = (Some(what), None, None);
    }
    fn recorded(&mut self, shortcut: &str) {
        let Some(what) = self.recorder else { return };
        match shortcut.parse::<Shortcut>().and_then(Shortcut::check) {
            Ok(k) if what == Recorder::PasteLast && k.alone() => self.recorder_error = Some(shortcuts::Bad::Bare),
            Ok(k) => {
                self.recorder = None;
                self.recorder_error = None;
                self.change(|s| match what {
                    Recorder::Dictate => s.shortcut = k.to_string(),
                    Recorder::PasteLast => s.paste_last_shortcut = k.to_string(),
                });
            }
            Err(e) => self.recorder_error = Some(e),
        }
    }
}

/// A key while a shortcut is being recorded. True: it's ours.
pub fn on_capture(s: &mut Ui, e: &KeyEvent, _: &mut Tx) -> bool {
    if s.recorder.is_none() {
        return false;
    }
    if let Key::Modifier { modifier, pressed } = e.key {
        if let Some(name) = pages::keys::modifier(modifier) {
            on_modifier(s, name, pressed);
        }
        return true;
    }
    if e.key == Key::Escape && !(e.mods.ctrl || e.mods.alt || e.mods.logo || e.mods.shift) {
        s.recorder = None;
        return true;
    }
    if let Some(name) = pages::keys::name(&e.key) {
        let mods = [(e.mods.logo, "Super+"), (e.mods.ctrl, "Ctrl+"), (e.mods.alt, "Alt+"), (e.mods.shift, "Shift+")];
        let mods: String = mods.iter().filter(|(on, _)| *on).map(|(_, n)| *n).collect();
        s.recorder_alone = None;
        s.recorded(&format!("{mods}{name}"));
    }
    true
}
/// A modifier went down or up while a shortcut is being recorded.
fn on_modifier(s: &mut Ui, name: &'static str, down: bool) {
    if down {
        s.recorder_alone = if s.recorder_alone.is_none() { Some(name) } else { None };
    } else if s.recorder_alone.take() == Some(name) {
        s.recorded(name);
    }
}

pub fn on_key(s: &mut Ui, e: &KeyEvent, tx: &mut Tx) -> bool {
    // Modifiers by themselves arrive here, not at the capture.
    if s.recorder.is_some() {
        return on_capture(s, e, tx);
    }
    if e.is_command('f') && s.settings.set_up {
        s.go(Page::History);
        tx.focus_when_shown("search", true);
        return true;
    }
    if e.is_command('w') || e.is_command('q') {
        tx.close_window();
        return true;
    }
    if let Key::Command(c) = &e.key
        && let Some(n) = c.to_string().parse::<usize>().ok().filter(|n| (1..=8).contains(n))
    {
        s.go(Page::ALL[n - 1]);
        return true;
    }
    false
}

fn sidebar(s: &Ui, k: &Kit) -> El {
    let l = s.l;
    let brand = row()
        .key("brand")
        .h(40.0)
        .px(10.0)
        .gap(10.0)
        .center_y()
        .window_drag()
        .child(mark(20.0, k.c.text_base, k.c.bg_accent))
        .child(text("Harf").font(crate::ui::parts::big(k, 16.0, 650.0)).color(k.c.text_base));
    let mut side = Sidebar::new().label(l.t("Pages", "صفحه‌ها")).row_gap(2.0).header(brand);
    for p in Page::ALL {
        if p == Page::Speech || p == Page::About {
            side = side.child(el().key(format!("gap-{}", p.id())).h(14.0));
        }
        side = side.child(
            SidebarRow::new(p.name(l))
                .icon(p.icon())
                .height(34.0)
                .selected(s.page == p)
                .on_select(move |s: &mut Ui, _| s.go(p))
                .build(k)
                .key(format!("nav-{}", p.id())),
        );
    }
    let (dot, state) = match s.doing {
        _ if !s.ready() => (k.c.warning.fg, l.t("Needs setup", "نیاز به راه‌اندازی")),
        Doing::Idle => (k.c.success.fg, l.t("Ready", "آماده")),
        Doing::Recording => (k.c.danger.fg, l.t("Listening", "در حال شنیدن")),
        Doing::Working => (k.c.bg_accent, l.t("Writing", "در حال نوشتن")),
        Doing::Off => (k.c.icon_faint, l.t("Off", "خاموش")),
    };
    let on = s.settings.enabled;
    let foot = row()
        .key("foot")
        .h(40.0)
        .px(10.0)
        .gap(9.0)
        .center_y()
        .child(el().key("dot").size(8.0, 8.0).radius(4.0).fill(dot))
        .child(text(state).key("state").font(k.ty.ui).color(k.c.text_muted).grow(1.0).truncate())
        .child(
            rune_kit::Switch::new(on)
                .label(l.t("Dictation", "دیکته"))
                .hide_label()
                .on_toggle(|s: &mut Ui| s.change(|x| x.enabled = !x.enabled))
                .build(k)
                .key("enabled"),
        );
    side.footer(foot).build(k)
}

pub fn view(s: &Ui, cx: &mut Cx<Ui>) -> El {
    let k = &kit(&s.settings, cx.system_dark());
    let mut layer = Vec::new();
    let body = if s.settings.set_up {
        let page = match s.page {
            Page::Home => pages::home::view(s, k),
            Page::History => pages::history::view(s, k),
            Page::Words => pages::words::view(s, k),
            Page::Speech => pages::speech::view(s, k, &mut layer),
            Page::Text => pages::text::view(s, k, &mut layer),
            Page::Keys => pages::keys::view(s, k),
            Page::General => pages::general::view(s, k, &mut layer),
            Page::About => pages::about::view(s, k),
        };
        let content = col()
            .key(format!("scroll-{}", s.page.id()))
            .grow(1.0)
            .h_full()
            .min_h(0.0)
            .scroll(rune::ScrollSpec::default())
            .child(row().w_full().justify_center().px(36.0).pt(34.0).pb(48.0).child(page))
            .scroll_bar(k);
        row()
            .key("app")
            .w_full()
            .h_full()
            .child(col().key("side").w(216.0).h_full().px(10.0).py(10.0).fill(k.c.bg_deep).child(sidebar(s, k)))
            .child(el().key("edge").w(1.0).h_full().fill(k.c.border_muted))
            .child(content)
    } else {
        pages::setup::view(s, k, &mut layer)
    };
    if let Some((what, _)) = &s.toast {
        layer.push(
            row().key("toast").absolute(0.0, 0.0).w_full().h_full().justify_center().items_end().pb(28.0).child(
                row()
                    .key("toast-body")
                    .px(16.0)
                    .h(38.0)
                    .radius(19.0)
                    .center()
                    .fill(k.c.bg_inverse)
                    .role("status")
                    .transition(crate::ui::rise(8.0))
                    .child(text(what.clone()).font(k.ty.ui_medium).color(k.c.text_inverse)),
            ),
        );
    }
    let body = body.dir(s.l.dir());
    rune_kit::root(body.fill(k.c.page), layer).dir(s.l.dir())
}

#[cfg(test)]
#[path = "window_tests.rs"]
mod tests;
