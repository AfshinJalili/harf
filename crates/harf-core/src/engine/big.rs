//! The accurate models: cohere-transcribe through transcribe.cpp, on the graphics card if there is
//! one. They're some fifty times the size of the ones in `local`, which shows words while you talk;
//! these write the text you get.
//!
//! They live in a process of their own. A graphics driver that crashes then costs a dictation
//! nothing, and when you haven't talked for a while the process ends and its gigabytes are free.

use std::collections::HashMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::path::PathBuf;
use std::process::{Child, ChildStdin, ChildStdout, Command, Stdio};
use std::sync::mpsc::{Receiver, Sender, channel};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::{Duration, Instant};

use serde_json::{Value, json};

use crate::audio::RATE;
use crate::models::{self, Model};

/// What starts this process: `harf __ear`.
pub const COMMAND: &str = "__ear";
/// How long the models stay in memory after the last dictation.
const IDLE: Duration = Duration::from_secs(3 * 60);
/// Upper bound on a single request's audio length (20 minutes) to guard against malformed headers.
const MAX_SAMPLES: usize = 20 * 60 * RATE;

/// Whether this processor can run them: they're built for one from 2013 or later.
pub fn possible() -> bool {
    #[cfg(target_arch = "x86_64")]
    return is_x86_feature_detected!("avx2") && is_x86_feature_detected!("fma") && is_x86_feature_detected!("f16c");
    #[cfg(not(target_arch = "x86_64"))]
    true
}

/// The accurate model for a language, if it's here.
fn installed(lang: &str) -> Option<&'static Model> {
    models::accurate(lang).filter(|m| possible() && models::installed(&models::dir(), m))
}

/// Whether every one of these languages has its accurate model here.
pub fn ready(langs: &[String]) -> bool {
    !langs.is_empty() && langs.iter().all(|l| installed(l).is_some())
}

/// The process and the two ends of its pipe.
struct Ear {
    child: Child,
    to: ChildStdin,
    from: BufReader<ChildStdout>,
    used: Instant,
}
impl Drop for Ear {
    fn drop(&mut self) {
        let _ = self.child.kill();
        let _ = self.child.wait();
    }
}

impl Ear {
    fn start() -> std::io::Result<Self> {
        // By this name it's found also after an update has replaced the file.
        let mut child =
            Command::new("/proc/self/exe").arg(COMMAND).stdin(Stdio::piped()).stdout(Stdio::piped()).stderr(Stdio::null()).spawn()?;
        let gone = || std::io::Error::other("no pipe");
        let to = child.stdin.take().ok_or_else(gone)?;
        let from = BufReader::new(child.stdout.take().ok_or_else(gone)?);
        Ok(Self { child, to, from, used: Instant::now() })
    }

    /// No audio: only loads the model.
    fn ask(&mut self, file: &PathBuf, lang: &str, audio: &[f32]) -> Result<String, String> {
        let head = json!({ "model": file, "lang": lang, "samples": audio.len() });
        let mut bytes = format!("{head}\n").into_bytes();
        bytes.extend(audio.iter().flat_map(|s| s.to_le_bytes()));
        self.to.write_all(&bytes).and_then(|()| self.to.flush()).map_err(|e| e.to_string())?;
        let mut line = String::new();
        self.from.read_line(&mut line).map_err(|e| e.to_string())?;
        let answer: Value = serde_json::from_str(&line).map_err(|_| "it stopped".to_owned())?;
        self.used = Instant::now();
        match (answer["text"].as_str(), answer["error"].as_str()) {
            (Some(text), _) => {
                if !audio.is_empty() {
                    crate::log!("{lang}: {:.1} s of speech in {} ms", audio.len() as f32 / RATE as f32, answer["ms"]);
                }
                Ok(text.to_owned())
            }
            (_, e) => Err(e.unwrap_or("no answer").to_owned()),
        }
    }
}

/// Starts the process when it's needed and ends it when it isn't.
#[derive(Clone, Default)]
pub struct Big {
    ear: Arc<Mutex<Option<Ear>>>,
    watching: Arc<std::sync::atomic::AtomicBool>,
}

impl Big {
    fn ask(&self, lang: &str, audio: &[f32]) -> Result<String, String> {
        let model = installed(lang).ok_or("no model")?;
        let file = models::dir().join(model.file);
        let mut slot = self.ear.lock().unwrap_or_else(PoisonError::into_inner);
        let ear = match slot.as_mut() {
            Some(ear) => ear,
            None => {
                self.look_after();
                slot.insert(Ear::start().map_err(|e| e.to_string())?)
            }
        };
        let answer = ear.ask(&file, lang, audio);
        if let Err(e) = &answer {
            crate::log!("the accurate model: {e}");
            *slot = None;
        }
        answer
    }

    /// What was said in a piece of a dictation.
    fn write(&self, lang: &str, audio: &[f32]) -> Result<String, String> {
        // The second time in a new process.
        let text = self.ask(lang, audio).or_else(|_| self.ask(lang, audio))?;
        if !stuck(&text) || audio.len() < 4 * RATE {
            return Ok(text);
        }
        crate::log!("the accurate model repeats itself: again in halves");
        let cut = super::local::quietest(audio, audio.len() / 3..audio.len() * 2 / 3);
        Ok(super::join(&self.write(lang, &audio[..cut])?, &self.write(lang, &audio[cut..])?))
    }

    /// Ends the process once it hasn't been used for a while. At most one watchdog thread exists.
    fn look_after(&self) {
        use std::sync::atomic::Ordering;
        if self.watching.swap(true, Ordering::AcqRel) {
            return;
        }
        let slot = Arc::downgrade(&self.ear);
        let watching = self.watching.clone();
        let spawned = std::thread::Builder::new().name("ear watchdog".into()).spawn(move || {
            loop {
                std::thread::sleep(Duration::from_secs(30));
                let Some(slot) = slot.upgrade() else {
                    watching.store(false, Ordering::Release);
                    return;
                };
                let mut slot = slot.lock().unwrap_or_else(PoisonError::into_inner);
                match slot.as_ref() {
                    Some(ear) if ear.used.elapsed() < IDLE => {}
                    _ => {
                        *slot = None;
                        watching.store(false, Ordering::Release);
                        return;
                    }
                }
            }
        });
        if spawned.is_err() {
            self.watching.store(false, Ordering::Release);
        }
    }

    /// Ends the process now.
    pub fn clear(&self) {
        *self.ear.lock().unwrap_or_else(PoisonError::into_inner) = None;
    }
}

/// Whether a text says the same few words over and over, as a model does that has lost its way.
fn stuck(text: &str) -> bool {
    let words: Vec<&str> = text.split_whitespace().collect();
    (1..=4).any(|n| {
        let mut same = 0;
        (n..words.len()).any(|i| {
            same = if words[i] == words[i - n] { same + 1 } else { 0 };
            same >= 5 * n
        })
    })
}

/// A piece of a dictation, given to the model.
struct Piece {
    range: std::ops::Range<usize>,
    lang: usize,
    text: Receiver<Option<String>>,
}

/// One dictation, written piece by piece while it goes on.
pub struct Writer {
    langs: Vec<String>,
    work: Sender<Work>,
    pieces: Vec<Piece>,
    preloaded: Vec<bool>,
}

enum Work {
    Preload(String),
    Transcribe(String, Vec<f32>, Sender<Option<String>>),
}

/// How much speech a model takes at once; more is cut at a pause. The Persian one starts to skip and
/// to repeat itself after that.
fn most(lang: &str) -> usize {
    if crate::lang::base(lang) == "fa" { 24 * RATE } else { 33 * RATE }
}
/// It writes best what it hears in one piece, so none is cut off that's shorter.
const LEAST: usize = 8 * RATE;

/// The silence around what a model hears. In a quiet room's noise it makes something up: a word before
/// the first one, or another end for the last sentence. Without any silence it leaves words out or
/// goes on after the end. Measured on dictations: with 0.7 s it starts to make things up again.
const FRAME: usize = RATE * 3 / 10;

/// A stretch of speech in silence.
fn framed(speech: &[f32]) -> Vec<f32> {
    let mut out = vec![0.0; speech.len() + 2 * FRAME];
    out[FRAME..FRAME + speech.len()].copy_from_slice(speech);
    out
}

/// Where someone talks: the stretches the voice detector found.
type Speech = [(usize, usize)];

/// Where to cut a stretch that begins at `from`: in the longest pause, or where it's quietest.
fn pause(audio: &[f32], speech: &Speech, from: usize, most: usize) -> usize {
    speech
        .windows(2)
        .map(|w| (w[0].1, w[1].0))
        .filter(|(a, b)| (from + LEAST..from + most).contains(&usize::midpoint(*a, *b)))
        .max_by_key(|(a, b)| b - a)
        .map_or_else(|| super::local::quietest(audio, from + most / 2..from + most), |(a, b)| usize::midpoint(a, b))
}

impl Writer {
    /// None if one of `langs` has no accurate model here: all of a dictation is written in one way.
    pub fn new(big: &Big, langs: &[String]) -> Option<Self> {
        if !ready(langs) {
            return None;
        }
        let (work, todo) = channel::<Work>();
        let big = big.clone();
        // With a single language, preload it immediately while the user talks. With multiple
        // languages, wait for `hear` to identify the spoken language (~1 s) so we never load
        // unused multi-gigabyte models into VRAM.
        let eager = (langs.len() == 1).then(|| langs[0].clone());
        let mut preloaded = vec![false; langs.len()];
        if eager.is_some() {
            preloaded[0] = true;
        }
        std::thread::Builder::new()
            .name("accurate model".into())
            .spawn(move || {
                if let Some(lang) = eager {
                    let _ = big.ask(&lang, &[]);
                }
                for item in todo {
                    match item {
                        Work::Preload(lang) => {
                            let _ = big.ask(&lang, &[]);
                        }
                        Work::Transcribe(lang, audio, done) => {
                            let text = big.write(&lang, &audio).ok();
                            let _ = done.send(text.map(|t| if crate::lang::base(&lang) == "fa" { crate::persian::written(&t) } else { t }));
                        }
                    }
                }
            })
            .ok()?;
        Some(Self { langs: langs.to_vec(), work, pieces: Vec::new(), preloaded })
    }

    fn preload(&mut self, lang: usize) {
        if let Some(done) = self.preloaded.get_mut(lang)
            && !*done
        {
            *done = true;
            let _ = self.work.send(Work::Preload(self.langs[lang].clone()));
        }
    }

    fn give(&mut self, audio: &[f32], range: std::ops::Range<usize>, lang: usize, speech: &Speech) {
        let (tx, text) = channel();
        let voices = || speech.iter().map(|(s, e)| (range.start.max(*s), range.end.min(*e))).filter(|(s, e)| s < e);
        if voices().map(|(s, e)| e - s).sum::<usize>() < RATE / 4 {
            let _ = tx.send(Some(String::new()));
        } else {
            if let Some(done) = self.preloaded.get_mut(lang) {
                *done = true;
            }
            let from = voices().next().map_or(range.start, |v| v.0);
            let to = voices().next_back().map_or(range.end, |v| v.1);
            let _ = self.work.send(Work::Transcribe(self.langs[lang].clone(), framed(&audio[from..to]), tx));
        }
        self.pieces.push(Piece { range, lang, text });
    }
    fn given(&self) -> usize {
        self.pieces.last().map_or(0, |p| p.range.end)
    }

    /// Gives the model what's certain by now. `runs`: the recording so far by language; the last
    /// one goes on.
    pub fn hear(&mut self, audio: &[f32], runs: &[super::local::Run], speech: &Speech) {
        let Some(((last, lang), before)) = runs.split_last() else { return };
        // Warm only the language actually being spoken, while the user is still talking.
        self.preload(*lang);
        for (r, l) in before {
            // Until a change of language is a second old it may turn out to be none.
            if last.len() >= RATE && r.end > self.given() + RATE / 2 {
                self.cut(audio, self.given().max(r.start)..r.end, *l, speech);
            }
        }
        let from = self.given().max(last.start);
        let most = most(&self.langs[*lang]);
        if audio.len() > from + most + RATE {
            let cut = pause(audio, speech, from, most);
            self.give(audio, from..cut, *lang, speech);
        }
    }

    /// Gives a stretch to the model, in pieces it can take.
    fn cut(&mut self, audio: &[f32], mut r: std::ops::Range<usize>, lang: usize, speech: &Speech) {
        let most = most(&self.langs[lang]);
        while r.len() > most {
            let cut = pause(audio, speech, r.start, most);
            self.give(audio, r.start..cut, lang, speech);
            r.start = cut;
        }
        if r.len() >= RATE / 5 {
            self.give(audio, r, lang, speech);
        }
    }

    /// The text of the whole recording, now that it's over and its languages are certain. None if
    /// the model couldn't.
    pub fn finish(mut self, audio: &[f32], runs: &[super::local::Run], speech: &Speech) -> Option<String> {
        // Pieces that turned out to be in another language are written again, with all after them.
        let fits = |p: &Piece| {
            let inside = |r: &std::ops::Range<usize>| p.range.end.min(r.end).saturating_sub(p.range.start.max(r.start));
            let wrong: usize = runs.iter().filter(|(_, l)| *l != p.lang).map(|(r, _)| inside(r)).sum();
            wrong <= RATE * 7 / 10
        };
        let keep = self.pieces.iter().take_while(|p| fits(p)).count();
        self.pieces.truncate(keep);
        for (r, lang) in runs {
            let from = self.given().max(r.start);
            // A cut that moved a little leaves a sliver, whose words are in the piece before.
            if r.end > from + if from == r.start { 0 } else { RATE / 2 } {
                self.cut(audio, from..r.end, *lang, speech);
            }
        }
        drop(self.work);
        let mut text = String::new();
        let mut prev_lang: Option<usize> = None;
        for p in self.pieces {
            let piece = p.text.recv().ok()??;
            text = join_piece(&text, &piece, prev_lang == Some(p.lang));
            if !piece.trim().is_empty() {
                prev_lang = Some(p.lang);
            }
        }
        Some(text)
    }
}

/// Joins two pieces of a dictation; when one language was cut in two, drops a single word repeated
/// right across the cut.
fn join_piece(before: &str, after: &str, same_lang: bool) -> String {
    let (a, b) = (before.trim(), after.trim());
    if same_lang
        && !a.is_empty()
        && !b.is_empty()
        && let (Some(last), Some(first)) = (a.split_whitespace().last(), b.split_whitespace().next())
    {
        let (lw, fw) = (last.trim_matches(|c: char| !c.is_alphanumeric()), first.trim_matches(|c: char| !c.is_alphanumeric()));
        if !lw.is_empty() && lw.eq_ignore_ascii_case(fw) {
            let rest = b[first.len()..].trim_start();
            return super::join(a, rest);
        }
    }
    super::join(a, b)
}

fn parse_samples(head: &Value) -> Option<usize> {
    head["samples"].as_u64().and_then(|n| usize::try_from(n).ok()).filter(|n| *n <= MAX_SAMPLES)
}

/// The process: answers each request on its standard input with a line on its standard output. It
/// ends when the one it works for does, and its input with it.
pub fn serve() {
    // Ignore SIGPIPE so a closed stdout pipe returns EPIPE cleanly instead of terminating abruptly.
    // Note: do NOT set PR_SET_PDEATHSIG here — Linux delivers it when the spawning worker thread
    // ("accurate model") exits, not when the parent process exits. Stdin EOF already ends `__ear`
    // immediately if the parent process dies.
    unsafe {
        libc::signal(libc::SIGPIPE, libc::SIG_IGN);
    }
    let mut from = BufReader::new(std::io::stdin().lock());
    let mut loaded: HashMap<String, transcribe_cpp::Session> = HashMap::new();
    let mut line = String::new();
    while from.read_line(&mut line).is_ok_and(|n| n > 0) {
        let Ok(head) = serde_json::from_str::<Value>(&line) else { return };
        line.clear();
        let Some(samples) = parse_samples(&head) else {
            let _ = writeln!(std::io::stdout(), "{}", json!({ "error": "audio too long" }));
            return;
        };
        let mut bytes = vec![0; samples * 4];
        if from.read_exact(&mut bytes).is_err() {
            return;
        }
        let audio: Vec<f32> = bytes.as_chunks::<4>().0.iter().map(|b| f32::from_le_bytes(*b)).collect();
        drop(bytes);
        let t = Instant::now();
        let answer = match transcribe(&mut loaded, &head, &audio) {
            Ok(text) => json!({ "text": text, "ms": t.elapsed().as_millis() as u64 }),
            Err(e) => json!({ "error": e.to_string() }),
        };
        drop(audio);
        crate::paths::reclaim_memory();
        if writeln!(std::io::stdout(), "{answer}").is_err() {
            return;
        }
    }
}

fn transcribe(loaded: &mut HashMap<String, transcribe_cpp::Session>, head: &Value, audio: &[f32]) -> Result<String, transcribe_cpp::Error> {
    use transcribe_cpp::{Backend, Model, ModelOptions, RunOptions, SessionOptions, TimestampKind};
    let file = head["model"].as_str().unwrap_or_default();
    let options = RunOptions { language: head["lang"].as_str().map(str::to_owned), timestamps: TimestampKind::None, ..Default::default() };
    if !loaded.contains_key(file) {
        let open = |backend| -> Result<transcribe_cpp::Session, transcribe_cpp::Error> {
            let model = Model::load_with(file, &ModelOptions { backend, ..Default::default() })?;
            let mut s = model.session_with(&SessionOptions {
                n_threads: std::thread::available_parallelism().map_or(4, |n| (n.get() / 2).clamp(1, 8)) as i32,
                ..Default::default()
            })?;
            // The first run is slow: the graphics card compiles its programs. Better now than later.
            s.run(&vec![0.0; RATE], &options)?;
            Ok(s)
        };
        // If another model is already occupying VRAM and loading a second one fails on GPU,
        // evict the other model and retry GPU before falling back to CPU.
        let s = open(Backend::Auto)
            .or_else(|e| {
                if loaded.is_empty() {
                    return Err(e);
                }
                loaded.clear();
                crate::paths::reclaim_memory();
                open(Backend::Auto)
            })
            .or_else(|_| open(Backend::Cpu))?;
        loaded.insert(file.to_owned(), s);
        crate::paths::reclaim_memory();
    }
    let Some(session) = loaded.get_mut(file).filter(|_| !audio.is_empty()) else { return Ok(String::new()) };
    Ok(session.run(audio, &options)?.text.trim().to_owned())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn knows_a_model_that_is_stuck() {
        assert!(stuck("به کاربر کاربر کاربر کاربر کاربر کاربر کاربر مشاوره داد"));
        assert!(stuck(&"and so on ".repeat(7)));
        assert!(!stuck("no no no no, not that one, not that one"));
        assert!(!stuck(""));
    }

    #[test]
    fn seam_drops_single_repeated_word() {
        assert_eq!(join_piece("این دم یک", "یک دایناسور جوان", true), "این دم یک دایناسور جوان");
        assert_eq!(join_piece("say hello", "hello world", false), "say hello hello world");
    }

    /// A writer whose model answers with where each piece is, in tenths of a second.
    fn writer() -> Writer {
        let (work, todo) = channel::<Work>();
        std::thread::spawn(move || {
            for item in todo {
                if let Work::Transcribe(lang, audio, done) = item {
                    let _ = done.send(Some(format!("{lang}{}", audio.len() / (RATE / 10))));
                }
            }
        });
        Writer { langs: vec!["fa".into(), "en".into()], work, pieces: Vec::new(), preloaded: vec![false, false] }
    }

    #[test]
    fn long_speech_goes_in_pieces_while_its_said() {
        let audio = vec![0.5; 60 * RATE];
        let speech = [(0, 6 * RATE), (8 * RATE, 14 * RATE), (15 * RATE, 41 * RATE), (42 * RATE, 60 * RATE)];
        let mut w = writer();
        for s in 1..=60 {
            let so_far: Vec<_> = speech.iter().filter(|r| r.0 < s * RATE).map(|r| (r.0, r.1.min(s * RATE))).collect();
            w.hear(&audio[..s * RATE], &[(0..s * RATE, 0)], &so_far);
        }
        let ends: Vec<usize> = w.pieces.iter().map(|p| p.range.end / RATE).collect();
        assert_eq!(ends[0], 14, "in the long pause that leaves it long enough");
        assert!(w.pieces.iter().all(|p| p.range.len() <= 24 * RATE));
        assert!(ends[1] >= 14 + 12);
        assert!(w.finish(&audio, &[(0..audio.len(), 0)], &speech).unwrap().starts_with("fa146 "), "14 s of speech, framed");
    }

    #[test]
    fn silence_is_not_for_the_model() {
        let audio = vec![0.0; 10 * RATE];
        assert_eq!(writer().finish(&audio, &[(0..audio.len(), 0)], &[(RATE, RATE + 1600)]).unwrap(), "");
        assert_eq!(writer().finish(&audio, &[(0..audio.len(), 0)], &[(2 * RATE, 3 * RATE), (4 * RATE, 6 * RATE)]).unwrap(), "fa46");
    }

    #[test]
    fn the_rooms_noise_is_not_for_the_model() {
        let heard = framed(&[0.5; RATE]);
        assert_eq!(heard.len(), RATE + 2 * FRAME);
        assert!(heard[..FRAME].iter().chain(&heard[FRAME + RATE..]).all(|s| *s == 0.0));
        assert!(heard[FRAME..FRAME + RATE].iter().all(|s| *s == 0.5));
    }

    #[test]
    fn a_piece_in_the_wrong_language_is_written_again() {
        let audio = vec![0.5; 10 * RATE];
        let mut w = writer();
        w.hear(&audio, &[(0..4 * RATE, 0), (4 * RATE..10 * RATE, 1)], &[(0, 10 * RATE)]);
        assert_eq!(w.pieces.len(), 1);
        assert_eq!(w.finish(&audio, &[(0..10 * RATE, 1)], &[(0, 10 * RATE)]).unwrap(), "en106");
        let mut w = writer();
        w.hear(&audio, &[(0..4 * RATE, 0), (4 * RATE..10 * RATE, 1)], &[(0, 10 * RATE)]);
        assert_eq!(
            w.finish(&audio, &[(0..4 * RATE + 1600, 0), (4 * RATE + 1600..10 * RATE, 1)], &[(0, 10 * RATE)]).unwrap(),
            "fa46 en65",
            "the cut moved a little"
        );
    }

    #[test]
    fn bilingual_writer_preloads_only_spoken_language() {
        let (work, todo) = channel::<Work>();
        let preloaded = Arc::new(Mutex::new(Vec::<String>::new()));
        let seen = preloaded.clone();
        std::thread::spawn(move || {
            for item in todo {
                match item {
                    Work::Preload(lang) => seen.lock().unwrap().push(lang),
                    Work::Transcribe(lang, audio, done) => {
                        let _ = done.send(Some(format!("{lang}{}", audio.len() / (RATE / 10))));
                    }
                }
            }
        });
        let mut w = Writer { langs: vec!["fa".into(), "en".into()], work, pieces: Vec::new(), preloaded: vec![false, false] };
        let audio = vec![0.5; 5 * RATE];
        w.hear(&audio, &[(0..5 * RATE, 0)], &[(0, 5 * RATE)]);
        w.hear(&audio, &[(0..5 * RATE, 0)], &[(0, 5 * RATE)]);
        assert_eq!(w.finish(&audio, &[(0..5 * RATE, 0)], &[(0, 5 * RATE)]).unwrap(), "fa56");
        assert_eq!(*preloaded.lock().unwrap(), vec!["fa"]);
    }

    #[test]
    fn parse_samples_rejects_oversized_or_missing_headers() {
        assert_eq!(parse_samples(&json!({ "samples": 0 })), Some(0));
        assert_eq!(parse_samples(&json!({ "samples": MAX_SAMPLES })), Some(MAX_SAMPLES));
        assert_eq!(parse_samples(&json!({ "samples": MAX_SAMPLES + 1 })), None);
        assert_eq!(parse_samples(&json!({ "samples": u64::MAX })), None);
        assert_eq!(parse_samples(&json!({})), None);
    }
}
