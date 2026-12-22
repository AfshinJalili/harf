//! The whole way from a key press to text in a window, with a pretend desktop and a pretend
//! Gemini. Local dictation runs the real engine when its models are there (HARF_TEST_MODELS).

use std::io::{Read, Write};
use std::net::TcpListener;
use std::path::PathBuf;
use std::sync::mpsc::channel;
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

use harf_core::history::{History, Status};
use harf_core::settings::{Insert, Mode, Settings, Trigger};
use harf_core::{paths, stats::Stats};

use super::*;
use crate::platform::{clipboard, desktop::Window};

/// The tests share one home and take turns: the paths come from the environment.
fn home() -> std::sync::MutexGuard<'static, ()> {
    static HOME: OnceLock<PathBuf> = OnceLock::new();
    static TURN: Mutex<()> = Mutex::new(());
    let guard = TURN.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
    let home = HOME.get_or_init(|| {
        let dir = std::env::temp_dir().join(format!("harf-test-{}", std::process::id()));
        // Set once, before any other thread of these tests reads it.
        unsafe {
            std::env::set_var("HARF_HOME", &dir);
            std::env::set_var("HARF_SILENT", "1");
            std::env::remove_var("GEMINI_API_KEY");
        }
        dir
    });
    // The log stays open for the whole process, so it's emptied rather than deleted.
    for dir in ["config", "share", "state/history"].map(|d| home.join(d)) {
        let _ = std::fs::remove_dir_all(dir);
    }
    let _ = std::fs::remove_file(home.join(".config")).or_else(|_| std::fs::remove_dir_all(home.join(".config")));
    let _ = std::fs::remove_dir_all(paths::state().join("history"));
    let _ = std::fs::remove_file(harf_core::stats::path());
    let _ = std::fs::OpenOptions::new().write(true).truncate(true).open(harf_core::log::path());
    guard
}

#[derive(Default)]
struct Fake {
    window: Mutex<Option<Window>>,
    board: Mutex<String>,
    typed: Mutex<Vec<(String, bool)>>,
    broken: bool,
}
impl Hands for Fake {
    fn window(&self) -> Option<Window> {
        lock(&self.window).clone()
    }
    fn save(&self) -> Option<clipboard::Saved> {
        Some(clipboard::Saved(vec![("text/plain".into(), lock(&self.board).as_bytes().into())]))
    }
    fn restore(&self, saved: clipboard::Saved) {
        *lock(&self.board) = String::from_utf8(saved.0[0].1.to_vec()).unwrap();
    }
    fn text(&self) -> Option<String> {
        Some(lock(&self.board).clone())
    }
    fn copy(&self, text: &str, _: bool) -> Result<(), String> {
        *lock(&self.board) = text.into();
        Ok(())
    }
    fn press_paste(&self, shift: bool) -> Result<(), String> {
        if self.broken {
            return Err("no keyboard".into());
        }
        let text = lock(&self.board).clone();
        lock(&self.typed).push((text, shift));
        Ok(())
    }
}

/// Speaks enough of the Live API and of generateContent. `live`: what it hears, None to hang up.
fn gemini(live: Option<&'static str>, cleaned: Option<&'static str>, batch: Option<&'static str>) -> String {
    let server = TcpListener::bind("127.0.0.1:0").unwrap();
    let address = server.local_addr().unwrap();
    std::thread::spawn(move || {
        for mut s in server.incoming().flatten() {
            std::thread::spawn(move || {
                loop {
                    let mut head = Vec::new();
                    let mut b = [0];
                    while !head.ends_with(b"\r\n\r\n") {
                        if s.read(&mut b).unwrap_or(0) == 0 {
                            return;
                        }
                        head.push(b[0]);
                    }
                    let head = String::from_utf8_lossy(&head).to_string();
                    let field = |n: &str| {
                        head.lines().find_map(|l| {
                            l.to_lowercase().starts_with(&n.to_lowercase()).then(|| l.split_once(':').unwrap().1.trim().to_owned())
                        })
                    };
                    if let Some(key) = field("sec-websocket-key") {
                        write!(s, "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: {}\r\n\r\n", tungstenite::handshake::derive_accept_key(key.as_bytes())).unwrap();
                        return talk(s, live);
                    }
                    let mut body = vec![0; field("content-length").and_then(|n| n.parse().ok()).unwrap_or(0)];
                    s.read_exact(&mut body).unwrap();
                    let audio = String::from_utf8_lossy(&body).contains("inlineData");
                    let (code, out) = match if head.starts_with("GET") {
                        Some("")
                    } else if audio {
                        batch
                    } else {
                        cleaned
                    } {
                        Some(t) => (200, serde_json::json!({"candidates": [{"content": {"parts": [{"text": t}]}}]})),
                        None => (500, serde_json::json!({"error": {"message": "no"}})),
                    };
                    let out = out.to_string();
                    write!(s, "HTTP/1.1 {code} X\r\nContent-Length: {}\r\nContent-Type: application/json\r\n\r\n{out}", out.len()).unwrap();
                }
            });
        }
    });
    format!("http://{address}")
}

fn talk(mut s: std::net::TcpStream, live: Option<&'static str>) {
    let frame = move |s: &mut std::net::TcpStream, v: serde_json::Value| {
        let d = v.to_string();
        let mut out = vec![0x81];
        if d.len() < 126 {
            out.push(d.len() as u8)
        } else {
            out.push(126);
            out.extend((d.len() as u16).to_be_bytes())
        }
        out.extend(d.as_bytes());
        let _ = s.write_all(&out);
    };
    let mut heard = false;
    loop {
        let mut h = [0; 2];
        if s.read_exact(&mut h).is_err() || h[0] & 15 == 8 {
            return;
        }
        let len = match h[1] & 127 {
            126 => {
                let mut b = [0; 2];
                s.read_exact(&mut b).unwrap();
                u16::from_be_bytes(b) as usize
            }
            127 => {
                let mut b = [0; 8];
                s.read_exact(&mut b).unwrap();
                u64::from_be_bytes(b) as usize
            }
            n => n as usize,
        };
        let mut mask = [0; 4];
        s.read_exact(&mut mask).unwrap();
        let mut d = vec![0; len];
        s.read_exact(&mut d).unwrap();
        d.iter_mut().enumerate().for_each(|(i, b)| *b ^= mask[i % 4]);
        let text = String::from_utf8_lossy(&d);
        if text.contains("\"setup\"") {
            frame(&mut s, serde_json::json!({"setupComplete": {}}));
        }
        if text.contains("audio/pcm") && !std::mem::replace(&mut heard, true) && live.is_some_and(|w| !w.is_empty()) {
            frame(&mut s, serde_json::json!({"serverContent": {"interimInputTranscription": {"text": "so far"}}}));
        }
        if text.contains("audioStreamEnd") {
            let Some(words) = live else { return };
            frame(&mut s, serde_json::json!({"voiceActivity": {"type": "ACTIVITY_START"}}));
            if !words.is_empty() {
                frame(&mut s, serde_json::json!({"serverContent": {"inputTranscription": {"text": words}}}));
            }
            frame(&mut s, serde_json::json!({"voiceActivity": {"type": "ACTIVITY_END"}}));
        }
    }
}

struct Desk {
    tx: std::sync::mpsc::Sender<Msg>,
    hands: Arc<Fake>,
    pills: Arc<Mutex<Vec<Pill>>>,
    fell_back: Arc<Mutex<bool>>,
    /// The words shown while talking.
    seen: Arc<Mutex<Vec<String>>>,
    _turn: std::sync::MutexGuard<'static, ()>,
}
impl Desk {
    /// `voice`: the recording the microphone plays.
    fn new(turn: std::sync::MutexGuard<'static, ()>, settings: Settings, hands: Fake, voice: &std::path::Path) -> Self {
        unsafe { std::env::set_var("HARF_AUDIO_FIXTURE", voice) };
        let hands = Arc::new(hands);
        let (pills, fell_back) = (Arc::new(Mutex::new(Vec::new())), Arc::new(Mutex::new(false)));
        let seen: Arc<Mutex<Vec<String>>> = Arc::default();
        let (p, f, w) = (pills.clone(), fell_back.clone(), seen.clone());
        let news: OnNews = Arc::new(move |n| match n {
            News::Pill(x) => lock(&p).push(x),
            News::FellBack => *lock(&f) = true,
            News::Words { text, tail } => lock(&w).push(format!("{text}{tail}")),
            _ => {}
        });
        let tx = Controller::launch(
            Parts {
                hands: hands.clone(),
                news,
                sounds: Player::new(),
                models: local::Cache::default(),
                escape: Box::new(|_| {}),
                tells_holds: false,
            },
            settings,
        );
        Self { tx, hands, pills, fell_back, seen, _turn: turn }
    }
    fn ask(&self, r: Request) -> Response {
        let (tx, rx) = channel();
        self.tx.send(Msg::Ask(r, tx)).unwrap();
        rx.recv_timeout(Duration::from_secs(5)).unwrap()
    }
    /// Talks for `ms` and waits until everything is done.
    fn dictate(&self, ms: u64) -> Pill {
        assert_eq!(self.ask(Request::Start).error, None);
        std::thread::sleep(Duration::from_millis(ms));
        self.ask(Request::Stop);
        self.settle()
    }
    fn settle(&self) -> Pill {
        let until = Instant::now() + Duration::from_secs(60);
        std::thread::sleep(TAIL + Duration::from_millis(60));
        while self.ask(Request::Status).data["doing"] != "idle" {
            assert!(Instant::now() < until, "it never finished: {:?}", lock(&self.pills));
            std::thread::sleep(Duration::from_millis(20));
        }
        lock(&self.pills).last().cloned().expect("a pill")
    }
    fn typed(&self) -> Vec<(String, bool)> {
        lock(&self.hands.typed).clone()
    }
}

fn window(class: &str) -> Fake {
    Fake {
        window: Mutex::new(Some(Window { id: "1".into(), class: class.into(), title: "Notes".into() })),
        board: Mutex::new("what I copied before".into()),
        ..Default::default()
    }
}
fn online() -> Settings {
    Settings { mode: Mode::Online, set_up: true, fall_back: false, languages: vec!["fa".into(), "en".into()], ..Default::default() }
}
/// A tone, loud enough to pass for speech.
fn tone() -> PathBuf {
    let path = std::env::temp_dir().join(format!("harf-tone-{}.wav", std::process::id()));
    let pcm: Vec<i16> = (0..RATE * 2).map(|i| ((i as f32 * 0.17).sin() * 9000.0) as i16).collect();
    std::fs::write(&path, audio::wav(&pcm)).unwrap();
    path
}
fn server(url: String) {
    unsafe { std::env::set_var("HARF_GEMINI_URL", url) };
    harf_core::settings::set_api_key("test-key").unwrap();
}

#[test]
fn pastes_puts_the_clipboard_back_and_remembers() {
    let turn = home();
    server(gemini(Some("use effect hook"), Some("useEffect hook"), None));
    let d = Desk::new(turn, online(), window("firefox"), &tone());
    assert_eq!(d.dictate(700), Pill::Done { landed: Landed::Pasted, words: 2 });
    assert_eq!(d.typed(), [("useEffect hook".to_owned(), false)]);
    assert_eq!(*lock(&d.hands.board), "what I copied before");
    let e = &History::default().list("")[0];
    assert_eq!(
        (e.text.as_str(), e.heard.as_str(), e.status, e.app.as_str(), e.audio),
        ("useEffect hook", "use effect hook", Status::Pasted, "firefox", false)
    );
    assert_eq!(Stats::load().total().words, 2);
    let log = std::fs::read_to_string(harf_core::log::path()).unwrap();
    assert!(
        !log.contains("useEffect") && !log.contains("use effect") && !log.contains("test-key"),
        "the log holds no text and no key: {log}"
    );
}

#[test]
fn words_come_while_you_are_still_talking() {
    let turn = home();
    server(gemini(Some("so far so good"), None, None));
    let d = Desk::new(turn, Settings { cleanup: false, ..online() }, window("x"), &tone());
    d.ask(Request::Start);
    std::thread::sleep(Duration::from_millis(900));
    assert!(lock(&d.seen).iter().any(|w| w == "so far"), "{:?}", lock(&d.seen));
    d.ask(Request::Stop);
    d.settle();
    assert_eq!(d.typed()[0].0, "so far so good");
}

#[test]
fn terminals_and_windowless_desktops() {
    let turn = home();
    server(gemini(Some("don't lose me"), Some("don't lose me"), None));
    let d = Desk::new(turn, online(), window("foot"), &tone());
    d.dictate(600);
    assert_eq!(d.typed(), [("don't lose me".to_owned(), true)], "a terminal gets Ctrl+Shift+V");
    *lock(&d.hands.window) = Some(Window::default());
    assert_eq!(d.dictate(600), Pill::Done { landed: Landed::Copied, words: 3 });
    assert_eq!((d.typed().len(), lock(&d.hands.board).as_str()), (1, "don't lose me"), "with no window it stays on the clipboard");
}

#[test]
fn when_pasting_fails_the_text_stays_on_the_clipboard() {
    let turn = home();
    server(gemini(Some("still here"), None, None));
    let d = Desk::new(turn, Settings { cleanup: false, trailing_space: true, ..online() }, Fake { broken: true, ..window("x") }, &tone());
    assert_eq!(d.dictate(600), Pill::Done { landed: Landed::Copied, words: 2 });
    assert_eq!(*lock(&d.hands.board), "still here");
    assert_eq!(History::default().list("")[0].status, Status::Copied);
}

#[test]
fn a_broken_session_sends_the_recording_instead() {
    let turn = home();
    server(gemini(None, None, Some("from the recording")));
    let d = Desk::new(turn, online(), window("x"), &tone());
    d.dictate(700);
    assert_eq!(d.typed()[0].0, "from the recording");
}

#[test]
fn what_failed_can_be_tried_again() {
    let turn = home();
    server(gemini(None, None, None));
    let d = Desk::new(turn, online(), window("x"), &tone());
    assert_eq!(d.dictate(700), Pill::Failed(Failure::Network, true));
    let e = History::default().list("")[0].clone();
    assert_eq!((e.status, e.audio), (Status::Failed, true));
    assert!(d.typed().is_empty());
    server(gemini(Some("back online"), Some("Back online."), None));
    assert!(d.ask(Request::Retry { id: e.id.clone() }).ok);
    d.settle();
    let e = History::default().get(&e.id).unwrap();
    assert_eq!((e.text.as_str(), e.status, e.audio, e.error.as_str()), ("Back online.", Status::Copied, false, ""));
    assert!(d.ask(Request::Paste { id: e.id }).ok);
    std::thread::sleep(Duration::from_millis(1200));
    assert_eq!(d.typed()[0].0, "Back online.");
    assert!(d.ask(Request::Retry { id: "nope".into() }).error.is_some());
}

#[test]
fn cancelled_short_and_silent_dictations_leave_nothing() {
    let turn = home();
    server(gemini(Some(""), None, None));
    let d = Desk::new(turn, online(), window("x"), &tone());
    d.ask(Request::Start);
    std::thread::sleep(Duration::from_millis(500));
    d.ask(Request::Cancel);
    assert_eq!(d.settle(), Pill::Nothing(Nothing::Cancelled));
    assert_eq!(d.dictate(50), Pill::Nothing(Nothing::TooShort));
    assert_eq!(d.dictate(700), Pill::Nothing(Nothing::Silence));
    assert!(History::default().list("").is_empty() && d.typed().is_empty());
}

#[test]
fn cancelling_also_stops_one_that_is_being_written() {
    let turn = home();
    server(gemini(Some("not this"), Some("not this"), None));
    let d = Desk::new(turn, online(), window("x"), &tone());
    d.ask(Request::Start);
    std::thread::sleep(Duration::from_millis(600));
    d.ask(Request::Stop);
    std::thread::sleep(TAIL + Duration::from_millis(40));
    d.ask(Request::Cancel);
    assert_eq!(d.settle(), Pill::Nothing(Nothing::Cancelled));
    assert!(d.typed().is_empty() && History::default().list("").is_empty());
}

#[test]
fn the_next_one_can_start_before_the_last_is_written() {
    let turn = home();
    server(gemini(Some("words"), None, None));
    let d = Desk::new(turn, Settings { cleanup: false, ..online() }, window("x"), &tone());
    for _ in 0..3 {
        d.ask(Request::Start);
        std::thread::sleep(Duration::from_millis(500));
        d.ask(Request::Stop);
        std::thread::sleep(TAIL + Duration::from_millis(30));
    }
    d.settle();
    assert_eq!(d.typed().len(), 3);
    assert_eq!(*lock(&d.hands.board), "what I copied before");
    assert_eq!(History::default().list("").len(), 3);
}

#[test]
fn switched_off_or_not_set_up() {
    let turn = home();
    let d = Desk::new(turn, Settings { enabled: false, ..online() }, window("x"), &tone());
    assert!(d.ask(Request::Start).error.unwrap().contains("off"));
    d.tx.send(Msg::Settings(online())).unwrap();
    assert!(d.ask(Request::Start).error.is_some());
    assert_eq!(lock(&d.pills).last(), Some(&Pill::Failed(Failure::NoKey, false)));
    d.tx.send(Msg::Settings(Settings { mode: Mode::Local, ..online() })).unwrap();
    d.ask(Request::Start);
    assert_eq!(lock(&d.pills).last(), Some(&Pill::Failed(Failure::NoModel, false)));
}

#[test]
fn an_apps_rule_can_switch_it_off_there() {
    let turn = home();
    server(gemini(Some("hi there"), None, None));
    let mut s = Settings { cleanup: false, history: false, insert: Insert::Clipboard, ..online() };
    s.apps = vec![harf_core::settings::AppRule { app: "game".into(), off: true, ..Default::default() }];
    let d = Desk::new(turn, s, window("Game"), &tone());
    assert!(d.ask(Request::Start).error.unwrap().contains("this app"));
    *lock(&d.hands.window) = Some(Window { id: "2".into(), class: "notes".into(), title: String::new() });
    assert_eq!(d.dictate(600), Pill::Done { landed: Landed::Copied, words: 2 });
    assert!(History::default().list("").is_empty() && !paths::state().join("history").exists(), "history is off");
}

#[test]
fn a_modifier_key_opens_the_microphone_before_its_sure() {
    let turn = home();
    server(gemini(Some("early words"), None, None));
    let d = Desk::new(
        turn,
        Settings { cleanup: false, shortcut: "Right Ctrl".into(), trigger: Trigger::Hold, ..online() },
        window("x"),
        &tone(),
    );
    d.tx.send(Msg::Key(Input::Down)).unwrap();
    std::thread::sleep(Duration::from_millis(100));
    assert!(lock(&d.pills).is_empty(), "nothing is shown yet");
    d.tx.send(Msg::Key(Input::Up)).unwrap();
    std::thread::sleep(Duration::from_millis(400));
    assert!(lock(&d.pills).is_empty(), "it was Ctrl+C");
    d.tx.send(Msg::Key(Input::Down)).unwrap();
    std::thread::sleep(Duration::from_millis(900));
    d.tx.send(Msg::Key(Input::Up)).unwrap();
    d.settle();
    assert_eq!(d.typed()[0].0, "early words");
    let log = std::fs::read_to_string(harf_core::log::path()).unwrap();
    let lead: u32 = log.split("recording, online, ").nth(1).unwrap().split(' ').next().unwrap().parse().unwrap();
    assert!(lead >= 200, "{lead} ms from before the hold was certain");
}

#[test]
fn a_second_press_right_after_doesnt_lose_the_first() {
    let turn = home();
    server(gemini(Some("still here"), None, None));
    let d = Desk::new(
        turn,
        Settings { cleanup: false, shortcut: "Right Ctrl".into(), trigger: Trigger::Hold, ..online() },
        window("x"),
        &tone(),
    );
    d.tx.send(Msg::Key(Input::Down)).unwrap();
    std::thread::sleep(Duration::from_millis(900));
    for i in [Input::Up, Input::Down, Input::Up] {
        d.tx.send(Msg::Key(i)).unwrap();
        std::thread::sleep(Duration::from_millis(40));
    }
    d.settle();
    assert_eq!(d.typed()[0].0, "still here");
}

#[test]
fn trying_again_never_costs_the_text_there_was() {
    let turn = home();
    server(gemini(Some("good text"), None, None));
    let d = Desk::new(turn, Settings { cleanup: false, keep_audio: true, ..online() }, window("x"), &tone());
    d.dictate(700);
    let e = History::default().list("")[0].clone();
    assert_eq!((e.text.as_str(), e.status, e.audio), ("good text", Status::Pasted, true));
    server(gemini(None, None, None));
    assert!(d.ask(Request::Retry { id: e.id.clone() }).ok);
    assert!(d.ask(Request::Retry { id: e.id.clone() }).error.is_some(), "one at a time");
    d.settle();
    assert_eq!(History::default().get(&e.id).unwrap(), e);
    assert!(matches!(lock(&d.pills).last(), Some(Pill::Failed(Failure::Network, true))));
}

/// The real local engine, if its models are on this machine.
fn models() -> Option<PathBuf> {
    std::env::var_os("HARF_TEST_MODELS").map(PathBuf::from).filter(|p| p.join("en-fa.tzf").exists())
}

#[test]
fn local_dictation_and_falling_back_to_it() {
    let turn = home();
    let (Some(models), Some(voice)) = (models(), std::env::var_os("HARF_TEST_VOICE").map(PathBuf::from)) else { return };
    std::fs::create_dir_all(paths::data()).unwrap();
    std::os::unix::fs::symlink(models, paths::data().join("models")).unwrap();
    let s = Settings { mode: Mode::Local, languages: vec!["en".into(), "fa".into()], ..online() };
    let d = Desk::new(turn, s.clone(), window("x"), &voice);
    let secs = audio::read_wav(&std::fs::read(&voice).unwrap()).unwrap().len() as u64 * 1000 / RATE as u64;
    assert!(matches!(d.dictate(secs + 100), Pill::Done { landed: Landed::Pasted, .. }));
    let first = d.typed()[0].0.clone();
    assert!(first.split_whitespace().count() > 3, "{first}");
    assert_eq!(History::default().list("")[0].engine, "local");
    // Online, but Gemini can't be reached: the same words, from the local engine.
    unsafe { std::env::set_var("HARF_GEMINI_URL", "http://127.0.0.1:9") };
    harf_core::settings::set_api_key("k").unwrap();
    d.tx.send(Msg::Settings(Settings { mode: Mode::Online, fall_back: true, ..s })).unwrap();
    d.dictate(secs + 100);
    assert!(*lock(&d.fell_back));
    assert_eq!(d.typed()[1].0.split_whitespace().next(), first.split_whitespace().next());
}
