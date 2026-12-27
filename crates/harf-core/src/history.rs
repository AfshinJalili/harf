//! Recent dictations, one JSON file each, so a crash can lose at most the one being written.
//! Only their owner can read them. An entry is saved before its text is pasted: text that lands
//! nowhere is still here.

use std::path::{Path, PathBuf};
use std::time::Duration;

use serde::{Deserialize, Serialize};

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Status {
    /// Being transcribed. After a crash this becomes `Failed`.
    #[default]
    Working,
    /// Pasted at the cursor.
    Pasted,
    /// On the clipboard, or only here.
    Copied,
    Failed,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Entry {
    pub id: String,
    /// When it started, in ms since 1970.
    pub at: u64,
    pub secs: f32,
    pub status: Status,
    pub text: String,
    /// What the engine heard, when tidying or cleanup changed it.
    #[serde(skip_serializing_if = "String::is_empty")]
    pub heard: String,
    /// `local` or `online`, and which model.
    pub engine: String,
    pub model: String,
    #[serde(skip_serializing_if = "String::is_empty")]
    pub lang: String,
    /// The window class it went to.
    #[serde(skip_serializing_if = "String::is_empty")]
    pub app: String,
    #[serde(skip_serializing_if = "String::is_empty")]
    pub error: String,
    /// From the release of the key to the text, in ms.
    pub took: u32,
    /// When it was last tried again, in ms since 1970.
    #[serde(skip_serializing_if = "is_zero")]
    pub retried: u64,
    /// Whether the recording is still here.
    #[serde(skip)]
    pub audio: bool,
}

fn is_zero(n: &u64) -> bool {
    *n == 0
}

#[derive(Clone, Debug)]
pub struct History {
    dir: PathBuf,
}

/// How long an entry may be `Working`: longer than any dictation takes.
const STALE: Duration = Duration::from_secs(120);

fn valid(id: &str) -> bool {
    !id.is_empty() && id.len() < 40 && id.bytes().all(|b| b.is_ascii_digit() || b == b'-')
}

impl Default for History {
    fn default() -> Self {
        Self::at(crate::paths::state().join("history"))
    }
}

impl History {
    pub fn at(dir: impl Into<PathBuf>) -> Self {
        Self { dir: dir.into() }
    }
    fn json(&self, id: &str) -> PathBuf {
        self.dir.join(format!("{id}.json"))
    }
    fn wav(&self, id: &str) -> PathBuf {
        self.dir.join(format!("{id}.wav"))
    }

    pub fn save(&self, entry: &Entry) -> std::io::Result<()> {
        if !valid(&entry.id) {
            return Err(std::io::ErrorKind::InvalidInput.into());
        }
        crate::paths::write_atomic(&self.json(&entry.id), &serde_json::to_vec(entry)?)
    }
    pub fn save_audio(&self, id: &str, pcm: &[i16]) -> std::io::Result<()> {
        if !valid(id) {
            return Err(std::io::ErrorKind::InvalidInput.into());
        }
        crate::paths::write_atomic(&self.wav(id), &crate::audio::wav(pcm))
    }
    pub fn audio(&self, id: &str) -> Option<Vec<i16>> {
        valid(id).then(|| std::fs::read(self.wav(id)).ok()).flatten().and_then(|b| crate::audio::read_wav(&b).ok())
    }
    pub fn drop_audio(&self, id: &str) {
        if valid(id) {
            let _ = std::fs::remove_file(self.wav(id));
        }
    }

    fn read(&self, path: &Path) -> Option<Entry> {
        let mut e: Entry = serde_json::from_slice(&std::fs::read(path).ok()?).ok()?;
        let stem = path.file_stem()?.to_str()?;
        if e.id != stem || !valid(stem) {
            return None;
        }
        let since = e.at.max(e.retried);
        if e.status == Status::Working && crate::paths::now_ms().saturating_sub(since) > STALE.as_millis() as u64 + (e.secs * 1000.0) as u64
        {
            // One that had its text before it was tried again still has it.
            (e.status, e.error) = if e.text.is_empty() { (Status::Failed, "interrupted".into()) } else { (Status::Copied, String::new()) };
        }
        e.audio = self.wav(stem).exists();
        Some(e)
    }
    pub fn get(&self, id: &str) -> Option<Entry> {
        valid(id).then(|| self.read(&self.json(id))).flatten()
    }

    /// The newest first. `query` matches the text without case.
    pub fn list(&self, query: &str) -> Vec<Entry> {
        let query = query.trim().to_lowercase();
        let Ok(dir) = std::fs::read_dir(&self.dir) else { return Vec::new() };
        let mut all: Vec<Entry> = dir
            .flatten()
            .map(|f| f.path())
            .filter(|p| p.extension().is_some_and(|e| e == "json"))
            .filter_map(|p| self.read(&p))
            .filter(|e| query.is_empty() || e.text.to_lowercase().contains(&query))
            .collect();
        all.sort_by(|a, b| b.at.cmp(&a.at).then_with(|| b.id.cmp(&a.id)));
        all
    }

    pub fn delete(&self, id: &str) -> bool {
        self.drop_audio(id);
        valid(id) && std::fs::remove_file(self.json(id)).is_ok()
    }
    /// How many there were.
    pub fn clear(&self) -> usize {
        self.list("").iter().filter(|e| self.delete(&e.id)).count()
    }
    /// Deletes what's older than `days` (0: nothing is) and all but the newest `max`.
    pub fn trim(&self, days: u32, max: u32) {
        let Ok(dir) = std::fs::read_dir(&self.dir) else { return };
        let oldest = crate::paths::now_ms().saturating_sub(u64::from(days) * 86_400_000);
        let mut json_count = 0usize;
        let mut maybe_old = false;
        for entry in dir.flatten() {
            let path = entry.path();
            if path.extension().is_none_or(|e| e != "json") {
                continue;
            }
            json_count += 1;
            if days > 0 && !maybe_old {
                // Filenames are `{at_ms}-{pid}.json`. If any file has an older timestamp (or an
                // unexpected name), fall back to the full check.
                let ts = path.file_stem().and_then(|s| s.to_str()).and_then(|s| s.split('-').next()).and_then(|s| s.parse::<u64>().ok());
                if ts.is_none_or(|at| at < oldest) {
                    maybe_old = true;
                }
            }
        }
        if !maybe_old && json_count <= max as usize {
            return;
        }
        for (i, e) in self.list("").iter().enumerate() {
            if e.status != Status::Working && ((days > 0 && e.at < oldest) || i >= max as usize) {
                self.delete(&e.id);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn entry(id: &str, at: u64, text: &str) -> Entry {
        Entry { id: id.into(), at, text: text.into(), status: Status::Pasted, ..Default::default() }
    }

    #[test]
    fn newest_first_searchable_and_private() {
        let dir = tempfile::tempdir().unwrap();
        let h = History::at(dir.path().join("h"));
        let now = crate::paths::now_ms();
        h.save(&entry("1-1", now - 2000, "Hello there")).unwrap();
        h.save(&entry("1-2", now - 1000, "سلام")).unwrap();
        assert_eq!(h.list("").iter().map(|e| e.id.as_str()).collect::<Vec<_>>(), ["1-2", "1-1"]);
        assert_eq!(h.list("HELLO").len(), 1);
        assert_eq!(h.list("لام")[0].id, "1-2");
        use std::os::unix::fs::PermissionsExt;
        assert_eq!(std::fs::metadata(h.json("1-1")).unwrap().permissions().mode() & 0o777, 0o600);
        assert_eq!(std::fs::metadata(&h.dir).unwrap().permissions().mode() & 0o777, 0o700);
    }

    #[test]
    fn ids_cant_leave_the_folder() {
        let dir = tempfile::tempdir().unwrap();
        let h = History::at(dir.path());
        std::fs::write(dir.path().join("x.json"), "{}").unwrap();
        for id in ["../x", "x", "", "a/b"] {
            assert!(h.get(id).is_none() && !h.delete(id) && h.save(&entry(id, 1, "")).is_err(), "{id}");
        }
        assert!(dir.path().join("x.json").exists());
    }

    #[test]
    fn trims_by_age_and_number() {
        let dir = tempfile::tempdir().unwrap();
        let h = History::at(dir.path());
        let now = crate::paths::now_ms();
        for i in 0..5u64 {
            h.save(&entry(&format!("{i}-0"), now - i * 86_400_000 - 1000, "x")).unwrap();
        }
        h.save_audio("4-0", &[1, 2, 3]).unwrap();
        h.trim(0, 100);
        assert_eq!(h.list("").len(), 5, "0 days keeps everything");
        h.trim(3, 100);
        assert_eq!(h.list("").len(), 3);
        assert!(h.audio("4-0").is_none(), "the recording goes too");
        h.trim(3, 2);
        assert_eq!(h.list("").len(), 2);
        assert_eq!(h.clear(), 2);
    }

    #[test]
    fn a_crash_leaves_a_failed_entry_with_its_recording() {
        let dir = tempfile::tempdir().unwrap();
        let h = History::at(dir.path());
        h.save(&Entry { id: "5-1".into(), at: crate::paths::now_ms() - 200_000, ..Default::default() }).unwrap();
        h.save_audio("5-1", &[100; 1600]).unwrap();
        let e = h.get("5-1").unwrap();
        assert_eq!((e.status, e.audio), (Status::Failed, true));
        assert_eq!(h.audio("5-1").unwrap().len(), 1600);
    }
}
