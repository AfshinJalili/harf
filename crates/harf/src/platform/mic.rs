//! The microphone, through PulseAudio's interface, which PipeWire speaks too. The server resamples
//! to what the engines want, and the recording shows up under Harf's name in the volume control.

use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

use harf_core::audio::{RATE, read_wav};
use libpulse_binding::def::BufferAttr;
use libpulse_binding::sample::{Format, Spec};
use libpulse_binding::stream::Direction;
use libpulse_simple_binding::Simple;

/// 20 ms.
const CHUNK: usize = RATE / 50;

/// An open microphone. Dropping it closes it.
pub struct Mic {
    stop: Arc<AtomicBool>,
    thread: Option<std::thread::JoinHandle<()>>,
}

/// What the microphone sends.
pub enum Heard {
    Audio(Vec<i16>),
    /// It couldn't be opened, or it went away.
    Gone(String),
}

fn spec() -> Spec {
    Spec { format: Format::S16le, channels: 1, rate: RATE as u32 }
}

impl Mic {
    /// Records from `source` (empty: the default) until dropped. `to` runs on the mic's thread.
    pub fn open(source: &str, to: impl Fn(Heard) + Send + 'static) -> Self {
        let stop = Arc::new(AtomicBool::new(false));
        let (flag, source) = (stop.clone(), source.to_owned());
        let thread = std::thread::Builder::new()
            .name("microphone".into())
            .spawn(move || {
                if let Some(file) = std::env::var_os("HARF_AUDIO_FIXTURE") {
                    return fixture(std::path::Path::new(&file), &flag, &to);
                }
                record(&source, &flag, &to);
            })
            .ok();
        Self { stop, thread }
    }

    /// Stops and waits for the last of the audio.
    pub fn close(mut self) {
        self.stop.store(true, Ordering::Relaxed);
        if let Some(t) = self.thread.take() {
            let _ = t.join();
        }
    }
}
impl Drop for Mic {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::Relaxed);
    }
}

fn record(source: &str, stop: &AtomicBool, to: &impl Fn(Heard)) {
    let attr = BufferAttr { maxlength: u32::MAX, tlength: u32::MAX, prebuf: u32::MAX, minreq: u32::MAX, fragsize: (CHUNK * 2) as u32 };
    let open = |device: Option<&str>| Simple::new(None, "Harf", Direction::Record, device, "Dictation", &spec(), None, Some(&attr));
    let chosen = Some(source).filter(|s| !s.is_empty());
    let stream = match open(chosen) {
        // An unplugged microphone shouldn't stop anyone from dictating.
        Err(e) if chosen.is_some() => {
            harf_core::log!("microphone {source}: {e}; using the default one");
            open(None)
        }
        r => r,
    };
    let stream = match stream {
        Ok(s) => s,
        Err(e) => return to(Heard::Gone(e.to_string().unwrap_or_default())),
    };
    let mut buf = [0u8; CHUNK * 2];
    while !stop.load(Ordering::Relaxed) {
        if let Err(e) = stream.read(&mut buf) {
            return to(Heard::Gone(e.to_string().unwrap_or_default()));
        }
        to(Heard::Audio(buf.as_chunks::<2>().0.iter().map(|b| i16::from_le_bytes(*b)).collect()));
    }
}

/// Plays a WAV file as if someone were talking, then silence. For tests and demos.
fn fixture(file: &std::path::Path, stop: &AtomicBool, to: &impl Fn(Heard)) {
    let pcm = match std::fs::read(file).map_err(|e| e.to_string()).and_then(|b| read_wav(&b).map_err(str::to_owned)) {
        Ok(p) => p,
        Err(e) => return to(Heard::Gone(e)),
    };
    let start = Instant::now();
    let mut chunks = pcm.chunks(CHUNK);
    for i in 1u32.. {
        if stop.load(Ordering::Relaxed) {
            return;
        }
        to(Heard::Audio(chunks.next().map_or_else(|| vec![0; CHUNK], <[i16]>::to_vec)));
        std::thread::sleep((start + Duration::from_millis(20) * i).saturating_duration_since(Instant::now()));
    }
}

/// A microphone to choose from.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Source {
    pub name: String,
    pub label: String,
    pub default: bool,
}

/// The microphones there are, without the monitors of loudspeakers.
pub fn sources() -> Vec<Source> {
    use libpulse_binding::callbacks::ListResult;
    use libpulse_binding::context::{Context, FlagSet, State};
    use libpulse_binding::mainloop::standard::{IterateResult, Mainloop};
    use std::cell::RefCell;
    use std::rc::Rc;

    let Some(mut main) = Mainloop::new() else { return Vec::new() };
    let Some(mut context) = Context::new(&main, "Harf") else { return Vec::new() };
    if context.connect(None, FlagSet::NOAUTOSPAWN, None).is_err() {
        return Vec::new();
    }
    let until = Instant::now() + Duration::from_secs(3);
    let mut turn = |done: &dyn Fn() -> bool| {
        while !done() {
            if Instant::now() > until || matches!(main.iterate(false), IterateResult::Quit(_) | IterateResult::Err(_)) {
                return false;
            }
            std::thread::sleep(Duration::from_millis(2));
        }
        true
    };
    let context = Rc::new(RefCell::new(context));
    let state = || context.borrow().get_state();
    if !turn(&|| matches!(state(), State::Ready | State::Failed | State::Terminated)) || state() != State::Ready {
        return Vec::new();
    }
    let default = Rc::new(RefCell::new(None::<String>));
    let list = Rc::new(RefCell::new((Vec::<Source>::new(), false)));
    let introspect = context.borrow().introspect();
    let _server = introspect.get_server_info({
        let default = default.clone();
        move |i| *default.borrow_mut() = Some(i.default_source_name.as_deref().unwrap_or_default().to_owned())
    });
    let _sources = introspect.get_source_info_list({
        let list = list.clone();
        move |r| match r {
            ListResult::Item(s) if s.monitor_of_sink.is_none() => {
                let name = s.name.as_deref().unwrap_or_default().to_owned();
                let label = s.description.as_deref().unwrap_or(&name).to_owned();
                list.borrow_mut().0.push(Source { name, label, default: false });
            }
            ListResult::Item(_) => {}
            ListResult::End | ListResult::Error => list.borrow_mut().1 = true,
        }
    });
    turn(&|| list.borrow().1 && default.borrow().is_some());
    context.borrow_mut().disconnect();
    let default = default.borrow().clone().unwrap_or_default();
    let mut found = list.borrow().0.clone();
    for s in &mut found {
        s.default = s.name == default;
    }
    found.sort_by_key(|s| !s.default);
    found
}

/// Caps ALSA's "Internal Mic Boost". Some laptop microphones hum at +20 and +30 dB, louder than
/// the voice. Needs `amixer`; without it nothing happens.
pub fn cap_boost(step: u8) {
    let run = |args: &[&str]| std::process::Command::new("amixer").args(args).stderr(std::process::Stdio::null()).output().ok().map(|o| String::from_utf8_lossy(&o.stdout).into_owned());
    let cards = std::fs::read_to_string("/proc/asound/cards").unwrap_or_default();
    for card in cards.lines().filter_map(|l| l.split_whitespace().next()).filter(|c| c.parse::<u32>().is_ok()) {
        let Some(now) = run(&["-c", card, "sget", "Internal Mic Boost"]) else { return };
        let level = now.split("Front Left: ").nth(1).and_then(|s| s.split_whitespace().next()).and_then(|n| n.parse::<u8>().ok());
        if level.is_some_and(|l| l > step) {
            run(&["-q", "-c", card, "sset", "Internal Mic Boost", &step.to_string()]);
            harf_core::log!("microphone boost of card {card} set to {step}");
        }
    }
}
