//! The local engine: tinyasr, Telegram's on-device recognizer. Audio never leaves the computer.
//!
//! While you talk a streaming pass shows words at once and a full-context pass settles each
//! sentence. With several languages every sentence is decoded in each of them and the surest
//! wins, so switching language halfway works. Languages that live in different model files are
//! told apart by the language detector, stretch by stretch.

use std::collections::HashMap;
use std::ops::Range;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::Receiver;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use tinyasr::{Event, Models, Options, Session, Transcription, lid};

use super::big::{Big, Writer};
use super::{Cmd, Error, Heard, Job, Live, OnUpdate, Step, Update, join};
use crate::audio::{RATE, to_f32};
use crate::models::{self, Model};

/// The loaded speech models.
pub struct Runtime {
    /// Each with the languages it's used for.
    models: Vec<Loaded>,
    lid: Option<lid::Model>,
    vad: tinyasr::Vad,
}
struct Loaded {
    id: &'static str,
    langs: Vec<String>,
    asr: Models,
}

/// Threads for one pass: more than four gain nothing on models this small.
pub fn threads() -> usize {
    std::thread::available_parallelism().map_or(2, |n| (n.get() / 2).clamp(1, 4))
}

impl Runtime {
    /// Loads what `languages` need from `dir`.
    pub fn load(dir: &Path, languages: &[String]) -> Result<Self, Error> {
        let picks = models::pick(languages);
        if picks.is_empty() || !picks.iter().all(|(m, _)| models::installed(dir, m)) {
            return Err(Error::NoModel);
        }
        let read = |name: &str| std::fs::read(dir.join(name)).map_err(|e| Error::Other(format!("{name}: {e}")));
        let vad = read(models::VAD.file)?;
        let mut out = Vec::new();
        for (model, langs) in &picks {
            let bytes = read(model.file)?;
            let mut asr =
                Models::load(tinyasr::Files { asr: &bytes, vad: &vad }).map_err(|e| Error::Other(format!("{}: {e}", model.id)))?;
            asr.set_threads(threads());
            let own: Vec<String> = asr.langs().iter().map(|l| (*l).to_owned()).collect();
            // uz means uz_latin and uz_cyrillic too.
            let langs: Vec<String> =
                own.into_iter().filter(|l| langs.iter().any(|x| crate::lang::base(x) == crate::lang::base(l))).collect();
            out.push(Loaded { id: model.id, langs, asr });
        }
        let lid = (out.iter().map(|m| m.langs.len()).sum::<usize>() > 1)
            .then(|| {
                let mut lid = lid::Model::from_bytes(&read(models::LID.file).ok()?).ok()?;
                lid.set_vad(&vad).ok()?;
                lid.set_threads(threads());
                Some(lid)
            })
            .flatten();
        let vad = tinyasr::Vad::from_onnx(&vad).map_err(|e| Error::Other(format!("{}: {e}", models::VAD.file)))?;
        Ok(Self { models: out, lid, vad })
    }

    fn langs(&self) -> Vec<&str> {
        self.models.iter().flat_map(|m| m.langs.iter().map(String::as_str)).collect()
    }
    fn model_for(&self, lang: &str) -> Option<usize> {
        self.models.iter().position(|m| m.langs.iter().any(|l| crate::lang::base(l) == crate::lang::base(lang)))
    }

    /// How likely each of our languages is in this stretch of speech.
    fn hear(&self, speech: &[f32]) -> Option<Vec<f32>> {
        let lid = self.lid.as_ref()?;
        let ours = self.langs();
        let probs = lid.restrict(&lid.predict_parallel(&speech[..speech.len().min(30 * RATE)], lid::Mode::Fast), &ours);
        let of = |code: &str| {
            lid.languages()
                .iter()
                .zip(&probs)
                .filter(|(l, _)| crate::lang::base(l) == crate::lang::base(code))
                .map(|(_, p)| *p)
                .sum::<f32>()
        };
        // What it gives to languages nobody here speaks says nothing about the choice between ours.
        let odds: Vec<f32> = ours.iter().map(|l| of(l) + 1e-4).collect();
        let all: f32 = odds.iter().sum();
        let odds: Vec<f32> = odds.into_iter().map(|o| o / all).collect();
        if odds.iter().any(|o| *o > CLEAR) {
            return Some(odds);
        }
        // The recognizer has a say too: in the wrong language it isn't sure of its words.
        let whole = &speech[..speech.len() / FRAME * FRAME];
        let sure = self.models.iter().flat_map(|m| m.asr.sureness(whole, &m.langs.iter().map(String::as_str).collect::<Vec<_>>()));
        let odds: Vec<f32> = odds.iter().zip(sure).map(|(o, s)| o * (SAY * s.unwrap_or(NO_WORDS)).exp()).collect();
        let all: f32 = odds.iter().sum();
        Some(odds.into_iter().map(|o| o / all).collect())
    }

    /// Where someone talks in `audio`.
    fn find_speech(&self, audio: &[f32], ear: &mut Ear) {
        ear.ranges = lid::more_speech(&self.vad, &mut ear.speech, audio);
    }

    /// The speech in short, overlapping pieces, each with how likely the languages are.
    fn windows(&self, audio: &[f32], ear: &mut Ear) -> Option<Vec<Window>> {
        self.lid.as_ref()?;
        self.find_speech(audio, ear);
        let mut windows: Vec<Window> = Vec::new();
        for (stretch, (start, end)) in ear.ranges.iter().copied().enumerate() {
            let mut at = start;
            loop {
                // The last one ends where the speech does; the others keep their places while it grows.
                let last = at + WINDOW + RATE / 5 >= end;
                let range = if last { end.saturating_sub(WINDOW).max(start)..end } else { at..at + WINDOW };
                let odds = match ear.odds.get(&range) {
                    Some(o) => o.clone(),
                    None => {
                        let o = self.hear(&audio[range.clone()])?;
                        ear.odds.insert(range.clone(), o.clone());
                        o
                    }
                };
                windows.push(Window { range, stretch, odds });
                if last {
                    break;
                }
                at += WINDOW / 2;
            }
        }
        Some(windows)
    }

    /// The recording cut into runs of one language each. None: there's only one language, no speech,
    /// or no way to tell.
    fn runs(&self, audio: &[f32], ear: &mut Ear) -> Option<Vec<Run>> {
        let windows = self.windows(audio, ear)?;
        if windows.is_empty() {
            return None;
        }
        let picked = settle(&windows);
        let mut runs: Vec<Run> = Vec::new();
        for (w, lang) in windows.iter().zip(&picked) {
            match runs.last_mut() {
                Some((r, last)) if last == lang => r.end = w.range.end,
                Some((r, _)) => {
                    // In the pause between the two, or else at the quietest moment around the change.
                    let near = if w.range.start > r.end {
                        r.end..w.range.start
                    } else {
                        let mid = usize::midpoint(w.range.start, r.end);
                        mid.saturating_sub(RATE * 7 / 10).max(r.start)..(mid + RATE * 7 / 10).min(w.range.end)
                    };
                    let cut = quietest(audio, near);
                    r.end = cut;
                    runs.push((cut..w.range.end, *lang));
                }
                None => runs.push((0..w.range.end, *lang)),
            }
        }
        if let Some((r, _)) = runs.last_mut() {
            r.end = audio.len();
        }
        Some(runs)
    }

    /// A finished recording: text and main language.
    pub fn transcribe(&self, audio: &[f32], job: &Job) -> (String, String, &'static str) {
        let mut ear = Ear::default();
        let runs = self.runs(audio, &mut ear).unwrap_or_else(|| vec![(0..audio.len(), 0)]);
        let (lang, model) = self.main(&runs);
        (self.write(audio, &runs, &ear.ranges, job), lang, model)
    }

    /// The language most was said in, and its model.
    fn main(&self, runs: &[Run]) -> (String, &'static str) {
        let ours = self.langs();
        let said = |l: usize| runs.iter().filter(|(_, x)| *x == l).map(|(r, _)| r.len()).sum::<usize>();
        let lang = ours[(0..ours.len()).rev().max_by_key(|l| said(*l)).unwrap_or(0)];
        (lang.to_owned(), self.models[self.model_for(lang).unwrap_or(0)].id)
    }

    /// Writes each run in its language.
    fn write(&self, audio: &[f32], runs: &[Run], speech: &[(usize, usize)], job: &Job) -> String {
        let ours: Vec<String> = self.langs().into_iter().map(str::to_owned).collect();
        let phrases = phrases(job);
        let mut text = String::new();
        for (range, lang) in runs {
            let mut words = self.words(audio, range.clone(), *lang, &ours, &phrases);
            self.fill(audio, &mut words, range, *lang, speech, &ours, &phrases);
            let mut piece = String::new();
            Written::append(&mut piece, &words);
            text = join(&text, &piece);
        }
        text
    }

    /// Writes `runs`, going on from the text of the `settled` ones if they're still the same.
    fn write_on(&self, audio: &[f32], before: &str, settled: &[Run], runs: &[Run], speech: &[(usize, usize)], job: &Job) -> String {
        if settled.is_empty() || !same(settled, runs) {
            return self.write(audio, runs, speech, job);
        }
        let mut rest = runs[settled.len()..].to_vec();
        if let (Some((r, _)), Some((last, _))) = (rest.first_mut(), settled.last()) {
            r.start = last.end;
        }
        join(before, &self.write(audio, &rest, speech, job))
    }

    /// Speech that gave no words was in another language, or it's lost: looks again. True if that
    /// found something.
    #[allow(clippy::too_many_arguments)]
    fn fill(
        &self,
        audio: &[f32],
        words: &mut Vec<tinyasr::Word>,
        range: &Range<usize>,
        lang: usize,
        speech: &[(usize, usize)],
        ours: &[String],
        phrases: &[String],
    ) -> bool {
        let mut any = false;
        for hole in holes(words, range, speech).into_iter().rev() {
            if let Some(w) = (0..ours.len())
                .filter(|l| *l != lang)
                .map(|l| self.words(audio, hole.range.clone(), l, ours, phrases))
                .find(|w| !w.is_empty())
            {
                words.splice(hole.at..hole.at, w);
                any = true;
            }
        }
        any
    }

    /// The words of one stretch, with their times in the whole recording.
    fn words(&self, audio: &[f32], range: Range<usize>, lang: usize, ours: &[String], phrases: &[String]) -> Vec<tinyasr::Word> {
        let code = &ours[lang];
        let Some(loaded) = self.model_for(code).map(|m| &self.models[m]) else { return Vec::new() };
        let mut t = Transcription::new(&loaded.asr, &[code], tinyasr::DEFAULT_BEAM);
        t.set_context_phrases(&phrases.iter().map(String::as_str).collect::<Vec<_>>(), 0.0);
        t.push(&audio[range.clone()]);
        t.finish();
        let from = range.start as f32 / RATE as f32;
        t.flatten().map(|w| tinyasr::Word { start: w.start + from, end: w.end + from, ..w }).collect()
    }
}

/// A stretch in one language, with the language's place in `langs`.
pub(super) type Run = (Range<usize>, usize);

/// What was found out about a recording so far, so that a look at more of it only hears what's new.
#[derive(Default)]
struct Ear {
    speech: lid::Speech,
    ranges: Vec<(usize, usize)>,
    odds: HashMap<Range<usize>, Vec<f32>>,
}

/// Whether `new` starts with the runs already written. A cut may have moved a little since: what's
/// written on both of its sides fits the old one.
fn same(written: &[Run], new: &[Run]) -> bool {
    written.len() <= new.len() && written.iter().zip(new).all(|((a, k), (b, l))| k == l && a.end.abs_diff(b.end) <= RATE * 7 / 10)
}

/// A stretch of speech without words, and the place in the text where they're missing.
struct Hole {
    range: Range<usize>,
    at: usize,
}

/// Where someone talked for a while and nothing was written.
fn holes(words: &[tinyasr::Word], run: &Range<usize>, speech: &[(usize, usize)]) -> Vec<Hole> {
    /// Shorter gaps are breaths and long syllables.
    const LEAST: usize = RATE * 7 / 10;
    let sample = |s: f32| (s * RATE as f32) as usize;
    let mut out = Vec::new();
    let mut from = run.start;
    for at in 0..=words.len() {
        let to = words.get(at).map_or(run.end, |w| sample(w.start)).min(run.end);
        let heard: usize = speech.iter().map(|(s, e)| to.min(*e).saturating_sub(from.max(*s))).sum();
        if to > from && heard >= LEAST {
            // Only the part with a voice in it.
            let start = speech.iter().filter(|(_, e)| *e > from).map(|(s, _)| from.max(*s)).min().unwrap_or(from);
            let end = speech.iter().filter(|(s, _)| *s < to).map(|(_, e)| to.min(*e)).max().unwrap_or(to);
            out.push(Hole { range: start..end, at });
        }
        from = words.get(at).map_or(run.end, |w| sample(w.end)).max(from);
    }
    out
}

/// How much speech the language detector hears at once. Shorter is less sure, longer blurs a
/// change of language.
const WINDOW: usize = RATE * 5 / 2;

/// The recognizer's own frame: 40 ms.
const FRAME: usize = RATE / 25;
/// The language detector is this sure: no need to ask the recognizer.
const CLEAR: f32 = 0.97;
/// How much the recognizer's say counts, and what hearing no words at all counts as. Measured with
/// `harf-bench` on recordings that change language.
const SAY: f32 = 2.0;
const NO_WORDS: f32 = -3.0;

/// A piece of speech with how likely each language is.
struct Window {
    range: Range<usize>,
    /// Which stretch between two pauses it's from.
    stretch: usize,
    odds: Vec<f32>,
}

/// The likeliest sequence of languages, when changing takes a reason: people change language at a
/// pause more readily than in the middle of a phrase.
fn settle(windows: &[Window]) -> Vec<usize> {
    let n = windows[0].odds.len();
    let ln = |w: &Window, l: usize| w.odds[l].max(1e-4).ln() * (w.range.len() as f32 / WINDOW as f32).clamp(0.3, 1.5);
    let mut score: Vec<f32> = (0..n).map(|l| ln(&windows[0], l)).collect();
    let mut from: Vec<Vec<usize>> = Vec::new();
    for pair in windows.windows(2) {
        let cost = if pair[0].stretch == pair[1].stretch { 3.0 } else { 0.6 };
        let best = |l: usize| {
            (0..n).map(|k| (score[k] - if k == l { 0.0 } else { cost }, k)).max_by(|a, b| a.0.total_cmp(&b.0)).unwrap_or((0.0, l))
        };
        let step: Vec<(f32, usize)> = (0..n).map(best).collect();
        score = step.iter().enumerate().map(|(l, (s, _))| s + ln(&pair[1], l)).collect();
        from.push(step.into_iter().map(|(_, k)| k).collect());
    }
    let mut l = (0..n).max_by(|a, b| score[*a].total_cmp(&score[*b])).unwrap_or(0);
    let mut out = vec![l];
    for f in from.iter().rev() {
        l = f[l];
        out.push(l);
    }
    out.reverse();
    out
}

/// The middle of the quietest tenth of a second in `r`.
pub(super) fn quietest(audio: &[f32], r: Range<usize>) -> usize {
    let hop = RATE / 50;
    let frames = r.len() / hop;
    if frames < 6 {
        return usize::midpoint(r.start, r.end);
    }
    let power: Vec<f32> = (0..frames).map(|f| audio[r.start + f * hop..][..hop].iter().map(|v| v * v).sum()).collect();
    let at = (0..=frames - 5).min_by(|a, b| power[*a..a + 5].iter().sum::<f32>().total_cmp(&power[*b..b + 5].iter().sum())).unwrap_or(0);
    r.start + at * hop + hop * 5 / 2
}

/// Names to listen for: how they're written and how they're heard.
fn phrases(job: &Job) -> Vec<String> {
    job.words.iter().flat_map(|w| std::iter::once(&w.written).chain(&w.heard)).cloned().collect()
}

/// The text of a session as it grows.
#[derive(Default)]
struct Written {
    done: String,
    words: Vec<tinyasr::Word>,
    open: String,
    tail: String,
}
impl Written {
    fn append(to: &mut String, words: &[tinyasr::Word]) {
        for w in words.iter().filter(|w| !w.text.is_empty()) {
            if !to.is_empty() && !w.join && !w.text.starts_with('\n') && !to.ends_with('\n') {
                to.push(' ');
            }
            to.push_str(&w.text);
        }
    }
    fn commit(&mut self, words: &[tinyasr::Word]) {
        Self::append(&mut self.done, words);
        self.words.extend_from_slice(words);
        self.open.clear();
        self.tail.clear();
    }
    /// True if there's something new to show.
    fn apply(&mut self, events: Vec<Event>, lang: &mut String) -> bool {
        let mut changed = false;
        for e in events {
            match e {
                Event::Commit(words) => self.commit(&words),
                Event::Replace(words) => {
                    self.done.clear();
                    self.words.clear();
                    self.commit(&words);
                }
                Event::Partial { open, tail } => {
                    self.open.clear();
                    self.tail.clear();
                    Self::append(&mut self.open, &open);
                    Self::append(&mut self.tail, &tail);
                }
                Event::Language(l) => *lang = l,
                Event::Eou { .. } => continue,
            }
            changed = true;
        }
        changed
    }
    fn update(&self, before: &str) -> Update {
        Update::Text { text: join(before, &join(&self.done, &self.open)), tail: self.tail.clone() }
    }
}

/// How long the small local models stay in memory after the last dictation.
const CACHE_IDLE: Duration = Duration::from_secs(3 * 60);

struct Cached {
    langs: Vec<String>,
    rt: Arc<Runtime>,
    used: Instant,
}

/// Models stay loaded between dictations, so the next one starts at once, and unload when idle.
#[derive(Clone, Default)]
pub struct Cache {
    slot: Arc<Mutex<Option<Cached>>>,
    watching: Arc<AtomicBool>,
    big: Big,
}

impl Cache {
    pub fn get(&self, languages: &[String]) -> Result<Arc<Runtime>, Error> {
        let mut slot = self.slot.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        if let Some(c) = slot.as_mut()
            && c.langs == languages
        {
            c.used = Instant::now();
            return Ok(c.rt.clone());
        }
        let t = Instant::now();
        let rt = Arc::new(Runtime::load(&models::dir(), languages)?);
        crate::log!("loaded {} in {} ms", rt.models.iter().map(|m| m.id).collect::<Vec<_>>().join(", "), t.elapsed().as_millis());
        *slot = Some(Cached { langs: languages.to_vec(), rt: rt.clone(), used: Instant::now() });
        drop(slot);
        crate::paths::reclaim_memory();
        self.look_after();
        Ok(rt)
    }

    fn look_after(&self) {
        if self.watching.swap(true, Ordering::AcqRel) {
            return;
        }
        let slot = Arc::downgrade(&self.slot);
        let watching = self.watching.clone();
        let spawned = std::thread::Builder::new().name("model watchdog".into()).spawn(move || {
            loop {
                std::thread::sleep(Duration::from_secs(30));
                let Some(slot) = slot.upgrade() else {
                    watching.store(false, Ordering::Release);
                    return;
                };
                let dropped = {
                    let mut guard = slot.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
                    match guard.as_ref() {
                        Some(c) if c.used.elapsed() < CACHE_IDLE || Arc::strong_count(&c.rt) > 1 => None,
                        Some(_) => guard.take(),
                        None => {
                            watching.store(false, Ordering::Release);
                            return;
                        }
                    }
                };
                if dropped.is_some() {
                    drop(dropped);
                    crate::paths::reclaim_memory();
                    watching.store(false, Ordering::Release);
                    return;
                }
            }
        });
        if spawned.is_err() {
            self.watching.store(false, Ordering::Release);
        }
    }

    /// Forgets the models, to free their memory or after one was deleted.
    pub fn clear(&self) {
        let dropped = self.slot.lock().unwrap_or_else(std::sync::PoisonError::into_inner).take();
        drop(dropped);
        self.big.clear();
        crate::paths::reclaim_memory();
    }
    /// What writes this dictation with the accurate models. None: they aren't wanted or aren't here.
    fn writer(&self, rt: &Runtime, job: &Job) -> Option<Writer> {
        let langs: Vec<String> = rt.langs().into_iter().map(str::to_owned).collect();
        job.settings.accurate.then(|| Writer::new(&self.big, &langs)).flatten()
    }
}

pub fn start(cache: &Cache, job: Job, on: OnUpdate) -> Live {
    begin(cache, job, on, false)
}

/// Listens along with the online engine: `text` is what the accurate models heard, `raw` what the
/// small one did. None if they aren't wanted or aren't here.
pub(super) fn witnesses(cache: &Cache, job: &Job) -> Option<Live> {
    let langs = &job.settings.languages;
    let useful = job.settings.accurate && langs.iter().any(|l| crate::lang::base(l) == "fa") && super::big::ready(langs);
    (useful && missing(langs).is_empty()).then(|| begin(cache, job.clone(), Arc::new(|_| {}), true))
}

fn begin(cache: &Cache, job: Job, on: OnUpdate, both: bool) -> Live {
    let cache = cache.clone();
    Live::spawn("local engine", move |rx| {
        let rt = cache.get(&job.settings.languages)?;
        let res = run(&rt, cache.writer(&rt, &job), &job, &rx, &on, both);
        crate::paths::reclaim_memory();
        res
    })
}

fn run(rt: &Runtime, mut writer: Option<Writer>, job: &Job, rx: &Receiver<Cmd>, on: &OnUpdate, both: bool) -> Result<Heard, Error> {
    let ours: Vec<String> = rt.langs().into_iter().map(str::to_owned).collect();
    if ours.is_empty() {
        return Err(Error::NoModel);
    }
    let phrases = phrases(job);
    // `lang`: None while it isn't clear yet; the first model then tries all of its languages.
    let open = |lang: Option<usize>| {
        let loaded = &rt.models[lang.and_then(|l| rt.model_for(&ours[l])).unwrap_or(0)];
        let langs: Vec<&str> = match lang {
            Some(l) => vec![&ours[l]],
            None => loaded.langs.iter().map(String::as_str).collect(),
        };
        let clock = Instant::now();
        let mut s = Session::new(
            &loaded.asr,
            &langs,
            Options { clock: Some(Box::new(move || clock.elapsed().as_secs_f64())), low_cpu: true, ..Default::default() },
        );
        s.set_context_phrases(&phrases.iter().map(String::as_str).collect::<Vec<_>>(), 0.0);
        s
    };
    let several = ours.len() > 1 && rt.lid.is_some();
    let mut current = if ours.len() == 1 { Some(0) } else { None };
    // In `both` mode (`witnesses` alongside online Gemini), live preview text is unused and `small`
    // is decoded via `rt.write_on` at the end. Skipping the live streaming `Session` saves ~80% of
    // CPU during online dictations with bit-for-bit identical transcription results.
    let mut session = (!(both && writer.is_some())).then(|| open(current));
    let mut written = Written::default();
    // What was said in the languages before this one, and where this one starts.
    let (mut before, mut settled, mut from) = (String::new(), Vec::<Run>::new(), 0);
    let mut ear = Ear::default();
    let mut audio: Vec<f32> = Vec::new();
    let mut look_at = RATE;
    // The session hears the wrong language, and it's too late for another one.
    let mut wrong = false;
    let mut ignored = String::new();
    loop {
        // Whatever piled up while the last piece was decoded goes in together.
        let mut end = false;
        let had = audio.len();
        match rx.recv() {
            Ok(Cmd::Audio(pcm)) => audio.extend(to_f32(&pcm)),
            Ok(Cmd::End) => end = true,
            Err(_) => return Err(Error::Other("cancelled".into())),
        }
        while !end && audio.len() - had < RATE {
            match rx.try_recv() {
                Ok(Cmd::Audio(pcm)) => audio.extend(to_f32(&pcm)),
                Ok(Cmd::End) => end = true,
                Err(_) => break,
            }
        }
        if end && let Some(s) = &mut session {
            s.ending();
        }
        let mut changed = audio.len() > had && session.as_mut().is_some_and(|s| written.apply(s.push(&audio[had..]), &mut ignored));
        // Which language is it by now?
        if several && !end && audio.len() >= look_at {
            look_at = audio.len() + RATE;
            let runs = rt.runs(&audio, &mut ear);
            if let (Some(w), Some(runs)) = (&mut writer, &runs) {
                w.hear(&audio, runs, &ear.ranges);
            }
            if let Some(mut runs) = runs
                && let Some((last, lang)) = runs.pop()
                && Some(lang) != current
                && (last.len() >= RATE || runs.is_empty())
            {
                // If the key was let go meanwhile, there's no need to start over just for the preview.
                while let Ok(c) = rx.try_recv() {
                    match c {
                        Cmd::Audio(pcm) => audio.extend(to_f32(&pcm)),
                        Cmd::End => end = true,
                    }
                }
                if end {
                    wrong = true;
                    break;
                }
                // What came before the change is settled now.
                before = rt.write_on(&audio, &before, &settled, &runs, &ear.ranges, job);
                (from, settled, current) = (last.start, runs, Some(lang));
                if let Some(s) = &mut session {
                    *s = open(current);
                    written = Written::default();
                    written.apply(s.push(&audio[from..]), &mut ignored);
                    on(Update::Lang(ours[lang].clone()));
                    changed = true;
                }
            }
        }
        if !several
            && !end
            && audio.len() >= look_at
            && let Some(w) = &mut writer
        {
            look_at = audio.len() + RATE;
            rt.find_speech(&audio, &mut ear);
            w.hear(&audio, &[(0..audio.len(), 0)], &ear.ranges);
        }
        if changed && !end {
            on(written.update(&before));
        }
        if end {
            break;
        }
    }
    on(Update::Step(Step::Transcribing));
    // The session's last pass, and next to it one more look at the languages of the whole. Most of the
    // work is done already if the language was right.
    let runs = std::thread::scope(|s| {
        if wrong || writer.is_some() {
            return rt.runs(&audio, &mut ear);
        }
        let runs = several.then(|| s.spawn(|| rt.runs(&audio, &mut ear)));
        if let Some(sess) = &mut session {
            written.apply(sess.finish(), &mut ignored);
        }
        runs.and_then(|r| r.join().ok().flatten())
    });
    let (lang, model) = runs.as_ref().map_or_else(|| rt.main(&[(0..audio.len(), current.unwrap_or(0))]), |r| rt.main(r));
    if let Some(w) = writer {
        // The accurate models invent words for silence.
        rt.find_speech(&audio, &mut ear);
        let nothing = ear.ranges.is_empty();
        let whole = [(0..audio.len(), current.unwrap_or(0))];
        let all = runs.as_deref().unwrap_or(&whole);
        let (text, small) = std::thread::scope(|s| {
            let small = (both && !nothing).then(|| s.spawn(|| rt.write_on(&audio, &before, &settled, all, &ear.ranges, job)));
            let text = (!nothing).then(|| w.finish(&audio, all, &ear.ranges)).flatten().filter(|t| !t.is_empty());
            (text, small.and_then(|s| s.join().ok()).unwrap_or_default())
        });
        if let Some(text) = text {
            return Ok(Heard { text, raw: small, lang, model: "accurate".into(), ..Default::default() });
        }
        if both {
            if small.trim().is_empty() {
                return Err(Error::Silence);
            }
            return Ok(Heard { text: small, lang, model: model.into(), ..Default::default() });
        }
        // What the small model has heard so far, to its end.
        if let Some(sess) = &mut session {
            written.apply(sess.finish(), &mut ignored);
        }
    }
    let text = match runs {
        Some(runs) if wrong || runs.len() != settled.len() + 1 || !same(&settled, &runs) || runs.last().map(|r| r.1) != current => {
            rt.write_on(&audio, &before, &settled, &runs, &ear.ranges, job)
        }
        _ => {
            if let (true, Some(now)) = (several, current) {
                // The session's times start where it did.
                let offset = from as f32 / RATE as f32;
                let mut words: Vec<tinyasr::Word> =
                    written.words.iter().map(|w| tinyasr::Word { start: w.start + offset, end: w.end + offset, ..w.clone() }).collect();
                if rt.fill(&audio, &mut words, &(from..audio.len()), now, &ear.ranges, &ours, &phrases) {
                    written.done.clear();
                    Written::append(&mut written.done, &words);
                }
            }
            join(&before, written.done.trim())
        }
    };
    if text.trim().is_empty() {
        return Err(Error::Silence);
    }
    Ok(Heard { text, lang, model: model.into(), ..Default::default() })
}

/// Transcribes a recording in one go.
pub fn file(cache: &Cache, job: &Job, pcm: &[i16]) -> Result<Heard, Error> {
    let rt = cache.get(&job.settings.languages)?;
    let audio = to_f32(pcm);
    let result = (|| {
        if job.settings.accurate {
            let mut ear = Ear::default();
            let runs = rt.runs(&audio, &mut ear);
            rt.find_speech(&audio, &mut ear);
            if ear.ranges.is_empty() {
                return Err(Error::Silence);
            }
            let runs = runs.unwrap_or_else(|| vec![(0..audio.len(), 0)]);
            let lang = rt.main(&runs).0;
            // Create the writer after runs are known, so `Writer::finish` loads only the
            // language model(s) actually spoken in this recording.
            if let Some(w) = cache.writer(&rt, job)
                && let Some(text) = w.finish(&audio, &runs, &ear.ranges).filter(|t| !t.is_empty())
            {
                return Ok(Heard { text, lang, model: "accurate".into(), ..Default::default() });
            }
        }
        let (text, lang, model) = rt.transcribe(&audio, job);
        if text.is_empty() {
            return Err(Error::Silence);
        }
        Ok(Heard { text, lang, model: model.into(), ..Default::default() })
    })();
    crate::paths::reclaim_memory();
    result
}

/// The models `languages` need that aren't here yet.
pub fn missing(languages: &[String]) -> Vec<&'static Model> {
    let dir = models::dir();
    models::pick(languages).into_iter().map(|(m, _)| m).filter(|m| !models::installed(&dir, m)).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    fn windows(odds: &[(usize, [f32; 2])]) -> Vec<Window> {
        odds.iter()
            .enumerate()
            .map(|(i, (stretch, o))| Window { range: i * WINDOW / 2..i * WINDOW / 2 + WINDOW, stretch: *stretch, odds: o.to_vec() })
            .collect()
    }

    #[test]
    fn one_unsure_window_doesnt_change_the_language() {
        assert_eq!(settle(&windows(&[(0, [0.95, 0.05]), (0, [0.35, 0.65]), (0, [0.9, 0.1])])), [0, 0, 0]);
    }
    #[test]
    fn a_real_change_does() {
        assert_eq!(settle(&windows(&[(0, [0.98, 0.02]), (0, [0.97, 0.03]), (1, [0.02, 0.98]), (1, [0.05, 0.95])])), [0, 0, 1, 1]);
        assert_eq!(
            settle(&windows(&[(0, [0.99, 0.01]), (0, [0.6, 0.4]), (0, [0.01, 0.99]), (0, [0.01, 0.99])])),
            [0, 0, 1, 1],
            "also without a pause"
        );
    }
    #[test]
    fn finds_speech_that_gave_no_words() {
        let w = |start: f32, end: f32| tinyasr::Word { text: "x".into(), start, end, join: false };
        let speech = [(0, RATE * 5)];
        let found = |words: &[tinyasr::Word]| {
            holes(words, &(0..RATE * 5), &speech).into_iter().map(|h| (h.range.start / 1600, h.range.end / 1600, h.at)).collect::<Vec<_>>()
        };
        assert_eq!(found(&[w(0.1, 1.0), w(1.2, 2.0), w(3.5, 4.8)]), [(20, 35, 2)]);
        assert_eq!(found(&[]), [(0, 50, 0)]);
        assert_eq!(found(&[w(0.2, 4.9)]), []);
        // A pause is no hole.
        assert!(holes(&[w(0.0, 1.0), w(4.0, 5.0)], &(0..RATE * 5), &[(0, RATE), (RATE * 4, RATE * 5)]).is_empty());
    }
    #[test]
    fn what_is_written_stays_unless_the_languages_changed() {
        let s = RATE;
        let written: [Run; 1] = [(0..3 * s, 0)];
        assert!(same(&written, &[(0..3 * s + s / 2, 0), (3 * s + s / 2..9 * s, 1)]), "the cut moved a little");
        assert!(!same(&written, &[(0..5 * s, 0), (5 * s..9 * s, 1)]));
        assert!(!same(&written, &[(0..3 * s, 1), (3 * s..9 * s, 0)]));
        assert!(!same(&written, &[]));
    }
    #[test]
    fn cuts_where_its_quiet() {
        let mut a = vec![0.5f32; RATE];
        a[8000..9600].fill(0.001);
        assert!((8000..9600).contains(&quietest(&a, 0..RATE)));
    }
}
