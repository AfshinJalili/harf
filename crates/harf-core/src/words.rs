//! The word list: names and jargon to spell exactly. `~/.config/harf/words.txt`, one per line,
//! optionally with how it's heard: `kubectl = cube control, کیوب کنترل`. People edit it by hand,
//! so comments and order stay.

use std::path::PathBuf;

#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Word {
    /// As it should be written.
    pub written: String,
    /// What the engine writes instead, when it doesn't know the word.
    pub heard: Vec<String>,
}

pub fn path() -> PathBuf {
    crate::paths::config().join("words.txt")
}

fn squash(s: &str) -> String {
    s.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn parse_line(line: &str) -> Option<Word> {
    let line = line.trim();
    if line.is_empty() || line.starts_with('#') {
        return None;
    }
    let (written, heard) = line.split_once(" = ").unwrap_or((line, ""));
    let written = squash(written);
    (!written.is_empty()).then(|| Word {
        written,
        heard: heard.split([',', '،']).map(squash).filter(|h| !h.is_empty()).collect(),
    })
}

pub fn parse(text: &str) -> Vec<Word> {
    let mut words: Vec<Word> = Vec::new();
    for word in text.lines().filter_map(parse_line) {
        if !words.iter().any(|w| w.written == word.written) {
            words.push(word);
        }
    }
    words
}

fn line(word: &Word) -> String {
    match word.heard.is_empty() {
        true => word.written.clone(),
        false => format!("{} = {}", word.written, word.heard.join(", ")),
    }
}

/// The file's text with `word` added, or replaced where it was.
pub fn with(text: &str, word: &Word) -> Result<String, &'static str> {
    let written = squash(&word.written);
    if written.is_empty() {
        return Err("empty");
    }
    if written.starts_with('#') || written.contains(" = ") {
        return Err("symbol");
    }
    if written.chars().count() > 80 {
        return Err("long");
    }
    let word = Word { written, heard: word.heard.iter().map(|h| squash(h)).filter(|h| !h.is_empty()).collect() };
    let mut found = false;
    let mut lines: Vec<String> = Vec::new();
    for l in text.lines() {
        if parse_line(l).is_some_and(|w| w.written == word.written) {
            if !std::mem::replace(&mut found, true) {
                lines.push(line(&word));
            }
        } else {
            lines.push(l.into());
        }
    }
    if !found {
        lines.push(line(&word));
    }
    Ok(lines.join("\n") + "\n")
}

pub fn without(text: &str, written: &str) -> String {
    let lines: Vec<&str> = text.lines().filter(|l| parse_line(l).is_none_or(|w| w.written != written.trim())).collect();
    if lines.is_empty() { String::new() } else { lines.join("\n") + "\n" }
}

fn read() -> String {
    std::fs::read_to_string(path()).unwrap_or_default()
}
pub fn load() -> Vec<Word> {
    parse(&read())
}
pub fn add(word: &Word) -> Result<(), String> {
    let text = with(&read(), word)?;
    crate::paths::write_atomic(&path(), text.as_bytes()).map_err(|e| e.to_string())
}
/// False when it wasn't in the list.
pub fn remove(written: &str) -> std::io::Result<bool> {
    let text = read();
    if !parse(&text).iter().any(|w| w.written == written.trim()) {
        return Ok(false);
    }
    crate::paths::write_atomic(&path(), without(&text, written).as_bytes())?;
    Ok(true)
}

fn is_word_char(c: char) -> bool {
    c.is_alphanumeric() || c == '_' || c == '\u{200c}'
}

/// Writes every heard form, and every differently cased one, as it should be written.
pub fn apply(text: &str, words: &[Word]) -> String {
    let mut forms: Vec<(Vec<char>, &str)> = words
        .iter()
        .flat_map(|w| {
            let own = std::iter::once(w.written.as_str()).filter(|s| s.is_ascii());
            own.chain(w.heard.iter().map(String::as_str)).map(move |h| (fold(h), w.written.as_str()))
        })
        .filter(|(f, _)| !f.is_empty())
        .collect();
    // The longest first, so "open code" wins over "code".
    forms.sort_by_key(|(f, _)| std::cmp::Reverse(f.len()));
    if forms.is_empty() {
        return text.into();
    }
    let chars: Vec<char> = text.chars().collect();
    let folded: Vec<char> = chars.iter().map(|&c| fold_char(c)).collect();
    let mut out = String::with_capacity(text.len());
    let mut i = 0;
    while i < chars.len() {
        let starts = i == 0 || !is_word_char(chars[i - 1]) || !is_word_char(chars[i]);
        let hit = starts
            .then(|| {
                forms.iter().find(|(f, _)| {
                    folded[i..].starts_with(f)
                        && chars.get(i + f.len()).is_none_or(|&c| !is_word_char(c) || !is_word_char(chars[i + f.len() - 1]))
                })
            })
            .flatten();
        match hit {
            Some((f, written)) => {
                out.push_str(written);
                i += f.len();
            }
            None => {
                out.push(chars[i]);
                i += 1;
            }
        }
    }
    out
}

fn fold_char(c: char) -> char {
    match c {
        'ي' => 'ی',
        'ك' => 'ک',
        c => c.to_lowercase().next().unwrap_or(c),
    }
}
fn fold(s: &str) -> Vec<char> {
    s.chars().map(fold_char).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    fn w(line: &str) -> Word {
        parse_line(line).unwrap()
    }

    #[test]
    fn the_file_keeps_its_comments_and_order() {
        let text = "# tools\nHyprland\nkubectl = cube control, کیوب کنترل\n\n";
        assert_eq!(parse(text).len(), 2);
        assert_eq!(parse(text)[1].heard, ["cube control", "کیوب کنترل"]);
        let added = with(text, &w("Rune")).unwrap();
        assert!(added.starts_with(text) && added.ends_with("Rune\n"), "{added:?}");
        let changed = with(text, &w("Hyprland = hyper land")).unwrap();
        assert_eq!(changed.lines().nth(1), Some("Hyprland = hyper land"));
        assert_eq!(without(text, "Hyprland").lines().next(), Some("# tools"));
        assert!(with(text, &Word::default()).is_err());
        assert!(with(text, &Word { written: "x".repeat(81), heard: vec![] }).is_err());
    }

    #[test]
    fn replaces_whole_words_only_and_the_longest_first() {
        let words = [w("OpenCode = open code"), w("Code = code"), w("Kubernetes = کوبرنتیز, cooper netties")];
        assert_eq!(apply("I use open code and code.", &words), "I use OpenCode and Code.");
        assert_eq!(apply("decode encoder", &words), "decode encoder");
        assert_eq!(apply("روی کوبرنتیز بالا بیار", &words), "روی Kubernetes بالا بیار");
        assert_eq!(apply("Cooper Netties!", &words), "Kubernetes!");
    }

    #[test]
    fn fixes_the_case_of_a_word_it_knows() {
        assert_eq!(apply("hyprland and HYPRLAND", &[w("Hyprland")]), "Hyprland and Hyprland");
        assert_eq!(apply("use c++ now", &[w("C++")]), "use C++ now");
    }
}
