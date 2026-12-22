//! Counts, not contents: how much was dictated on each day.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

#[derive(Clone, Copy, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Day {
    pub dictations: u32,
    pub words: u32,
    pub secs: f32,
}

/// Days as `2026-12-22`.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Stats {
    pub days: BTreeMap<String, Day>,
}

/// An average typist's speed, in words a minute.
pub const TYPING_WPM: f32 = 40.0;

pub fn path() -> std::path::PathBuf {
    crate::paths::state().join("stats.json")
}
pub fn day(ms: u64) -> String {
    let t = crate::log::local(ms);
    format!("{:04}-{:02}-{:02}", t.tm_year + 1900, t.tm_mon + 1, t.tm_mday)
}

impl Stats {
    pub fn load() -> Self {
        std::fs::read(path()).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default()
    }
    pub fn save(&self) -> std::io::Result<()> {
        crate::paths::write_atomic(&path(), &serde_json::to_vec(self)?)
    }
    pub fn add(&mut self, at: u64, text: &str, secs: f32) {
        let d = self.days.entry(day(at)).or_default();
        d.dictations += 1;
        d.words += text.split_whitespace().count() as u32;
        d.secs += secs;
    }
    pub fn total(&self) -> Day {
        self.days.values().fold(Day::default(), |a, d| Day {
            dictations: a.dictations + d.dictations,
            words: a.words + d.words,
            secs: a.secs + d.secs,
        })
    }
    /// The last `n` days up to `now`, oldest first, empty ones included.
    pub fn last(&self, n: u64, now: u64) -> Vec<(String, Day)> {
        (0..n)
            .rev()
            .map(|i| day(now.saturating_sub(i * 86_400_000)))
            .map(|k| {
                let d = self.days.get(&k).copied().unwrap_or_default();
                (k, d)
            })
            .collect()
    }
}
impl Day {
    /// Words spoken a minute.
    pub fn wpm(&self) -> f32 {
        if self.secs < 1.0 { 0.0 } else { self.words as f32 * 60.0 / self.secs }
    }
    /// Seconds saved over typing the same words.
    pub fn saved(&self) -> f32 {
        (self.words as f32 * 60.0 / TYPING_WPM - self.secs).max(0.0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn counts_words_and_time_saved() {
        let mut s = Stats::default();
        let now = crate::paths::now_ms();
        s.add(now, "one two three four", 2.0);
        s.add(now, "سلام خوبی", 1.0);
        let t = s.total();
        assert_eq!((t.dictations, t.words), (2, 6));
        assert_eq!(t.wpm(), 120.0);
        assert_eq!(t.saved(), 6.0);
        let week = s.last(7, now);
        assert_eq!((week.len(), week[6].1.words, week[0].1.words), (7, 6, 0));
    }
}
