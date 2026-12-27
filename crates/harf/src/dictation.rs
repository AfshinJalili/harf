//! One dictation after another: the key opens the microphone, an engine listens along, and the
//! text goes where the cursor is. Everything runs on one thread that owns the state, except the
//! wait for the engine's answer: the next dictation can start while the last is being written.

use std::collections::VecDeque;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::mpsc::{Receiver, RecvTimeoutError, Sender, channel};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

use harf_core::audio::{self, HighPass, RATE};
use harf_core::engine::{Error, Heard, Job, Live, OnUpdate, Step, Update, gemini, local};
use harf_core::history::{Entry, History, Status};
use harf_core::ipc::{Request, Response};
use harf_core::settings::{self, Mode, Settings};
use harf_core::{log, stats::Stats, tidy, words};
use serde_json::json;

use crate::gesture::{Gesture, HOLD, Input, Kind, Order};
use crate::insert::{Hands, Landed, insert};
use crate::platform::mic::{self, Mic};
use crate::platform::shortcuts::Shortcut;
use crate::platform::sound::{Player, Sound};

/// Longer than anyone talks in one breath; protects against a key that never comes up.
const LONGEST: Duration = Duration::from_secs(10 * 60);
/// People let go of the key on their last syllable.
const TAIL: Duration = Duration::from_millis(180);
/// Shorter than any word.
const SHORTEST: usize = RATE * 3 / 10;
/// How long the microphone may stay open for a key that turns out to be for something else.
const ARMED: Duration = Duration::from_secs(3);

/// What the pill shows.
#[derive(Clone, Debug, PartialEq)]
pub enum Pill {
    Hidden,
    Listening {
        online: bool,
        latched: bool,
    },
    Transcribing,
    CleaningUp,
    Done {
        landed: Landed,
        words: usize,
    },
    /// Nothing was said, or it was cancelled.
    Nothing(Nothing),
    /// Whether what was said is in the history.
    Failed(Failure, bool),
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Nothing {
    Cancelled,
    TooShort,
    Silence,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Failure {
    NoModel,
    NoKey,
    BadKey,
    Quota,
    Network,
    NoMicrophone,
    CantCopy,
    Other,
}
impl From<&Error> for Failure {
    fn from(e: &Error) -> Self {
        match e {
            Error::NoModel => Self::NoModel,
            Error::NoKey => Self::NoKey,
            Error::BadKey => Self::BadKey,
            Error::Quota => Self::Quota,
            Error::Network(_) => Self::Network,
            Error::Silence | Error::Other(_) => Self::Other,
        }
    }
}

/// What the app as a whole is doing, for the tray and `harf status`.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Doing {
    #[default]
    Idle,
    Recording,
    Working,
    Off,
}

/// News for whoever shows them.
#[derive(Clone, Debug)]
pub enum News {
    Pill(Pill),
    Level(f32),
    Words {
        text: String,
        tail: String,
    },
    FellBack,
    Doing(Doing),
    /// The history or the statistics changed.
    History,
    Settings(Arc<Settings>),
}
pub type OnNews = Arc<dyn Fn(News) + Send + Sync>;

pub enum Msg {
    Key(Input),
    Cancel,
    PasteLast,
    Ask(Request, Sender<Response>),
    Mic(u64, mic::Heard),
    /// New settings, already saved.
    Settings(Settings),
    /// A paste is about to press its keys.
    Pasting,
    /// A finishing dictation is done.
    Finished,
    Quit,
}

/// What the controller needs from outside.
pub struct Parts {
    pub hands: Arc<dyn Hands>,
    pub news: OnNews,
    pub sounds: Player,
    pub models: local::Cache,
    /// Turns the Escape shortcut on while recording.
    pub escape: Box<dyn Fn(bool) + Send + Sync>,
    /// The desktop says when a modifier has been held alone; without that, time decides.
    pub tells_holds: bool,
}

struct Recording {
    /// Tells this microphone's audio from the last one's.
    serial: u64,
    mic: Mic,
    filter: HighPass,
    pcm: Vec<i16>,
    since: Instant,
    /// None while only armed.
    talk: Option<Talk>,
}
struct Talk {
    job: Job,
    live: Live,
    begun_ms: u64,
    begun: Instant,
    /// The key is up; the microphone stays open for the tail until then.
    ends: Option<Instant>,
}

/// Dictations paste in the order they were spoken.
#[derive(Default)]
struct Turns {
    waiting: Mutex<VecDeque<u64>>,
    moved: Condvar,
}
impl Turns {
    fn join(&self, me: u64) {
        lock(&self.waiting).push_back(me);
    }
    fn wait(&self, me: u64) {
        let waiting = lock(&self.waiting);
        let _ = self.moved.wait_timeout_while(waiting, Duration::from_secs(90), |w| w.front().is_some_and(|f| *f != me));
    }
    fn leave(&self, me: u64) {
        lock(&self.waiting).retain(|w| *w != me);
        self.moved.notify_all();
    }
}
fn lock<T>(m: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    m.lock().unwrap_or_else(std::sync::PoisonError::into_inner)
}

pub struct Controller {
    rx: Receiver<Msg>,
    tx: Sender<Msg>,
    parts: Arc<Parts>,
    settings: Arc<Settings>,
    kind: Kind,
    gesture: Gesture,
    recording: Option<Recording>,
    serial: u64,
    /// Dictations whose text isn't there yet.
    finishing: usize,
    turns: Arc<Turns>,
    /// The newest finishing dictation is cancelled when this holds its number.
    cancelled: Arc<Mutex<Vec<u64>>>,
    /// History entries being transcribed again.
    retrying: Arc<Mutex<Vec<String>>>,
    newest: u64,
    pasting: Option<Instant>,
    /// Whether Escape is ours, and whether it should be.
    escape: (bool, bool),
    /// The dictation the pill belongs to: an older one still being written doesn't cover it.
    on_screen: Arc<AtomicU64>,
}

impl Controller {
    pub fn launch(parts: Parts, settings: Settings) -> Sender<Msg> {
        let (tx, rx) = channel();
        let mut me = Self {
            rx,
            tx: tx.clone(),
            parts: Arc::new(parts),
            kind: Kind::default(),
            settings: Arc::new(Settings::default()),
            gesture: Gesture::default(),
            recording: None,
            serial: 0,
            finishing: 0,
            turns: Arc::default(),
            cancelled: Arc::default(),
            retrying: Arc::default(),
            newest: 0,
            pasting: None,
            escape: (false, false),
            on_screen: Arc::default(),
        };
        me.take(settings);
        std::thread::Builder::new().name("dictation".into()).spawn(move || me.run()).expect("a thread");
        tx
    }

    fn news(&self, n: News) {
        (self.parts.news)(n);
    }
    fn play(&self, s: Sound) {
        if self.settings.sounds {
            self.parts.sounds.play(s, self.settings.sound_volume);
        }
    }
    fn doing(&self) -> Doing {
        match &self.recording {
            Some(r) if r.talk.is_some() => Doing::Recording,
            _ if self.finishing > 0 => Doing::Working,
            _ if !self.settings.enabled => Doing::Off,
            _ => Doing::Idle,
        }
    }
    fn tell_doing(&self) {
        self.news(News::Doing(self.doing()));
    }

    fn take(&mut self, s: Settings) {
        self.kind = s.shortcut.parse::<Shortcut>().map_or(Kind::Key, |k| k.kind());
        // Only preload the local recognizer eagerly when Local mode is active. In Online mode it
        // loads lazily in ~350 ms in parallel while the user talks on the first dictation, saving
        // ~65-100 MiB of idle RAM and 6 worker threads at login.
        let load = s.set_up
            && s.mode == Mode::Local
            && (self.settings.languages != s.languages || !self.settings.set_up || self.settings.mode != s.mode);
        self.settings = Arc::new(s);
        let (days, most) = (self.settings.history_days, self.settings.history_max);
        std::thread::spawn(move || History::default().trim(days, most));
        self.news(News::Settings(self.settings.clone()));
        self.tell_doing();
        if load {
            // Reading the model takes a moment; do it before the first dictation needs it.
            let (models, languages) = (self.parts.models.clone(), self.settings.languages.clone());
            std::thread::spawn(move || {
                let _ = models.get(&languages);
            });
        }
    }

    fn run(&mut self) {
        loop {
            let now = Instant::now();
            let due = self.next_due();
            let msg = match due {
                Some(at) => match self.rx.recv_timeout(at.saturating_duration_since(now)) {
                    Ok(m) => m,
                    Err(RecvTimeoutError::Timeout) => {
                        self.due(Instant::now());
                        continue;
                    }
                    Err(RecvTimeoutError::Disconnected) => return,
                },
                None => match self.rx.recv() {
                    Ok(m) => m,
                    Err(_) => return,
                },
            };
            match msg {
                Msg::Key(input) => self.key(input),
                Msg::Cancel => self.cancel(),
                Msg::PasteLast => {
                    self.paste_last();
                }
                Msg::Mic(serial, heard) => self.hear(serial, heard),
                Msg::Settings(s) => self.take(s),
                Msg::Pasting => self.pasting = Some(Instant::now()),
                Msg::Finished => {
                    self.finishing = self.finishing.saturating_sub(1);
                    self.tell_doing();
                }
                Msg::Ask(request, answer) => {
                    let r = self.ask(request);
                    let _ = answer.send(r);
                }
                Msg::Quit => {
                    self.recording = None;
                    self.parts.models.clear();
                    (self.parts.escape)(false);
                    return;
                }
            }
            // Audio keeps coming, so timers can't rely on a quiet moment.
            self.due(Instant::now());
        }
    }

    fn next_due(&self) -> Option<Instant> {
        let recording = self.recording.as_ref().map(|r| match &r.talk {
            None => r.since + ARMED,
            Some(t) => t.ends.unwrap_or(t.begun + LONGEST),
        });
        recording.into_iter().chain(self.holds_at()).min()
    }
    fn holds_at(&self) -> Option<Instant> {
        // The desktop doesn't say so when a paste's keys came in between: to it, that was a shortcut.
        let paste = |at: Instant| self.pasting.is_some_and(|p| p <= at && p + HOLD + Duration::from_millis(100) > at);
        self.gesture.holds_at(self.kind).filter(|at| !self.parts.tells_holds || paste(*at))
    }
    fn due(&mut self, now: Instant) {
        self.timers(now);
        // Hyprland forgets how long a key has been held when a bind changes, so Escape waits for that.
        if self.escape.0 != self.escape.1 && !self.gesture.undecided() {
            self.escape.0 = self.escape.1;
            (self.parts.escape)(self.escape.1);
        }
    }
    fn timers(&mut self, now: Instant) {
        if self.holds_at().is_some_and(|at| now >= at) {
            self.key(Input::Held);
        }
        let Some(r) = &self.recording else { return };
        match &r.talk {
            None if now >= r.since + ARMED => {
                self.gesture.reset();
                self.recording = None;
            }
            Some(Talk { ends: Some(at), .. }) if now >= *at => self.finish(),
            Some(t) if t.ends.is_none() && now >= t.begun + LONGEST => {
                log!("recording ended after {} minutes", LONGEST.as_secs() / 60);
                self.gesture.reset();
                self.stop();
            }
            _ => {}
        }
    }

    fn key(&mut self, input: Input) {
        let order = self.gesture.step(input, self.settings.trigger, self.kind, Instant::now());
        let latched = matches!(self.recording, Some(Recording { talk: Some(_), .. })) && order.is_none() && input == Input::Up;
        match order {
            Some(Order::Arm) => self.arm(),
            Some(Order::Disarm) => drop(self.recording.take_if(|r| r.talk.is_none())),
            Some(Order::Start) => {
                if self.begin().is_err() {
                    self.gesture.reset();
                } else if self.kind == Kind::TappedModifier {
                    self.news(News::Pill(Pill::Listening { online: self.online(), latched: true }));
                }
            }
            Some(Order::Stop) => self.stop(),
            None if latched => self.news(News::Pill(Pill::Listening { online: self.online(), latched: true })),
            None => {}
        }
    }
    fn online(&self) -> bool {
        self.recording.as_ref().and_then(|r| r.talk.as_ref()).is_some_and(|t| t.job.settings.mode == Mode::Online)
    }

    /// Opens the microphone. Nothing is shown, and nothing leaves this process.
    fn arm(&mut self) {
        if !self.settings.enabled {
            return;
        }
        // Pressed again right after letting go: the last one is over, and this may be the next.
        if matches!(&self.recording, Some(Recording { talk: Some(Talk { ends: Some(_), .. }), .. })) {
            self.finish();
        }
        if self.recording.is_some() {
            return;
        }
        self.serial += 1;
        let (serial, tx) = (self.serial, self.tx.clone());
        let mic = Mic::open(&self.settings.microphone, move |h| {
            let _ = tx.send(Msg::Mic(serial, h));
        });
        self.recording = Some(Recording { serial, mic, filter: HighPass::default(), pcm: Vec::new(), since: Instant::now(), talk: None });
    }

    fn begin(&mut self) -> Result<(), &'static str> {
        if !self.settings.enabled {
            return Err("dictation is switched off");
        }
        if let Some(Recording { talk: Some(t), .. }) = &mut self.recording {
            // A new press during the tail goes on with the same recording.
            t.ends = None;
            return Ok(());
        }
        // The microphone first: people are talking already.
        self.arm();
        let window = self.parts.hands.window().unwrap_or_default();
        let settings = self.settings.for_app(&window.class);
        if !settings.enabled {
            self.recording = None;
            return Err("dictation is switched off in this app");
        }
        let job = Job { words: words::load(), key: settings::api_key(), window: (window.class, window.title), settings };
        let trouble = match job.settings.mode {
            Mode::Local if !local::missing(&job.settings.languages).is_empty() || job.settings.languages.is_empty() => {
                Some(Failure::NoModel)
            }
            Mode::Online if job.key.is_none() && !(job.settings.fall_back && local::missing(&job.settings.languages).is_empty()) => {
                Some(Failure::NoKey)
            }
            _ => None,
        };
        if let Some(f) = trouble {
            self.recording = None;
            self.play(Sound::Error);
            self.news(News::Pill(Pill::Failed(f, false)));
            return Err("Harf isn't set up yet");
        }
        let online = job.settings.mode == Mode::Online && job.key.is_some();
        let (news, screen, me) = (self.parts.news.clone(), self.on_screen.clone(), self.serial);
        screen.store(me, Ordering::Relaxed);
        let on: OnUpdate = Arc::new(move |u| {
            if screen.load(Ordering::Relaxed) != me {
                return;
            }
            news(match u {
                Update::Lang(_) => return,
                Update::Text { text, tail } => News::Words { text, tail },
                Update::Step(Step::Transcribing) => News::Pill(Pill::Transcribing),
                Update::Step(Step::CleaningUp) => News::Pill(Pill::CleaningUp),
                Update::FellBack => News::FellBack,
            });
        });
        let live =
            if online { gemini::start(&self.parts.models, job.clone(), on) } else { local::start(&self.parts.models, job.clone(), on) };
        if let Some(step) = job.settings.mic_boost {
            std::thread::spawn(move || mic::cap_boost(step));
        }
        if job.settings.pause_media {
            std::thread::spawn(crate::platform::media::pause);
        }
        let Some(r) = &mut self.recording else { return Err("no microphone") };
        live.push(&r.pcm);
        log!("recording, {}, {} ms of audio already there", if online { "online" } else { "local" }, r.pcm.len() * 1000 / RATE);
        r.talk = Some(Talk { job, live, begun_ms: harf_core::paths::now_ms(), begun: Instant::now(), ends: None });
        self.escape.1 = true;
        self.play(Sound::Start);
        self.news(News::Words { text: String::new(), tail: String::new() });
        self.news(News::Pill(Pill::Listening { online, latched: false }));
        self.tell_doing();
        Ok(())
    }

    fn hear(&mut self, serial: u64, heard: mic::Heard) {
        let Some(r) = self.recording.as_mut().filter(|r| r.serial == serial) else { return };
        match heard {
            mic::Heard::Audio(mut pcm) => {
                r.filter.run(&mut pcm);
                r.pcm.extend(&pcm);
                if let Some(t) = &r.talk {
                    t.live.push(&pcm);
                    let level = audio::level(&pcm);
                    self.news(News::Level(level));
                }
            }
            mic::Heard::Gone(why) => {
                log!("microphone: {why}");
                if r.talk.is_none() {
                    // Said when the key turns out to be for dictating, which opens it again.
                    self.recording = None;
                    return;
                }
                self.gesture.reset();
                // What was said before it went away still counts.
                if r.pcm.len() > RATE {
                    self.finish();
                } else {
                    self.recording = None;
                    self.ended();
                    self.play(Sound::Error);
                    self.news(News::Pill(Pill::Failed(Failure::NoMicrophone, false)));
                    self.tell_doing();
                }
            }
        }
    }

    /// After every recording, however it ended.
    fn ended(&mut self) {
        self.escape.1 = false;
        if self.settings.pause_media {
            std::thread::spawn(crate::platform::media::resume);
        }
    }

    /// The key is up: listen a moment longer, then finish.
    fn stop(&mut self) {
        if let Some(Recording { talk: Some(t), .. }) = &mut self.recording
            && t.ends.is_none()
        {
            t.ends = Some(Instant::now() + TAIL);
        }
    }

    fn cancel(&mut self) {
        self.gesture.reset();
        if let Some(r) = self.recording.take() {
            if r.talk.is_some() {
                self.ended();
                log!("cancelled");
                self.play(Sound::Stop);
                self.news(News::Pill(Pill::Nothing(Nothing::Cancelled)));
            }
        } else if self.finishing > 0 {
            lock(&self.cancelled).push(self.newest);
        }
        self.tell_doing();
    }

    fn finish(&mut self) {
        let Some(r) = self.recording.take() else { return };
        let Some(talk) = r.talk else { return };
        self.ended();
        drop(r.mic);
        let pcm = r.pcm;
        if pcm.len() < SHORTEST + (RATE as u128 * TAIL.as_millis() / 1000) as usize {
            log!("too short: {} ms", pcm.len() * 1000 / RATE);
            self.news(News::Pill(Pill::Nothing(Nothing::TooShort)));
            return self.tell_doing();
        }
        self.play(Sound::Stop);
        self.news(News::Pill(Pill::Transcribing));
        self.newest = r.serial;
        self.finishing += 1;
        self.tell_doing();
        self.turns.join(r.serial);
        let (parts, turns, cancelled, tx, me, screen) =
            (self.parts.clone(), self.turns.clone(), self.cancelled.clone(), self.tx.clone(), r.serial, self.on_screen.clone());
        // Another dictation may be on screen by the time this one is done.
        std::thread::spawn(move || {
            let is_cancelled = || lock(&cancelled).contains(&me);
            let my_turn = || {
                turns.wait(me);
                let _ = tx.send(Msg::Pasting);
            };
            let pill = complete(&parts, talk, &pcm, &is_cancelled, my_turn);
            turns.leave(me);
            lock(&cancelled).retain(|c| *c != me);
            if screen.load(Ordering::Relaxed) == me {
                (parts.news)(News::Pill(pill));
            }
            let _ = tx.send(Msg::Finished);
        });
    }

    fn paste_last(&self) -> Response {
        match History::default().list("").into_iter().find(|e| !e.text.is_empty()) {
            Some(e) => self.paste(e),
            None => Response::error("there's no dictation yet"),
        }
    }
    fn paste(&self, e: Entry) -> Response {
        let (parts, settings, turns, tx) = (self.parts.clone(), self.settings.clone(), self.turns.clone(), self.tx.clone());
        std::thread::spawn(move || {
            // The shortcut's own keys may still be down.
            std::thread::sleep(Duration::from_millis(180));
            turns.wait(0);
            let _ = tx.send(Msg::Pasting);
            match insert(&*parts.hands, &e.text, &settings) {
                Ok(landed) => (parts.news)(News::Pill(Pill::Done { landed, words: e.text.split_whitespace().count() })),
                Err(why) => {
                    log!("paste: {why}");
                    (parts.news)(News::Pill(Pill::Failed(Failure::CantCopy, true)));
                }
            }
        });
        Response::ok()
    }

    fn retry(&mut self, id: &str) -> Response {
        let history = History::default();
        let Some(entry) = history.get(id) else { return Response::error("there's no such dictation") };
        if lock(&self.retrying).contains(&entry.id) || entry.status == Status::Working {
            return Response::error("it's being written already");
        }
        let Some(pcm) = history.audio(id) else { return Response::error("its recording wasn't kept") };
        lock(&self.retrying).push(entry.id.clone());
        let job = Job {
            settings: (*self.settings).clone(),
            words: words::load(),
            key: settings::api_key(),
            window: (entry.app.clone(), String::new()),
        };
        self.finishing += 1;
        self.tell_doing();
        let (parts, tx, retrying) = (self.parts.clone(), self.tx.clone(), self.retrying.clone());
        std::thread::spawn(move || {
            let _ = history.save(&Entry { status: Status::Working, retried: harf_core::paths::now_ms(), ..entry.clone() });
            (parts.news)(News::History);
            let t = Instant::now();
            let quiet: OnUpdate = Arc::new(|_| {});
            let result = if job.settings.mode == Mode::Online && job.key.is_some() {
                gemini::file(&parts.models, &job, &pcm, quiet).or_else(|e| fall_back(&parts, &job, &pcm, e))
            } else {
                local::file(&parts.models, &job, &pcm)
            };
            let mut e = entry;
            match result {
                Ok(h) => fill(&mut e, &h, &job, t.elapsed(), Status::Copied),
                // The text it had is better than none.
                Err(why) if !e.text.is_empty() => {
                    log!("trying again didn't work: {why}");
                    (parts.news)(News::Pill(Pill::Failed(Failure::from(&why), true)));
                }
                Err(why) => (e.status, e.error) = (Status::Failed, why.to_string()),
            }
            // It may have been deleted in the meantime.
            if history.get(&e.id).is_some() {
                let _ = history.save(&e);
            }
            lock(&retrying).retain(|r| *r != e.id);
            if e.status != Status::Failed && !job.settings.keep_audio {
                history.drop_audio(&e.id);
            }
            (parts.news)(News::History);
            let _ = tx.send(Msg::Finished);
        });
        Response::ok()
    }

    fn ask(&mut self, request: Request) -> Response {
        let result = |r: Result<(), &str>| r.map_or_else(Response::error, |()| Response::ok());
        let recording = matches!(self.recording, Some(Recording { talk: Some(Talk { ends: None, .. }), .. }));
        match request {
            Request::Key { up } => {
                self.key(if up { Input::Up } else { Input::Down });
                Response::ok()
            }
            Request::Start if recording => Response::ok(),
            Request::Start => {
                let r = self.begin();
                if r.is_ok() {
                    self.gesture.latch();
                }
                result(r)
            }
            Request::Stop => {
                self.gesture.reset();
                self.stop();
                Response::ok()
            }
            Request::Toggle => self.ask(if recording { Request::Stop } else { Request::Start }),
            Request::Cancel => {
                self.cancel();
                Response::ok()
            }
            Request::PasteLast => self.paste_last(),
            Request::Paste { id } => match History::default().get(&id) {
                Some(e) if !e.text.is_empty() => self.paste(e),
                _ => Response::error("there's no such dictation"),
            },
            Request::Retry { id } => self.retry(&id),
            Request::Reload => {
                self.take(Settings::load());
                self.news(News::History);
                Response::ok()
            }
            Request::Status => Response::with(json!({
                "doing": match self.doing() { Doing::Idle => "idle", Doing::Recording => "recording", Doing::Working => "working", Doing::Off => "off" },
                "mode": self.settings.mode,
                "version": env!("CARGO_PKG_VERSION"),
                "pid": std::process::id(),
            })),
            Request::Show { .. } | Request::Panel | Request::Quit => Response::error("not here"),
        }
    }
}

/// The local engine instead of the online one, if it can.
fn fall_back(parts: &Parts, job: &Job, pcm: &[i16], why: Error) -> Result<Heard, Error> {
    if !job.settings.fall_back || !why.local_can_help() || !local::missing(&job.settings.languages).is_empty() {
        return Err(why);
    }
    log!("online didn't work ({why}); using the local model");
    (parts.news)(News::FellBack);
    local::file(&parts.models, job, pcm).map_err(|e| if e == Error::Silence { why } else { e })
}

fn fill(e: &mut Entry, h: &Heard, job: &Job, took: Duration, status: Status) {
    let text = tidy::tidy(&h.text, &job.settings, &job.words, h.cleaned);
    let raw = if h.raw.is_empty() { &h.text } else { &h.raw };
    e.heard = if *raw == text { String::new() } else { raw.clone() };
    e.text = text;
    e.engine = if h.online { "online" } else { "local" }.into();
    e.model.clone_from(&h.model);
    e.lang.clone_from(&h.lang);
    e.took = took.as_millis() as u32;
    e.status = status;
    e.error.clear();
}

/// From the end of the recording to the text at the cursor. Returns what to tell the user.
fn complete(parts: &Parts, talk: Talk, pcm: &[i16], cancelled: &dyn Fn() -> bool, my_turn: impl Fn()) -> Pill {
    let Talk { job, live, begun_ms, .. } = talk;
    let s = &job.settings;
    let secs = pcm.len() as f32 / RATE as f32;
    let history = History::default();
    let mut entry =
        Entry { id: format!("{begun_ms}-{}", std::process::id()), at: begun_ms, secs, app: job.window.0.clone(), ..Default::default() };
    // Kept until there is text, so nothing that was said can get lost.
    let audible = audio::audible(pcm);
    if s.history && audible {
        history.trim(s.history_days, s.history_max);
        let _ = history.save(&entry).and_then(|()| history.save_audio(&entry.id, pcm));
        (parts.news)(News::History);
    }
    let id = entry.id.clone();
    let forget = || {
        history.delete(&id);
        (parts.news)(News::History);
    };
    let t = Instant::now();
    let result = live.finish(Duration::from_secs(45) + Duration::from_secs_f32(secs)).or_else(|e| fall_back(parts, &job, pcm, e));
    if cancelled() {
        forget();
        return Pill::Nothing(Nothing::Cancelled);
    }
    let heard = match result {
        Ok(h) => h,
        Err(Error::Silence) => {
            log!("no speech in {secs:.1} s, peak {}", audio::peak(pcm));
            forget();
            return Pill::Nothing(Nothing::Silence);
        }
        Err(e) => {
            log!("failed after {secs:.1} s of audio: {e}");
            (entry.status, entry.error) = (Status::Failed, e.to_string());
            if s.history && audible {
                let _ = history.save(&entry);
                (parts.news)(News::History);
            }
            if s.sounds {
                parts.sounds.play(Sound::Error, s.sound_volume);
            }
            return Pill::Failed(Failure::from(&e), s.history && audible);
        }
    };
    let took = t.elapsed();
    fill(&mut entry, &heard, &job, took, Status::Copied);
    if entry.text.is_empty() {
        forget();
        return Pill::Nothing(Nothing::Silence);
    }
    // Saved before it's pasted: if it lands nowhere it's still here.
    if s.history {
        let _ = history.save(&entry);
        (parts.news)(News::History);
    }
    my_turn();
    if cancelled() {
        forget();
        return Pill::Nothing(Nothing::Cancelled);
    }
    let landed = insert(&*parts.hands, &entry.text, s);
    let words = entry.text.split_whitespace().count();
    log!(
        "{secs:.1} s of audio, {} {}, text after {} ms, {words} words, {}",
        entry.engine,
        entry.model,
        took.as_millis(),
        match &landed {
            Ok(Landed::Pasted) => "pasted",
            Ok(Landed::Copied) => "copied",
            Err(_) => "not copied",
        }
    );
    if s.history {
        entry.status = if landed == Ok(Landed::Pasted) { Status::Pasted } else { Status::Copied };
        let _ = history.save(&entry);
        if !s.keep_audio {
            history.drop_audio(&entry.id);
        }
    }
    let mut stats = Stats::load();
    stats.add(begun_ms, &entry.text, secs);
    let _ = stats.save();
    (parts.news)(News::History);
    match landed {
        Ok(landed) => {
            if s.sounds && landed == Landed::Copied {
                parts.sounds.play(Sound::Done, s.sound_volume);
            }
            Pill::Done { landed, words }
        }
        Err(e) => {
            log!("clipboard: {e}");
            Pill::Failed(Failure::CantCopy, s.history)
        }
    }
}

#[cfg(test)]
#[path = "dictation_tests.rs"]
mod tests;
