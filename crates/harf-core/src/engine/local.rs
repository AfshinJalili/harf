//! The local engine: tinyasr, Telegram's on-device recognizer. Audio never leaves the computer.
//!
//! While you talk a streaming pass shows words at once and a full-context pass settles each
//! sentence. With several languages every sentence is decoded in each of them and the surest
//! wins, so switching language halfway works. Languages that live in different model files are
//! told apart by the language detector, stretch by stretch.

use std::ops::Range;
use std::path::Path;
use std::sync::mpsc::Receiver;
use std::sync::{Arc, Mutex};
use std::time::Instant;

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

    /// How likely each of our languages is in this stretch of speech.
    fn hear(&self, speech: &[f32]) -> Option<Vec<f32>> {
        let lid = self.lid.as_ref()?;
        let ours = self.langs();
        let probs = lid.restrict(&lid.predict_parallel(&speech[..speech.len().min(30 * RATE)], lid::Mode::Fast), &ours);
        let of = |code: &str| lid.languages().iter().zip(&probs).filter(|(l, _)| crate::lang::base(l) == crate::lang::base(code)).map(|(_, p)| *p).sum::<f32>();
        // What it gives to languages nobody here speaks says nothing about the choice between ours.
        let odds: Vec<f32> = ours.iter().map(|l| of(l) + 1e-4).collect();
        let all: f32 = odds.iter().sum();
        Some(odds.into_iter().map(|o| o / all).collect())
    }

    /// The speech in short, overlapping pieces, each with how likely the languages are.
    fn windows(&self, audio: &[f32]) -> Option<Vec<Window>> {
        let ranges = self.lid.as_ref()?.speech_ranges(audio)?;
        let mut windows: Vec<Window> = Vec::new();
        for (n, r) in ranges.iter().enumerate() {
            let (start, end) = *r;
            let mut at = start;
            loop {
                let to = if end - at < WINDOW + WINDOW / 2 { end } else { at + WINDOW };
                windows.push(Window { range: at..to, stretch: n, odds: self.hear(&audio[at..to])? });
                if to == end {
                    break;
                }
                at += WINDOW / 2;
            }
        }
        Some(windows)
    }

    /// The recording cut into runs of one language each, with the language's place in `langs`.
    /// None: there's only one language, or no way to tell.
    pub fn runs(&self, audio: &[f32]) -> Option<Vec<(Range<usize>, usize)>> {
        let windows = self.windows(audio)?;
        if windows.is_empty() {
            return None;
        }
        let picked = settle(&windows);
        let mut runs: Vec<(Range<usize>, usize)> = Vec::new();
        for (w, lang) in windows.iter().zip(&picked) {
            match runs.last_mut() {
                Some((r, last)) if last == lang => r.end = w.range.end,
                Some((r, _)) => {
                    // In the pause between the two, or else at the quietest moment around the change.
                    let near = if w.range.start > r.end { r.end..w.range.start } else { let mid = w.range.start + WINDOW / 4; mid.saturating_sub(RATE * 7 / 10).max(r.start)..(mid + RATE * 7 / 10).min(w.range.end) };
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
        match self.runs(audio) {
            Some(runs) => self.write(audio, &runs, job),
            None => self.write(audio, &[(0..audio.len(), 0)], job),
        }
    }

    /// Writes each run in its language.
    fn write(&self, audio: &[f32], runs: &[(Range<usize>, usize)], job: &Job) -> (String, String, &'static str) {
        let ours: Vec<String> = self.langs().into_iter().map(str::to_owned).collect();
        let phrases = phrases(job);
        let mut text = String::new();
        let mut spoken = vec![0usize; ours.len()];
        for (range, lang) in runs {
            // Speech that gives no words was heard in the wrong language: never drop it silently.
            let others = (0..ours.len()).filter(|l| l != lang && range.len() > RATE * 4 / 5);
            for lang in std::iter::once(*lang).chain(others) {
                let code = &ours[lang];
                let Some(loaded) = self.model_for(code).map(|m| &self.models[m]) else { continue };
                // A short run may be a misheard moment: let the recognizer have the last word.
                let all: Vec<&str> = loaded.langs.iter().map(String::as_str).collect();
                let langs = if range.len() < SHORT { all.as_slice() } else { &[code.as_str()] };
                let mut t = Transcription::new(&loaded.asr, langs, tinyasr::DEFAULT_BEAM);
                t.set_context_phrases(&phrases.iter().map(String::as_str).collect::<Vec<_>>(), 0.0);
                t.push(&audio[range.clone()]);
                t.finish();
                let mut piece = Written::default();
                for words in t.by_ref() {
                    spoken[lang] += words.len();
                    piece.commit(&words);
                }
                if !piece.done.trim().is_empty() {
                    text = join(&text, &piece.done);
                    break;
                }
            }
        }
        let main = (0..ours.len()).max_by_key(|i| spoken[*i]).unwrap_or(0);
        (text, ours[main].clone(), self.models[self.model_for(&ours[main]).unwrap_or(0)].id)
    }
}

/// How much speech the language detector hears at once. Shorter is less sure, longer blurs a
/// change of language.
const WINDOW: usize = RATE * 5 / 2;

/// Runs shorter than this are decoded in every language of the model, and the surest wins.
const SHORT: usize = RATE * 5;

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
        let best = |l: usize| (0..n).map(|k| (score[k] - if k == l { 0.0 } else { cost }, k)).max_by(|a, b| a.0.total_cmp(&b.0)).unwrap_or((0.0, l));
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
fn quietest(audio: &[f32], r: Range<usize>) -> usize {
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
    fn update(&self, before: &str) -> Update {
        Update::Text { text: join(before, &join(&self.done, &self.open)), tail: self.tail.clone() }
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
        let t = Instant::now();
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

pub fn start(cache: &Cache, job: Job, on: OnUpdate) -> Live {
    let cache = cache.clone();
    Live::spawn("local engine", move |rx| {
        let rt = cache.get(&job.settings.languages)?;
        run(&rt, &job, &rx, &on)
    })
}

fn run(rt: &Runtime, job: &Job, rx: &Receiver<Cmd>, on: &OnUpdate) -> Result<Heard, Error> {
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
        let mut s = Session::new(&loaded.asr, &langs, Options { clock: Some(Box::new(move || clock.elapsed().as_secs_f64())), ..Default::default() });
        s.set_context_phrases(&phrases.iter().map(String::as_str).collect::<Vec<_>>(), 0.0);
        s
    };
    let several = ours.len() > 1 && rt.lid.is_some();
    let mut current = if ours.len() == 1 { Some(0) } else { None };
    let mut session = open(current);
    let mut written = Written::default();
    // What was said in the languages before this one, and where this one starts.
    let (mut before, mut from) = (String::new(), 0);
    let mut audio: Vec<f32> = Vec::new();
    let mut look_at = RATE;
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
        let mut changed = audio.len() > had && written.apply(session.push(&audio[had..]), &mut ignored);
        // Which language is it by now?
        if several && !end && audio.len() >= look_at {
            look_at = audio.len() + RATE * 3 / 2;
            // Only the part that may still turn out to be another language.
            if let Some(runs) = rt.runs(&audio[from..]) && let Some((last, lang)) = runs.last().cloned() && Some(lang) != current && (last.len() >= RATE || runs.len() == 1) {
                if runs.len() > 1 {
                    // The language changed on the way: what came before it is settled now.
                    let (text, ..) = rt.write(&audio[from..], &runs[..runs.len() - 1], job);
                    before = join(&before, &text);
                    from += last.start;
                }
                current = Some(lang);
                session = open(current);
                written = Written::default();
                written.apply(session.push(&audio[from..]), &mut ignored);
                on(Update::Lang(ours[lang].clone()));
                changed = true;
            }
        }
        if changed && !end {
            on(written.update(&before));
        }
        if end {
            break;
        }
    }
    on(Update::Step(Step::Transcribing));
    // One more look at the whole of it. The session did the work already if it was right.
    let runs = if several { rt.runs(&audio) } else { None };
    let (text, lang, model) = match runs {
        Some(runs) if runs.len() > 1 || Some(runs[0].1) != current => rt.write(&audio, &runs, job),
        _ => {
            written.apply(session.finish(), &mut ignored);
            let lang = session.lang().to_owned();
            let model = rt.model_for(&lang).map_or(rt.models[0].id, |m| rt.models[m].id);
            (join(&before, written.done.trim()), lang, model)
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

#[cfg(test)]
mod tests {
    use super::*;
    fn windows(odds: &[(usize, [f32; 2])]) -> Vec<Window> {
        odds.iter().enumerate().map(|(i, (stretch, o))| Window { range: i * WINDOW / 2..i * WINDOW / 2 + WINDOW, stretch: *stretch, odds: o.to_vec() }).collect()
    }

    #[test]
    fn one_unsure_window_doesnt_change_the_language() {
        assert_eq!(settle(&windows(&[(0, [0.95, 0.05]), (0, [0.35, 0.65]), (0, [0.9, 0.1])])), [0, 0, 0]);
    }
    #[test]
    fn a_real_change_does() {
        assert_eq!(settle(&windows(&[(0, [0.98, 0.02]), (0, [0.97, 0.03]), (1, [0.02, 0.98]), (1, [0.05, 0.95])])), [0, 0, 1, 1]);
        assert_eq!(settle(&windows(&[(0, [0.99, 0.01]), (0, [0.6, 0.4]), (0, [0.01, 0.99]), (0, [0.01, 0.99])])), [0, 0, 1, 1], "also without a pause");
    }
    #[test]
    fn cuts_where_its_quiet() {
        let mut a = vec![0.5f32; RATE];
        a[8000..9600].fill(0.001);
        assert!((8000..9600).contains(&quietest(&a, 0..RATE)));
    }
}
