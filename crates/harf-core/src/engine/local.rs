//! The local engine: tinyasr, Telegram's on-device recognizer. Audio never leaves the computer.
//!
//! While you talk a streaming pass shows words at once and a full-context pass settles each
//! sentence. With several languages every sentence is decoded in each of them and the surest
//! wins, so switching language halfway works. Languages that live in different model files are
//! told apart by the language detector, stretch by stretch.

use std::path::Path;
use std::sync::mpsc::Receiver;
use std::sync::{Arc, Mutex};

use tinyasr::{Event, Models, Options, Session, Transcription, lid};

use super::{Cmd, Error, Heard, Job, Live, OnUpdate, Step, Update, join};
use crate::audio::{RATE, to_f32};
use crate::models::{self, Model};

/// The loaded speech models.
pub struct Runtime {
    /// Each with the languages it's used for.
    models: Vec<Loaded>,
    lid: Option<lid::Model>,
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
            let mut asr = Models::load(tinyasr::Files { asr: &bytes, vad: &vad }).map_err(|e| Error::Other(format!("{}: {e}", model.id)))?;
            asr.set_threads(threads());
            let own: Vec<String> = asr.langs().iter().map(|l| (*l).to_owned()).collect();
            // uz means uz_latin and uz_cyrillic too.
            let langs: Vec<String> = own.into_iter().filter(|l| langs.iter().any(|x| crate::lang::base(x) == crate::lang::base(l))).collect();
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
        Ok(Self { models: out, lid })
    }

    fn langs(&self) -> Vec<&str> {
        self.models.iter().flat_map(|m| m.langs.iter().map(String::as_str)).collect()
    }
    fn model_for(&self, lang: &str) -> Option<usize> {
        self.models.iter().position(|m| m.langs.iter().any(|l| crate::lang::base(l) == crate::lang::base(lang)))
    }

    /// The likeliest of our languages in this audio and how sure that is; None without speech.
    pub fn detect(&self, audio: &[f32]) -> Option<(String, f32)> {
        let lid = self.lid.as_ref()?;
        let speech = lid.speech(audio)?;
        if speech.len() < RATE / 2 {
            return None;
        }
        let probs = lid.predict_parallel(&speech[..speech.len().min(30 * RATE)], lid::Mode::Fast);
        let probs = lid.restrict(&probs, &self.langs());
        let (i, p) = probs.iter().copied().enumerate().max_by(|a, b| a.1.total_cmp(&b.1))?;
        let lang = lid.languages().get(i)?;
        self.model_for(lang).map(|_| (lang.clone(), p))
    }

    /// A finished recording: text and main language.
    pub fn transcribe(&self, audio: &[f32], job: &Job) -> (String, String, &'static str) {
        let mut text = String::new();
        let mut spoken: Vec<(String, usize)> = Vec::new();
        let mut model = self.models[0].id;
        for (range, m) in self.stretches(audio) {
            let loaded = &self.models[m];
            let langs: Vec<&str> = loaded.langs.iter().map(String::as_str).collect();
            let mut t = Transcription::new(&loaded.asr, &langs, tinyasr::DEFAULT_BEAM);
            let phrases = phrases(job);
            t.set_context_phrases(&phrases.iter().map(String::as_str).collect::<Vec<_>>(), 0.0);
            t.push(&audio[range.clone()]);
            t.finish();
            let mut piece = Written::default();
            while let Some(words) = t.next() {
                piece.commit(&words);
                let lang = t.lang().to_owned();
                match spoken.iter_mut().find(|(l, _)| *l == lang) {
                    Some((_, n)) => *n += words.len(),
                    None => spoken.push((lang, words.len())),
                }
            }
            text = join(&text, &piece.done);
            model = loaded.id;
        }
        let lang = spoken.into_iter().max_by_key(|(_, n)| *n).map(|(l, _)| l).unwrap_or_default();
        (text, lang, model)
    }

    /// The recording cut into runs that belong to one model each.
    fn stretches(&self, audio: &[f32]) -> Vec<(std::ops::Range<usize>, usize)> {
        let whole = vec![(0..audio.len(), 0)];
        let Some(lid) = self.lid.as_ref().filter(|_| self.models.len() > 1) else { return whole };
        let speech = lid.speech_ranges(audio).unwrap_or_default();
        let mut runs: Vec<(std::ops::Range<usize>, usize)> = Vec::new();
        let mut unsure: Option<usize> = None;
        for (s, e) in speech {
            let start = unsure.unwrap_or(s);
            let found = self.detect(&audio[start..e]).filter(|(_, p)| *p >= 0.6 || e - start > 5 * RATE).and_then(|(l, _)| self.model_for(&l));
            match (found, runs.last_mut()) {
                (Some(m), Some((r, last))) if *last == m => r.end = e,
                (Some(m), _) => runs.push((start..e, m)),
                // Too short to tell: it goes with what came before, or with what comes next.
                (None, Some((r, _))) => r.end = e,
                (None, None) => {
                    unsure = Some(start);
                    continue;
                }
            }
            unsure = None;
        }
        if runs.is_empty() {
            let m = self.detect(audio).and_then(|(l, _)| self.model_for(&l)).unwrap_or(0);
            return vec![(0..audio.len(), m)];
        }
        // Cut in the middle of the silence between two runs.
        for i in 1..runs.len() {
            let mid = usize::midpoint(runs[i - 1].0.end, runs[i].0.start);
            runs[i - 1].0.end = mid;
            runs[i].0.start = mid;
        }
        runs.first_mut().expect("not empty").0.start = 0;
        runs.last_mut().expect("not empty").0.end = audio.len();
        runs
    }
}

/// Names to listen for: how they're written and how they're heard.
fn phrases(job: &Job) -> Vec<String> {
    job.words.iter().flat_map(|w| std::iter::once(&w.written).chain(&w.heard)).cloned().collect()
}

/// The text of a session as it grows.
#[derive(Default)]
struct Written {
    done: String,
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
    fn update(&self) -> Update {
        Update::Text { text: join(&self.done, &self.open), tail: self.tail.clone() }
    }
}

/// Models stay loaded between dictations, so the next one starts at once.
#[derive(Clone, Default)]
pub struct Cache(Arc<Mutex<Option<(Vec<String>, Arc<Runtime>)>>>);

impl Cache {
    pub fn get(&self, languages: &[String]) -> Result<Arc<Runtime>, Error> {
        let mut slot = self.0.lock().unwrap_or_else(std::sync::PoisonError::into_inner);
        if let Some((langs, rt)) = slot.as_ref() && langs == languages {
            return Ok(rt.clone());
        }
        let t = std::time::Instant::now();
        let rt = Arc::new(Runtime::load(&models::dir(), languages)?);
        crate::log!("loaded {} in {} ms", rt.models.iter().map(|m| m.id).collect::<Vec<_>>().join(", "), t.elapsed().as_millis());
        *slot = Some((languages.to_vec(), rt.clone()));
        Ok(rt)
    }
    /// Forgets the models, to free their memory or after one was deleted.
    pub fn clear(&self) {
        *self.0.lock().unwrap_or_else(std::sync::PoisonError::into_inner) = None;
    }
}

/// How much audio the detector gets to hear before each look, in seconds.
const LOOKS: [f32; 4] = [1.0, 2.0, 4.0, 8.0];

pub fn start(cache: &Cache, job: Job, on: OnUpdate) -> Live {
    let cache = cache.clone();
    Live::spawn("local engine", move |rx| {
        let rt = cache.get(&job.settings.languages)?;
        run(&rt, &job, &rx, &on)
    })
}

fn run(rt: &Runtime, job: &Job, rx: &Receiver<Cmd>, on: &OnUpdate) -> Result<Heard, Error> {
    let several = rt.models.len() > 1;
    let phrases = phrases(job);
    let open = |m: usize| {
        let loaded = &rt.models[m];
        let langs: Vec<&str> = loaded.langs.iter().map(String::as_str).collect();
        let clock = std::time::Instant::now();
        let mut s = Session::new(&loaded.asr, &langs, Options { clock: Some(Box::new(move || clock.elapsed().as_secs_f64())), ..Default::default() });
        s.set_context_phrases(&phrases.iter().map(String::as_str).collect::<Vec<_>>(), 0.0);
        s
    };
    let mut current = 0;
    let mut session = open(current);
    let mut lang = session.lang().to_owned();
    let mut written = Written::default();
    let mut audio: Vec<f32> = Vec::new();
    let mut looks = LOOKS.iter().peekable();
    loop {
        // Whatever piled up while the last piece was decoded goes in together.
        let mut end = false;
        let from = audio.len();
        match rx.recv() {
            Ok(Cmd::Audio(pcm)) => audio.extend(to_f32(&pcm)),
            Ok(Cmd::End) => end = true,
            Err(_) => return Err(Error::Other("cancelled".into())),
        }
        while !end && audio.len() - from < RATE {
            match rx.try_recv() {
                Ok(Cmd::Audio(pcm)) => audio.extend(to_f32(&pcm)),
                Ok(Cmd::End) => end = true,
                Err(_) => break,
            }
        }
        if audio.len() > from {
            let before = lang.clone();
            if written.apply(session.push(&audio[from..]), &mut lang) {
                on(written.update());
            }
            if lang != before {
                on(Update::Lang(lang.clone()));
            }
        }
        // Another model may fit better: find out, and start over in it.
        if several && let Some(&&secs) = looks.peek() && audio.len() as f32 >= secs * RATE as f32 {
            looks.next();
            if let Some((found, p)) = rt.detect(&audio) && p >= 0.7 && let Some(m) = rt.model_for(&found) && m != current {
                current = m;
                session = open(m);
                written = Written::default();
                written.apply(session.push(&audio), &mut lang);
                on(Update::Lang(found));
                on(written.update());
            }
        }
        if end {
            break;
        }
    }
    on(Update::Step(Step::Transcribing));
    let (text, lang, model) = if several {
        rt.transcribe(&audio, job)
    } else {
        written.apply(session.finish(), &mut lang);
        (written.done.trim().to_owned(), session.lang().to_owned(), rt.models[current].id)
    };
    if text.trim().is_empty() {
        return Err(Error::Silence);
    }
    Ok(Heard { text, lang, model: model.into(), ..Default::default() })
}

/// Transcribes a recording in one go.
pub fn file(cache: &Cache, job: &Job, pcm: &[i16]) -> Result<Heard, Error> {
    let rt = cache.get(&job.settings.languages)?;
    let (text, lang, model) = rt.transcribe(&to_f32(pcm), job);
    if text.is_empty() {
        return Err(Error::Silence);
    }
    Ok(Heard { text, lang, model: model.into(), ..Default::default() })
}

/// The models `languages` need that aren't here yet.
pub fn missing(languages: &[String]) -> Vec<&'static Model> {
    let dir = models::dir();
    models::pick(languages).into_iter().map(|(m, _)| m).filter(|m| !models::installed(&dir, m)).collect()
}
