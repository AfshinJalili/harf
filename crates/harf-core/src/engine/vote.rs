//! Three recognizers heard the same thing. Each makes its own mistakes, so where two of them agree
//! on something else than the third, the two are mostly right.

use std::ops::Range;

/// A word as it's compared: letters and digits only, one form of each.
fn key(word: &str) -> String {
    crate::metrics::normalize(word).replace(' ', "")
}

/// Where `b` differs from `a`: the words of `a` that others stand for, and those words of `b`.
fn changes(a: &[String], b: &[String]) -> Vec<(Range<usize>, Range<usize>)> {
    // The cheapest way from one to the other; the last steps are looked at first.
    let w = b.len() + 1;
    let mut cost = vec![0u32; (a.len() + 1) * w];
    for i in 0..=a.len() {
        for j in 0..=b.len() {
            cost[i * w + j] = match (i, j) {
                (0, j) => j as u32,
                (i, 0) => i as u32,
                _ => {
                    let swap = cost[(i - 1) * w + j - 1] + u32::from(a[i - 1] != b[j - 1]);
                    swap.min(cost[(i - 1) * w + j] + 1).min(cost[i * w + j - 1] + 1)
                }
            };
        }
    }
    let (mut i, mut j) = (a.len(), b.len());
    let mut out: Vec<(Range<usize>, Range<usize>)> = Vec::new();
    while i > 0 || j > 0 {
        let here = cost[i * w + j];
        let (pi, pj) = if i > 0 && j > 0 && here == cost[(i - 1) * w + j - 1] + u32::from(a[i - 1] != b[j - 1]) {
            (i - 1, j - 1)
        } else if i > 0 && here == cost[(i - 1) * w + j] + 1 {
            (i - 1, j)
        } else {
            (i, j - 1)
        };
        if pi == i || pj == j || a[pi] != b[pj] {
            match out.last_mut() {
                // Side by side they're one change.
                Some((x, y)) if x.start == i && y.start == j => (x.start, y.start) = (pi, pj),
                _ => out.push((pi..i, pj..j)),
            }
        }
        (i, j) = (pi, pj);
    }
    out.reverse();
    out
}

fn latin(s: &str) -> bool {
    s.chars().any(|c| c.is_ascii_alphabetic())
}

/// Whether `new` is a good deal more than the few words it would stand for.
fn missing(words: usize, new: &str) -> bool {
    let n = new.split(' ').count();
    n >= 4 && n >= 4 * words
}
/// More than half the same.
fn alike(a: &str, b: &str) -> bool {
    let (a, b): (Vec<char>, Vec<char>) = (a.chars().collect(), b.chars().collect());
    crate::metrics::distance(&a, &b) * 2 < a.len().max(b.len())
}

/// `text`, with what both others wrote where they agree with each other and not with it.
pub fn vote(text: &str, second: &str, third: &str) -> String {
    if second.trim().is_empty() || third.trim().is_empty() {
        return text.into();
    }
    let words = |s: &str| s.split_whitespace().map(str::to_owned).collect::<Vec<_>>();
    let mut own = words(text);
    let keys = |w: &[String]| w.iter().map(|w| key(w)).collect::<Vec<_>>();
    let mine = keys(&own);
    let others = [words(second), words(third)].map(|w| {
        let k = keys(&w);
        changes(&mine, &k)
            .into_iter()
            .map(|(at, by)| (at, k[by.clone()].concat(), w[by].join(" ")))
            // Written together or apart isn't a difference in what was heard.
            .filter(|(at, k, _)| mine[at.clone()].concat() != *k)
            .collect::<Vec<_>>()
    });
    for (at, k, new) in others[0].iter().rev() {
        let old = own[at.clone()].join(" ");
        if missing(at.len(), new) {
            // A whole sentence it didn't write, mostly one in the other language. The two needn't agree
            // on every word of it.
            if others[1].iter().any(|(at2, k2, _)| at.start.abs_diff(at2.start) <= 2 && at.end.abs_diff(at2.end) <= 2 && alike(k, k2)) {
                own.splice(at.clone(), [new.clone()]);
            }
            continue;
        }
        if !others[1].iter().any(|(at2, k2, _)| at == at2 && k == k2) {
            continue;
        }
        // They write English words in Persian letters, and of English itself Gemini hears more.
        if latin(&old) || latin(new) {
            continue;
        }
        // The marks after it are the first one's.
        let marks: String = old.chars().rev().take_while(|c| !c.is_alphanumeric()).collect::<Vec<_>>().into_iter().rev().collect();
        let new = new.trim_end_matches(|c: char| !c.is_alphanumeric());
        own.splice(at.clone(), (!new.is_empty()).then(|| format!("{new}{marks}")));
    }
    own.join(" ")
}

#[cfg(test)]
mod tests {
    use super::vote;

    #[test]
    fn two_against_one() {
        assert_eq!(vote("هوا سرد شد.", "هوا زرد شد", "هوا زرد شد"), "هوا زرد شد.");
        assert_eq!(vote("هوا سرد شد", "هوا زرد شد", "هوا فرد شد"), "هوا سرد شد", "nobody agrees");
        assert_eq!(vote("هوای سرد، آمد", "هوای زرد آمد", "هوای زرد آمد"), "هوای زرد، آمد", "its marks stay");
        assert_eq!(vote("یک هوای سرد آمد", "یک سرد آمد", "یک سرد آمد."), "یک سرد آمد");
        assert_eq!(vote("یک سرد آمد", "یک هوای سرد آمد", "یک هوای سرد آمد"), "یک هوای سرد آمد");
        assert_eq!(vote("سلام", "سلام خوبی", "سلام خوبی"), "سلام خوبی");
        assert_eq!(vote("سلام خوبی", "", ""), "سلام خوبی", "they heard nothing at all");
        assert_eq!(vote("", "سلام", "سلام"), "سلام");
        assert_eq!(vote("the cat sat", "the hat sat", "the hat sat"), "the cat sat", "only for Persian");
    }

    #[test]
    fn a_sentence_left_out_comes_back() {
        let (big, small) =
            ("The main local beer is pleasant. تخفیف‌های گروهی هم هست", "the main local bear is pleasant تخفیفهای گروهی هم هست");
        assert_eq!(vote("تخفیف‌های گروهی هم هست.", big, small), "The main local beer is pleasant. تخفیف‌های گروهی هم هست.");
        assert_eq!(vote("تخفیف‌های گروهی هم هست.", big, "تخفیفهای گروهی هم هست"), "تخفیف‌های گروهی هم هست.", "only one heard it");
    }

    #[test]
    fn spelling_isnt_put_to_the_vote() {
        assert_eq!(vote("آن‌ها رفتند، سال ۱۹۶۳", "آنها رفتند سال 1963", "آنها رفتند سال 1963"), "آن‌ها رفتند، سال ۱۹۶۳");
        assert_eq!(
            vote("این React component رو ببین", "این ری اکت کامپوننت رو ببین", "این ری اکت کامپوننت رو ببین"),
            "این React component رو ببین"
        );
    }
}
