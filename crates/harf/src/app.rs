//! The running app: one process per user that owns the microphone, the shortcuts, the tray and
//! the windows. Closing the window leaves it running.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{Sender, channel};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use harf_core::history::History;
use harf_core::ipc::{self, Request, Response};
use harf_core::settings::Settings;
use harf_core::{engine::local, log};
use rune::{AppHandle, AppSpec, GlobalShortcutEvent, OverlayHandle, ShortcutPhase, Tx};

use crate::dictation::{Controller, Doing, Msg, News, Parts};
use crate::gesture::Input;
use crate::insert::Real;
use crate::platform::shortcuts::{How, Shortcut, Shortcuts, Status, Wanted};
use crate::platform::sound::Player;
use crate::platform::{autostart, desktop, tray};
use crate::ui::window::{self, Page, Ui};
use crate::ui::{self, Lang, panel, pill};

/// The window, for pictures too.
pub fn spec(init: fn() -> Ui) -> AppSpec<Ui> {
    AppSpec {
        min_size: Some((780.0, 560.0)),
        fonts: ui::FONTS,
        families: ui::FAMILIES,
        on_key: Some(window::on_key),
        scenes: crate::scenes::ALL,
        ..AppSpec::new("Harf", window::SIZE, init, window::view)
    }
}

/// What the parts of the app need of each other.
struct Hub {
    shortcuts: Arc<Mutex<Status>>,
    doing: Arc<Mutex<Doing>>,
    ctl: Sender<Msg>,
    models: local::Cache,
    window: AppHandle<Ui>,
    window_open: Arc<AtomicBool>,
    panel: OverlayHandle<panel::State>,
    panel_open: Arc<AtomicBool>,
    keys: Arc<Shortcuts>,
}
impl Hub {
    /// Gives the keys back, then goes. Rune ends the process itself, so nothing can come after it.
    fn quit(&self) {
        let _ = self.ctl.send(Msg::Quit);
        self.models.clear();
        self.keys.quit();
        let _ = std::fs::remove_file(ipc::path());
        log!("Harf quits");
        self.window.quit();
    }
    fn show(&self, page: Option<&str>, token: Option<String>) {
        let page = page.and_then(Page::from_id);
        let doing = *self.doing.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        self.window_open.store(true, Ordering::Relaxed);
        self.window.update(move |s, _| {
            s.doing = doing;
            if let Some(p) = page {
                s.go(p);
            }
            s.opened();
        });
        match token {
            Some(t) => self.window.activate(t),
            None => self.window.open(),
        }
    }
    fn close_panel(&self) {
        close_panel(&self.panel, &self.panel_open);
    }
    fn toggle_panel(&self) {
        if self.panel_open.swap(true, Ordering::Relaxed) {
            return self.close_panel();
        }
        let history = Arc::new(History::default().list(""));
        let doing = *self.doing.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        self.panel.update(move |s, _| {
            (s.settings, s.history, s.doing, s.copied, s.open) = (Settings::load(), history, doing, None, true);
        });
        self.panel.show();
        self.panel.set_outside(Some(rune::OutsideArea::default()));
        self.panel.request_keys();
    }
}
fn close_panel(panel: &OverlayHandle<panel::State>, open: &Arc<AtomicBool>) {
    if !open.swap(false, Ordering::Relaxed) {
        return;
    }
    panel.release_keys();
    panel.set_outside(None);
    panel.update(|s, _| s.open = false);
    let (panel, open) = (panel.clone(), open.clone());
    std::thread::spawn(move || {
        std::thread::sleep(Duration::from_millis(260));
        if !open.load(Ordering::Relaxed) {
            panel.hide();
        }
    });
}

/// Runs Harf until it's told to quit. `page`: open the window on it.
pub fn run(background: bool, page: Option<String>) {
    // Defense-in-depth: never let a closed clipboard, IPC, socket or child pipe terminate the daemon.
    unsafe { libc::signal(libc::SIGPIPE, libc::SIG_IGN) };
    let token = ["XDG_ACTIVATION_TOKEN", "DESKTOP_STARTUP_ID"].iter().find_map(|v| std::env::var(v).ok().filter(|t| !t.is_empty()));
    let listener = match ipc::listen() {
        Ok(l) => l,
        Err(e) if e.kind() == std::io::ErrorKind::AddrInUse => {
            if !background {
                ipc::ask(&Request::Show { page, token }, Duration::from_secs(5));
            }
            return;
        }
        Err(e) => {
            eprintln!("harf: {}: {e}", ipc::path().display());
            std::process::exit(1);
        }
    };
    log!("Harf {} starts", env!("CARGO_PKG_VERSION"));
    let mut settings = Settings::load();
    if !settings.set_up && !harf_core::settings::path().exists() {
        crate::import::first_run(&mut settings);
    }
    rune::set_app_id(crate::APP_ID);

    // The first run needs the window even if the desktop started Harf.
    let start_windowless = background && settings.set_up;
    let window_open = Arc::new(AtomicBool::new(!start_windowless));
    let mut app = rune::App::new(spec(Ui::load))
        .keep_running()
        .release_gpu_when_closed()
        .cpu_first(rune::CpuFirst::Only)
        .task_pool_keep_threads(0)
        .float_on_open()
        .args(Vec::new())
        .modifier_keys()
        .on_key_capture(window::on_capture)
        .on_close(|s: &mut Ui, _: &mut Tx| {
            s.closed();
            harf_core::paths::reclaim_memory();
        });
    if start_windowless {
        app = app.windowless();
    }
    let window = app.handle();
    let shared = Arc::new(settings.clone());
    let pill_state = pill::state(shared.clone());
    let bars = pill_state.bars.clone();
    let pill = pill::Handle::new(app.overlay(pill::overlay(&settings), pill_state), bars, shared.clone());
    let panel = app.overlay(panel::overlay(), panel::blank());
    let panel_open = Arc::new(AtomicBool::new(false));
    let doing_now: Arc<Mutex<Doing>> = Arc::default();

    // The shortcuts report to the dictation, which starts after them.
    let (early, waiting) = channel::<Msg>();
    let status: Arc<Mutex<Status>> = Arc::default();
    let shortcuts = {
        let (tx, tx2) = (early.clone(), early.clone());
        let (window, status) = (window.clone(), status.clone());
        let on = Arc::new(move |e| {
            use crate::platform::shortcuts::Event;
            let _ = tx.send(match e {
                Event::Dictate(i) => Msg::Key(i),
                Event::Cancel => Msg::Cancel,
                Event::PasteLast => Msg::PasteLast,
            });
        });
        let told = Arc::new(move |s: Status| {
            if let Some(c) = &s.conflict {
                log!("shortcut: this key also does \"{c}\"");
            }
            *status.lock().unwrap_or_else(std::sync::PoisonError::into_inner) = s.clone();
            window.update(move |ui, _| ui.shortcuts = s);
            let _ = &tx2;
        });
        Arc::new(Shortcuts::new(on, told))
    };

    let icon: Arc<Mutex<Option<tray::Icon>>> = Arc::default();
    let hub: Arc<Mutex<Option<Arc<Hub>>>> = Arc::default();
    let hub_status = status.clone();
    let portal = Arc::new(Portal { window: window.clone(), status, tx: early.clone(), bound: Mutex::default() });
    let news = {
        let (pill, window, panel, icon, shortcuts, hub, window_open, panel_open, doing_now) = (
            pill,
            window.clone(),
            panel.clone(),
            icon.clone(),
            shortcuts.clone(),
            hub.clone(),
            window_open.clone(),
            panel_open.clone(),
            doing_now.clone(),
        );
        let last = Mutex::new((Doing::Idle, Lang::En, None::<Arc<Settings>>));
        Arc::new(move |n: News| match n {
            News::Level(v) => {
                pill.level(v);
                // The window's own meter follows a dictation too, only while the window is open.
                if window_open.load(Ordering::Relaxed) {
                    window.update_if(move |s, _| {
                        if s.mic.is_none() {
                            s.meter.level(v, harf_core::paths::now_ms() as f32 % 100_000.0 / 1000.0);
                        }
                        false
                    });
                }
            }
            News::Words { text, tail } => pill.words(text, tail),
            News::Pill(p) => {
                if !matches!(p, crate::dictation::Pill::Listening { .. }) && window_open.load(Ordering::Relaxed) {
                    window.update_if(|s, _| {
                        if s.mic.is_none() {
                            s.meter.rest();
                        }
                        false
                    });
                }
                pill.show(p);
            }
            News::FellBack => pill.fell_back(),
            News::Doing(d) => {
                let mut l = last.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
                if l.0 == d {
                    return;
                }
                l.0 = d;
                *doing_now.lock().unwrap_or_else(std::sync::PoisonError::into_inner) = d;
                if window_open.load(Ordering::Relaxed) {
                    window.update(move |s, _| s.doing = d);
                }
                if panel_open.load(Ordering::Relaxed) {
                    panel.update(move |s, _| s.doing = d);
                }
                if let Some(i) = icon.lock().unwrap_or_else(std::sync::PoisonError::into_inner).as_ref() {
                    i.doing(l.1, d);
                }
            }
            News::History => {
                if window_open.load(Ordering::Relaxed) {
                    window.update(|s, _| s.refresh());
                }
                if panel_open.load(Ordering::Relaxed) {
                    panel.update_if(|s, _| {
                        if s.open {
                            s.history = Arc::new(History::default().list(""));
                        }
                        s.open
                    });
                }
            }
            News::Settings(new) => {
                let mut l = last.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
                let lang = Lang::of(&new);
                let old = l.2.replace(new.clone());
                l.1 = lang;
                let changed = |f: fn(&Settings) -> String| old.as_ref().is_none_or(|o| f(o) != f(&new));
                if changed(|s| format!("{} {} {}", s.shortcut, s.paste_last_shortcut, s.set_up)) {
                    let key = |t: &str| t.parse::<Shortcut>().ok();
                    let wanted = Wanted { dictate: key(&new.shortcut), paste_last: key(&new.paste_last_shortcut) };
                    shortcuts.want(wanted.clone());
                    // The desktop may ask at once, so not before Harf has been set up. The answer can take minutes.
                    if desktop::portal() && new.set_up {
                        let portal = portal.clone();
                        std::thread::spawn(move || portal.want(&wanted, lang));
                    }
                }
                if changed(|s| format!("{} {:?} {}", s.tray, s.ui_language, s.enabled)) {
                    let mut i = icon.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
                    if !new.tray {
                        *i = None;
                    } else if let Some(i) = i.as_ref() {
                        i.settings(lang, new.enabled);
                    } else {
                        let hub = hub.clone();
                        *i = tray::Icon::new(lang, new.enabled, false, move |p| {
                            let Some(hub) = hub.lock().unwrap_or_else(std::sync::PoisonError::into_inner).clone() else { return };
                            match p {
                                tray::Pick::Panel => hub.toggle_panel(),
                                tray::Pick::Open => hub.show(None, None),
                                tray::Pick::PasteLast => drop(hub.ctl.send(Msg::PasteLast)),
                                tray::Pick::Quit => hub.quit(),
                                tray::Pick::Toggle => {
                                    let mut s = Settings::load();
                                    s.enabled = !s.enabled;
                                    let _ = s.save();
                                    let _ = hub.ctl.send(Msg::Settings(s));
                                }
                            }
                        });
                    }
                }
                pill.settings(new.clone());
                let s = (*new).clone();
                window.update(move |ui, _| {
                    ui.l = Lang::of(&s);
                    ui.settings = s;
                });
                let s = (*new).clone();
                panel.update(move |p, _| p.settings = s);
            }
        })
    };

    let escape = shortcuts.clone();
    let models = local::Cache::default();
    let ctl = Controller::launch(
        Parts {
            hands: Arc::new(Real),
            news,
            sounds: Player::new(),
            models: models.clone(),
            escape: Box::new(move |on| escape.escape(on)),
            tells_holds: desktop::desktop() == desktop::Desktop::Hyprland,
        },
        settings.clone(),
    );
    {
        let ctl = ctl.clone();
        std::thread::spawn(move || {
            while let Ok(m) = waiting.recv() {
                if ctl.send(m).is_err() {
                    return;
                }
            }
        });
    }
    let shared = Arc::new(Hub {
        shortcuts: hub_status,
        doing: doing_now,
        ctl: ctl.clone(),
        models,
        window: window.clone(),
        window_open,
        panel: panel.clone(),
        panel_open: panel_open.clone(),
        keys: shortcuts,
    });
    quit_on_signals(shared.clone());
    *hub.lock().unwrap_or_else(std::sync::PoisonError::into_inner) = Some(shared.clone());
    {
        let (ctl, hub, own, open) = (ctl.clone(), shared.clone(), panel.clone(), panel_open);
        panel.update(move |p, _| {
            p.ctl = Some(ctl);
            p.close = Some(Arc::new(move || close_panel(&own, &open)));
            p.window = Some(Arc::new(move |page| hub.show(page, None)));
        });
    }
    let init_open = shared.window_open.clone();
    serve(listener, shared);
    if settings.set_up {
        let on = settings.launch_at_login;
        std::thread::spawn(move || autostart::set(on));
    }

    let (own, control) = (window, ctl.clone());
    let start = page.as_deref().and_then(Page::from_id);
    app.init(move || {
        let mut s = Ui::load();
        s.handle = Some(own);
        s.ctl = Some(control);
        s.window_open = Some(init_open);
        if let Some(p) = start {
            s.page = p;
        }
        if !start_windowless {
            s.refresh();
        }
        s
    })
    .run();
}

/// `kill`, a logout and Ctrl+C end Harf like Quit does, so its shortcuts go with it.
fn quit_on_signals(hub: Arc<Hub>) {
    static PIPE: std::sync::OnceLock<(std::io::PipeReader, std::io::PipeWriter)> = std::sync::OnceLock::new();
    extern "C" fn told(_: libc::c_int) {
        if let Some((_, w)) = PIPE.get() {
            unsafe { libc::write(std::os::fd::AsRawFd::as_raw_fd(w), [0u8].as_ptr().cast(), 1) };
        }
    }
    let Ok(pipe) = std::io::pipe() else { return };
    let _ = PIPE.set(pipe);
    for signal in [libc::SIGTERM, libc::SIGINT, libc::SIGHUP] {
        unsafe { libc::signal(signal, told as *const () as libc::sighandler_t) };
    }
    let _ = std::thread::Builder::new().name("signals".into()).spawn(move || {
        let Some((r, _)) = PIPE.get() else { return };
        if std::io::Read::read(&mut &*r, &mut [0]).is_ok() {
            hub.quit();
            // Stuck? Then without manners.
            std::thread::sleep(Duration::from_secs(5));
            std::process::exit(1);
        }
    });
}

/// Answers the `harf` command.
fn serve(listener: std::os::unix::net::UnixListener, hub: Arc<Hub>) {
    let _ = std::thread::Builder::new().name("control".into()).spawn(move || {
        for stream in listener.incoming().flatten() {
            ipc::answer(stream, |r| match r {
                Request::Show { page, token } => {
                    hub.show(page.as_deref(), token);
                    Response::ok()
                }
                Request::Panel => {
                    hub.toggle_panel();
                    Response::ok()
                }
                Request::Quit => {
                    hub.quit();
                    Response::ok()
                }
                r => {
                    let status = matches!(r, Request::Status);
                    let (tx, rx) = channel();
                    let _ = hub.ctl.send(Msg::Ask(r, tx));
                    let mut answer = rx.recv_timeout(Duration::from_secs(5)).unwrap_or_else(|_| Response::error("Harf is busy"));
                    if status && answer.data.is_object() {
                        let s = hub.shortcuts.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
                        answer.data["shortcut"] = serde_json::json!({
                            "how": match s.how { How::Bound => "bound", How::Portal => "portal", How::ByHand => "by hand" },
                            "conflict": s.conflict,
                            "error": s.error,
                        });
                    }
                    answer
                }
            });
        }
    });
}

/// Shortcuts through the desktop's portal, where Harf can't bind them itself.
struct Portal {
    window: AppHandle<Ui>,
    status: Arc<Mutex<Status>>,
    tx: Sender<Msg>,
    bound: Mutex<Vec<rune::ShortcutId>>,
}
impl Portal {
    fn want(&self, w: &Wanted, l: Lang) {
        let mut trouble = None;
        let mut bound = self.bound.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        for id in bound.drain(..) {
            let _ = self.window.unregister_shortcut(id);
        }
        let mut add = |k: &Option<Shortcut>, id: &str, what: &str, msg: fn(Input) -> Option<Msg>| {
            let Some(k) = k else { return };
            let Ok(key) = k.accelerator().parse::<rune::Shortcut>() else {
                trouble = Some(format!("{k} can't be a shortcut here"));
                return;
            };
            for _ in 0..50 {
                let tx = self.tx.clone();
                let on = move |_: &mut Ui, e: GlobalShortcutEvent, _: &mut Tx| {
                    let input = if e.phase == ShortcutPhase::Pressed { Input::Down } else { Input::Up };
                    if let Some(m) = msg(input) {
                        let _ = tx.send(m);
                    }
                };
                match self.window.register_hold_shortcut_named(key.clone(), id, what, on) {
                    Ok(id) => return bound.push(id),
                    // At the start this can come before the app itself does.
                    Err(rune::ShortcutError::NotRunning) => std::thread::sleep(Duration::from_millis(100)),
                    Err(e) => return trouble = Some(format!("{e:?}")),
                }
            }
        };
        add(&w.dictate, "dictate", l.t("Dictate", "دیکته"), |i| Some(Msg::Key(i)));
        add(
            &w.paste_last,
            "paste-last",
            l.t("Paste the last dictation again", "چسباندن دوباره‌ی آخرین دیکته"),
            |i| (i == Input::Down).then_some(Msg::PasteLast),
        );
        if let Some(e) = &trouble {
            log!("shortcuts: {e}");
        }
        let status = Status { how: How::Portal, conflict: None, error: trouble };
        *self.status.lock().unwrap_or_else(std::sync::PoisonError::into_inner) = status.clone();
        self.window.update(move |ui, _| ui.shortcuts = status);
    }
}
