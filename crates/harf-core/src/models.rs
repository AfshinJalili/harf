//! The speech models: which one hears which language, and getting them. Files come from tinyasr's
//! repository at a fixed commit and are checked against the SHA-256 written here before use.

use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use sha2::{Digest, Sha256};

/// One file, gzipped at the source unless it has a `url`.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Model {
    pub id: &'static str,
    /// Its name on disk, unpacked.
    pub file: &'static str,
    pub langs: &'static [&'static str],
    /// Of the download, in bytes.
    pub size: u64,
    /// The mirror has the same bytes.
    pub mirrored: bool,
    pub sha256: &'static str,
    /// Where it is, as it is. Empty: with tinyasr's.
    pub url: &'static str,
}

include!("catalog.rs");

/// Large models that make about half the mistakes, one for each language that has one. They write
/// the text; those of `ALL` still show it while you talk.
pub const ACCURATE: &[Model] = &[
    Model {
        id: "fa-accurate",
        file: "cohere-transcribe-2.0-persian-Q5_K_M.gguf",
        langs: &["fa"],
        size: 1_660_023_264,
        mirrored: false,
        sha256: "7afe5a7e5f9faed6137c1a19fba574d69569a8e08648bb4599fb1dcdf335f2dd",
        url: "https://github.com/AfshinJalili/harf/releases/download/models/cohere-transcribe-2.0-persian-Q5_K_M.gguf",
    },
    Model {
        id: "en-accurate",
        file: "cohere-transcribe-2.0-Q5_K_M.gguf",
        langs: &["en"],
        size: 1_660_023_168,
        mirrored: false,
        sha256: "dc4636fdfaee6f073eedc9f596277571b0d8ae978d5cb350aea1b68f9b1d6c72",
        url: "https://huggingface.co/handy-computer/cohere-transcribe-2.0-gguf/resolve/c5ee570b152bafdede71a08da15a10526d889209/cohere-transcribe-2.0-Q5_K_M.gguf",
    },
];
/// The accurate models for these languages. None if one of them has none: a dictation is written
/// all in one way.
pub fn accurate_for(languages: &[String]) -> Option<Vec<&'static Model>> {
    let mut out: Vec<&Model> = Vec::new();
    for l in languages {
        let m = accurate(l)?;
        if !out.contains(&m) {
            out.push(m);
        }
    }
    (!out.is_empty()).then_some(out)
}
/// The accurate model for a language.
pub fn accurate(lang: &str) -> Option<&'static Model> {
    ACCURATE.iter().find(|m| m.langs.contains(&crate::lang::base(lang)))
}

pub fn dir() -> PathBuf {
    crate::paths::data().join("models")
}
pub fn find(id: &str) -> Option<&'static Model> {
    ALL.iter().chain(ACCURATE).find(|m| m.id == id)
}
/// Every language some model hears, by English name.
pub fn languages() -> Vec<&'static str> {
    let mut l: Vec<&str> = ALL.iter().flat_map(|m| m.langs.iter().copied()).collect();
    l.sort_by_key(|c| crate::lang::english(c));
    l.dedup();
    l
}

/// The fewest models that hear all of `languages`, each with the ones it's for. Among equals the
/// one with the fewest other languages, then the first in the catalog.
pub fn pick(languages: &[String]) -> Vec<(&'static Model, Vec<String>)> {
    let mut left: Vec<&str> = Vec::new();
    for l in languages.iter().map(|l| crate::lang::base(l)) {
        if !left.contains(&l) && ALL.iter().any(|m| m.langs.contains(&l)) {
            left.push(l);
        }
    }
    let mut out = Vec::new();
    while !left.is_empty() {
        let covers = |m: &Model| left.iter().filter(|l| m.langs.contains(l)).count();
        let best = ALL
            .iter()
            .enumerate()
            .max_by_key(|(i, m)| {
                let n = covers(m);
                let extra = if left == ["en"] { 0 } else { m.langs.len() - n };
                (n, std::cmp::Reverse(extra), std::cmp::Reverse(*i))
            })
            .map(|(_, m)| m)
            .expect("the catalog isn't empty");
        let (own, rest): (Vec<&str>, Vec<&str>) = left.iter().partition(|l| best.langs.contains(l));
        out.push((best, own.into_iter().map(str::to_owned).collect()));
        left = rest;
    }
    out
}

/// What a set of languages needs on disk: its models, the voice detector, and the language
/// detector when there's more than one to tell apart.
pub fn needed(languages: &[String]) -> Vec<&'static Model> {
    let picks = pick(languages);
    if picks.is_empty() {
        return Vec::new();
    }
    let several = picks.iter().map(|(_, l)| l.len()).sum::<usize>() > 1;
    picks.into_iter().map(|(m, _)| m).chain([&VAD]).chain(several.then_some(&LID)).collect()
}
pub fn missing(dir: &Path, languages: &[String]) -> Vec<&'static Model> {
    needed(languages).into_iter().filter(|m| !installed(dir, m)).collect()
}
/// Whether this very version of the file is here.
pub fn installed(dir: &Path, m: &Model) -> bool {
    dir.join(m.file).exists() && std::fs::read_to_string(stamp(dir, m)).is_ok_and(|s| s.trim() == m.sha256)
}
/// Names the download a file came from.
fn stamp(dir: &Path, m: &Model) -> PathBuf {
    dir.join(format!("{}.sha256", m.file))
}
pub fn on_disk(dir: &Path, m: &Model) -> u64 {
    std::fs::metadata(dir.join(m.file)).map_or(0, |f| f.len())
}
pub fn remove(dir: &Path, m: &Model) {
    let _ = std::fs::remove_file(stamp(dir, m));
    let _ = std::fs::remove_file(dir.join(m.file));
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Trouble {
    Cancelled,
    /// The server or the connection.
    Network(String),
    /// The bytes aren't what they should be.
    Corrupt,
    Disk(String),
}
impl std::fmt::Display for Trouble {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Cancelled => f.write_str("cancelled"),
            Self::Network(e) => write!(f, "download failed: {e}"),
            Self::Corrupt => f.write_str("the download was damaged"),
            Self::Disk(e) => write!(f, "couldn't save it: {e}"),
        }
    }
}

/// Downloads `m` into `dir`. A broken download goes on where it stopped, also after a restart.
/// `progress` gets the bytes so far.
pub fn download(dir: &Path, m: &Model, stop: &AtomicBool, mut progress: impl FnMut(u64)) -> Result<(), Trouble> {
    let disk = |e: std::io::Error| Trouble::Disk(e.to_string());
    std::fs::create_dir_all(dir).map_err(disk)?;
    let part = dir.join(format!("{}.part", m.file));
    let mut last = Trouble::Network("no answer".into());
    for attempt in 0..6 {
        if attempt > 0 {
            std::thread::sleep(Duration::from_millis(400 << attempt.min(4)));
        }
        let base = if attempt % 2 == 1 && m.mirrored { MIRROR } else { HOME };
        let url = if m.url.is_empty() { format!("{base}{}.gz", m.file) } else { m.url.into() };
        match fetch(&url, &part, m, stop, &mut progress) {
            Ok(()) => {}
            Err(Trouble::Network(e)) => {
                crate::log!("download {}: {e}", m.id);
                last = Trouble::Network(e);
                continue;
            }
            Err(e) => return Err(e),
        }
        if sha256(&part).map_err(disk)? != m.sha256 {
            let _ = std::fs::remove_file(&part);
            crate::log!("download {}: wrong checksum", m.id);
            last = Trouble::Corrupt;
            continue;
        }
        let new = dir.join(format!("{}.new", m.file));
        let unpack = || {
            if !m.url.is_empty() {
                std::fs::rename(&part, dir.join(m.file))?;
                return std::fs::write(stamp(dir, m), m.sha256);
            }
            let mut gz = flate2::read::GzDecoder::new(std::io::BufReader::new(std::fs::File::open(&part)?));
            let mut out = std::fs::File::create(&new)?;
            std::io::copy(&mut gz, &mut out)?;
            out.sync_all()?;
            std::fs::rename(&new, dir.join(m.file))?;
            std::fs::write(stamp(dir, m), m.sha256)?;
            std::fs::remove_file(&part)
        };
        return unpack().map_err(|e| {
            let _ = std::fs::remove_file(&new);
            disk(e)
        });
    }
    Err(last)
}

fn fetch(url: &str, part: &Path, m: &Model, stop: &AtomicBool, progress: &mut impl FnMut(u64)) -> Result<(), Trouble> {
    let net = |e: String| Trouble::Network(e);
    let disk = |e: std::io::Error| Trouble::Disk(e.to_string());
    let mut have = std::fs::metadata(part).map_or(0, |f| f.len());
    if have > m.size {
        std::fs::remove_file(part).map_err(disk)?;
        have = 0;
    }
    if have == m.size {
        return Ok(());
    }
    let agent = crate::engine::gemini::agent(Duration::from_secs(20));
    let mut req = agent.get(url);
    if have > 0 {
        req = req.header("Range", format!("bytes={have}-"));
    }
    let mut res = req.call().map_err(|e| net(e.to_string()))?;
    let goes_on = res.status() == 206;
    if !goes_on {
        have = 0;
    }
    let mut out = std::fs::OpenOptions::new().create(true).write(true).append(goes_on).truncate(!goes_on).open(part).map_err(disk)?;
    let mut body = res.body_mut().with_config().limit(m.size + 1).reader();
    let mut buf = vec![0; 1 << 16];
    loop {
        if stop.load(Ordering::Relaxed) {
            return Err(Trouble::Cancelled);
        }
        match body.read(&mut buf) {
            Ok(0) => break,
            Ok(n) => {
                out.write_all(&buf[..n]).map_err(disk)?;
                have += n as u64;
                progress(have);
            }
            Err(e) => return Err(net(e.to_string())),
        }
    }
    if have == m.size { Ok(()) } else { Err(net(format!("got {have} of {} bytes", m.size))) }
}

pub fn sha256(file: &Path) -> std::io::Result<String> {
    let mut f = std::fs::File::open(file)?;
    let mut h = Sha256::new();
    std::io::copy(&mut f, &mut h)?;
    Ok(h.finalize().iter().map(|b| format!("{b:02x}")).collect())
}

#[cfg(test)]
mod tests {
    use super::*;
    fn picked(l: &[&str]) -> Vec<&'static str> {
        pick(&l.iter().map(|s| (*s).to_owned()).collect::<Vec<_>>()).into_iter().map(|(m, _)| m.id).collect()
    }

    #[test]
    fn as_few_models_as_possible() {
        assert_eq!(picked(&["en", "fa"]), ["en-fa"]);
        assert_eq!(picked(&["fa-IR", "en-US"]), ["en-fa"]);
        assert_eq!(picked(&["fa"]), ["fa"], "its own model is better than a shared one");
        assert_eq!(picked(&["en", "ru"]), ["en-ru-uk"]);
        assert_eq!(picked(&["de", "fr"]), ["fr-de"]);
        assert_eq!(picked(&["fa", "de"]).len(), 2);
        assert_eq!(picked(&["en", "fa", "de"]), ["en-fa", "fr-de"]);
        assert_eq!(picked(&["xx"]), Vec::<&str>::new());
    }

    #[test]
    fn the_language_detector_only_when_theres_a_choice() {
        assert!(!needed(&["en".into()]).contains(&&LID));
        assert!(needed(&["en".into(), "fa".into()]).contains(&&LID));
    }

    #[test]
    fn accurate_models_come_for_all_languages_or_none() {
        let ids = |l: &[&str]| {
            accurate_for(&l.iter().map(|s| (*s).to_owned()).collect::<Vec<_>>()).map(|v| v.iter().map(|m| m.id).collect::<Vec<_>>())
        };
        assert_eq!(ids(&["fa", "en-US"]), Some(vec!["fa-accurate", "en-accurate"]));
        assert_eq!(ids(&["en", "en-GB"]), Some(vec!["en-accurate"]));
        assert_eq!(ids(&["fa", "tg"]), None);
        assert_eq!(ids(&[]), None);
    }

    #[test]
    fn the_catalog_is_sound() {
        for m in ALL.iter().chain([&VAD, &LID]) {
            assert_eq!(m.sha256.len(), 64, "{}", m.id);
            assert!(m.size > 100_000);
            assert!(m.langs.iter().all(|l| crate::lang::known(l)), "{:?}", m.langs);
        }
        assert!(languages().len() > 60);
        for m in ACCURATE {
            assert!(m.sha256.len() == 64 && m.url.starts_with("https://") && m.url.ends_with(".gguf"), "{}", m.id);
        }
    }
}
