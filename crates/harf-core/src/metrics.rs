//! How far a transcript is from what was said: word and character error rates.

/// Text as it counts: lower case, no punctuation, one spelling per letter and digit.
pub fn normalize(s: &str) -> String {
    let mapped: String = s
        .chars()
        .flat_map(|c| {
            let c = match c {
                'ي' | 'ى' => 'ی',
                'ك' => 'ک',
                'ۀ' | 'ة' => 'ه',
                'أ' | 'إ' | 'ٱ' => 'ا',
                'ؤ' => 'و',
                '۰'..='۹' => char::from(b'0' + (c as u32 - '۰' as u32) as u8),
                '٠'..='٩' => char::from(b'0' + (c as u32 - '٠' as u32) as u8),
                // The half-space joins what some write apart, so it counts as a space.
                '\u{200c}' | '\u{200b}' | '\u{a0}' => ' ',
                '\'' | '’' | '‘' => '\u{0}',
                '\u{64b}'..='\u{65f}' | '\u{670}' | '\u{640}' => '\u{0}',
                c => c,
            };
            c.to_lowercase()
        })
        .filter(|&c| c != '\u{0}')
        .map(|c| if c.is_alphanumeric() || matches!(c, '\u{300}'..='\u{36f}' | '\u{900}'..='\u{d7f}') { c } else { ' ' })
        .collect();
    mapped.split_whitespace().collect::<Vec<_>>().join(" ")
}

/// Fewest insertions, deletions and substitutions from `a` to `b`.
pub fn distance<T: PartialEq>(a: &[T], b: &[T]) -> usize {
    let mut row: Vec<usize> = (0..=b.len()).collect();
    for (i, x) in a.iter().enumerate() {
        let mut diagonal = std::mem::replace(&mut row[0], i + 1);
        for (j, y) in b.iter().enumerate() {
            let next = (diagonal + usize::from(x != y)).min(row[j] + 1).min(row[j + 1] + 1);
            diagonal = std::mem::replace(&mut row[j + 1], next);
        }
    }
    row[b.len()]
}

/// Errors and length, to add up over many sentences.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Score {
    pub errors: usize,
    pub total: usize,
}
impl Score {
    pub fn rate(self) -> f64 {
        if self.total == 0 { 0.0 } else { self.errors as f64 / self.total as f64 }
    }
}
impl std::ops::Add for Score {
    type Output = Self;
    fn add(self, o: Self) -> Self {
        Self { errors: self.errors + o.errors, total: self.total + o.total }
    }
}

pub fn wer(said: &str, heard: &str) -> Score {
    let (a, b) = (normalize(said), normalize(heard));
    let (a, b): (Vec<&str>, Vec<&str>) =
        (a.split(' ').filter(|w| !w.is_empty()).collect(), b.split(' ').filter(|w| !w.is_empty()).collect());
    Score { errors: distance(&a, &b), total: a.len() }
}
/// Spaces don't count: Persian compounds are written both ways.
pub fn cer(said: &str, heard: &str) -> Score {
    let f = |s| normalize(s).chars().filter(|c| *c != ' ').collect::<Vec<_>>();
    let (a, b) = (f(said), f(heard));
    Score { errors: distance(&a, &b), total: a.len() }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn counts_words_not_punctuation() {
        assert_eq!(wer("Hello, world!", "hello world"), Score { errors: 0, total: 2 });
        assert_eq!(wer("the cat sat", "the hat sat down"), Score { errors: 2, total: 3 });
        assert_eq!(wer("می‌خوام ۱۲ تا", "مي خوام 12 تا").errors, 0);
        assert_eq!(wer("", "x"), Score { errors: 1, total: 0 });
        assert_eq!(cer("کتاب‌ها", "کتابها").errors, 0);
        assert_eq!(cer("abc", "abd"), Score { errors: 1, total: 3 });
        assert_eq!(distance(b"kitten", b"sitting"), 3);
    }
}
