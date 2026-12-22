//! Small, predictable fixes to what an engine wrote: no model, no surprises, the same on every
//! run. Online cleanup does the hard cases; this keeps local dictation neat too.

use crate::settings::{Digits, Settings};
use crate::words::{self, Word};

const ZWNJ: char = '\u{200c}';

fn persian(c: char) -> bool {
    matches!(c, '\u{600}'..='\u{6ff}' | '\u{200c}') && !matches!(c, '،' | '؛' | '؟' | '٪' | '۰'..='۹' | '٠'..='٩')
}
fn has_persian(s: &str) -> bool {
    s.chars().any(persian)
}
/// A token's letters without the punctuation around them.
fn bare(token: &str) -> &str {
    token.trim_matches(|c: char| !c.is_alphanumeric() && c != ZWNJ && !matches!(c, '\u{64b}'..='\u{652}'))
}

/// Everything, in order. `cleaned`: the online cleanup already did what a model does better.
pub fn tidy(text: &str, s: &Settings, words: &[Word], cleaned: bool) -> String {
    let mut t = letters(text);
    if !cleaned {
        if s.drop_fillers {
            t = drop_fillers(&t);
        }
        if s.spoken_punctuation {
            t = spoken_punctuation(&t);
        }
        if s.half_spaces {
            t = half_spaces(&t);
        }
        t = punctuation(&t);
        t = words::apply(&t, words);
    }
    digits(&t, s.digits).trim().to_owned()
}

/// Arabic ي and ك as the Persian letters, in text that is Persian: پ چ ژ گ or either letter's
/// Persian form gives it away. Arabic text stays as it is.
fn letters(text: &str) -> String {
    if !text.chars().any(|c| matches!(c, 'پ' | 'چ' | 'ژ' | 'گ' | 'ی' | 'ک')) {
        return text.into();
    }
    text.replace('ي', "ی").replace('ك', "ک")
}

const FILLERS: &[&str] = &["um", "uh", "umm", "uhh", "uhm", "erm", "hmm", "mhm", "اوم", "اومم", "اِ", "اِم", "اممم", "امم", "ممم"];

/// Hesitations go, with a comma that only belonged to them. The next word takes over a sentence's
/// capital letter.
fn drop_fillers(text: &str) -> String {
    map_lines(text, |line| {
        let mut out: Vec<String> = Vec::new();
        let mut capital = false;
        for token in line.split(' ').filter(|t| !t.is_empty()) {
            let word = bare(token);
            if !word.is_empty() && FILLERS.contains(&word.to_lowercase().as_str()) {
                let ends = token.ends_with(['.', '?', '!', '؟']);
                if ends
                    && let Some(last) = out.last_mut()
                    && !last.ends_with(['.', '?', '!', '؟'])
                {
                    let mark = token.chars().last().unwrap_or('.');
                    *last = format!("{}{mark}", last.trim_end_matches([',', '،']));
                }
                capital |=
                    word.starts_with(char::is_uppercase) && (out.is_empty() || out.last().is_some_and(|l| l.ends_with(['.', '?', '!'])));
                continue;
            }
            out.push(if std::mem::take(&mut capital) { capitalize(token) } else { token.into() });
        }
        out.join(" ")
    })
}

fn capitalize(s: &str) -> String {
    let mut c = s.chars();
    c.next().map_or_else(String::new, |f| f.to_uppercase().chain(c).collect())
}

fn map_lines(text: &str, f: impl Fn(&str) -> String) -> String {
    text.split('\n').map(f).collect::<Vec<_>>().join("\n")
}

/// Phrases nobody says as part of a sentence, so replacing them is safe.
const SPOKEN: &[(&str, &str)] = &[
    ("new paragraph", "\n\n"),
    ("new line", "\n"),
    ("newline", "\n"),
    ("question mark", "?"),
    ("exclamation mark", "!"),
    ("exclamation point", "!"),
    ("full stop", "."),
    ("پاراگراف جدید", "\n\n"),
    ("نقطه سر خط", ".\n"),
    ("خط جدید", "\n"),
    ("علامت سوال", "؟"),
    ("علامت سؤال", "؟"),
    ("علامت تعجب", "!"),
    ("نقطه ویرگول", "؛"),
    ("ویرگول", "،"),
];

fn spoken_punctuation(text: &str) -> String {
    let tokens: Vec<&str> = text.split(' ').collect();
    let mut out = String::with_capacity(text.len());
    let mut i = 0;
    let mut capital = false;
    while i < tokens.len() {
        let hit = SPOKEN.iter().find(|(phrase, _)| {
            let n = phrase.split(' ').count();
            tokens.len() >= i + n && phrase.split(' ').zip(&tokens[i..]).all(|(p, t)| bare(t).to_lowercase() == p)
                // "a new line of products" is a sentence, not a command.
                && !(i > 0 && matches!(bare(tokens[i - 1]).to_lowercase().as_str(), "a" | "an" | "the" | "this" | "that" | "each" | "every" | "یه" | "یک" | "این" | "اون" | "هر"))
        });
        if let Some((phrase, mark)) = hit {
            while out.ends_with([' ', ',', '،']) || (mark.starts_with(['?', '!', '.', '؟']) && out.ends_with(['.', ','])) {
                out.pop();
            }
            out.push_str(mark);
            i += phrase.split(' ').count();
            capital = mark.contains(['\n', '?', '!', '.']);
            continue;
        }
        if !out.is_empty() && !out.ends_with('\n') {
            out.push(' ');
        }
        let token = tokens[i];
        out.push_str(&if std::mem::take(&mut capital) { capitalize(token) } else { token.into() });
        i += 1;
    }
    out
}

/// Endings written with a half-space after a word: کتاب ها, بزرگ تر.
const SUFFIXES: &[&str] = &[
    "ها",
    "های",
    "هایی",
    "هام",
    "هات",
    "هاش",
    "هاشون",
    "هامون",
    "هاتون",
    "هایم",
    "هایت",
    "هایش",
    "هایمان",
    "هایتان",
    "هایشان",
    "تر",
    "ترین",
    "تری",
    "ترها",
];

fn half_spaces(text: &str) -> String {
    if !has_persian(text) {
        return text.into();
    }
    map_lines(text, |line| {
        let mut out = String::with_capacity(line.len());
        for token in line.split(' ').filter(|t| !t.is_empty()) {
            // The last word so far, to its end: with punctuation after it nothing joins.
            let last = out.rsplit(' ').next().unwrap_or("");
            let word = bare(token);
            let starts_clean = token.starts_with(persian);
            let prefix = matches!(last, "می" | "نمی") && starts_clean && word.chars().count() > 1;
            let suffix =
                SUFFIXES.contains(&word) && starts_clean && last.ends_with(persian) && last.chars().count() > 1 && !last.ends_with(ZWNJ);
            if prefix || suffix {
                out.push(ZWNJ);
            } else if !out.is_empty() {
                out.push(' ');
            }
            out.push_str(token);
        }
        out
    })
}

/// No space before a mark, and Persian marks in Persian sentences.
fn punctuation(text: &str) -> String {
    let chars: Vec<char> = text.chars().collect();
    let mut out = String::with_capacity(text.len());
    for (i, &c) in chars.iter().enumerate() {
        if matches!(c, ',' | ';' | '?' | '!' | '.' | '،' | '؛' | '؟') {
            // ".env" and ".." start with a dot on purpose.
            let ends = chars.get(i + 1).is_none_or(|n| n.is_whitespace() || matches!(n, '!' | '?' | '؟'));
            if ends {
                while out.ends_with(' ') {
                    out.pop();
                }
            }
            let before = out.chars().rev().find(|c| c.is_alphanumeric());
            let c = match c {
                ',' if ends && before.is_some_and(persian) => '،',
                ';' if ends && before.is_some_and(persian) => '؛',
                '?' if ends && before.is_some_and(persian) => '؟',
                c => c,
            };
            out.push(c);
        } else if !(c == ' ' && out.ends_with([' ', '\n'])) {
            out.push(c);
        }
    }
    out
}

pub fn digits(text: &str, how: Digits) -> String {
    match how {
        Digits::Auto => text.into(),
        Digits::Latin => text
            .chars()
            .map(|c| match c {
                '۰'..='۹' => char::from(b'0' + (c as u32 - '۰' as u32) as u8),
                '٠'..='٩' => char::from(b'0' + (c as u32 - '٠' as u32) as u8),
                '٫' => '.',
                '٬' => ',',
                '٪' => '%',
                c => c,
            })
            .collect(),
        // Numbers inside Latin words (v2, h264, main.py:12) stay.
        Digits::Persian => text
            .split_inclusive([' ', '\n'])
            .map(|t| {
                if t.chars().any(|c| c.is_ascii_alphabetic()) {
                    t.into()
                } else {
                    t.chars()
                        .map(|c| if c.is_ascii_digit() { char::from_u32('۰' as u32 + (c as u32 - '0' as u32)).unwrap_or(c) } else { c })
                        .collect::<String>()
                }
            })
            .collect(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn t(s: &str) -> String {
        tidy(s, &Settings::default(), &[], false)
    }

    #[test]
    fn persian_half_spaces() {
        assert_eq!(t("می خوام کتاب ها رو بخونم"), "می‌خوام کتاب‌ها رو بخونم");
        assert_eq!(t("نمی دونم کدوم بزرگ تره یا بزرگ تر."), "نمی‌دونم کدوم بزرگ تره یا بزرگ‌تر.");
        assert_eq!(t("تست ها، ها"), "تست‌ها، ها", "nothing joins across punctuation");
        assert_eq!(t("فایل config ها"), "فایل config ها", "not after a Latin word");
        assert_eq!(t("می‌خوام"), "می‌خوام", "already right");
    }

    #[test]
    fn hesitations_go_and_words_stay() {
        assert_eq!(t("Um, I think uh, we should go."), "I think we should go.");
        assert_eq!(t("Uh, hello"), "Hello");
        assert_eq!(t("hello um."), "hello.");
        assert_eq!(t("the album is done"), "the album is done");
        assert_eq!(t("اوم من می رم"), "من می‌رم");
    }

    #[test]
    fn spoken_marks() {
        assert_eq!(t("first item new line second item"), "first item\nSecond item");
        assert_eq!(t("are you there question mark yes"), "are you there? Yes");
        assert_eq!(t("سلام خط جدید خوبی علامت سوال"), "سلام\nخوبی؟");
        assert_eq!(t("we launched a new line of shoes"), "we launched a new line of shoes");
        assert_eq!(t("New line. Hello"), "Hello");
    }

    #[test]
    fn marks_match_the_script() {
        assert_eq!(t("سلام, خوبی?"), "سلام، خوبی؟");
        assert_eq!(t("Hello , world !"), "Hello, world!");
        assert_eq!(t("open .env and ../main.rs"), "open .env and ../main.rs");
        assert_eq!(t("این function, اون یکی"), "این function, اون یکی");
    }

    #[test]
    fn arabic_letters_become_persian_only_in_persian() {
        assert_eq!(t("كتاب من ی"), "کتاب من ی");
        assert_eq!(t("كتابي"), "كتابي");
    }

    #[test]
    fn digits_either_way() {
        assert_eq!(digits("ساعت ۱۲:۳۰ و ۵۰٪", Digits::Latin), "ساعت 12:30 و 50%");
        assert_eq!(digits("ساعت 12 نسخه v2 و h264", Digits::Persian), "ساعت ۱۲ نسخه v2 و h264");
        assert_eq!(digits("12", Digits::Auto), "12");
    }

    #[test]
    fn a_cleaned_text_only_gets_its_digits() {
        let s = Settings { digits: Digits::Latin, ..Default::default() };
        assert_eq!(tidy("Um ۱۲ new line", &s, &[], true), "Um 12 new line");
    }

    #[test]
    fn switches_switch() {
        let s = Settings { half_spaces: false, drop_fillers: false, spoken_punctuation: false, ..Default::default() };
        assert_eq!(tidy("um می خوام new line", &s, &[], false), "um می خوام new line");
    }
}
