//! The big Persian model writes the way people speak: "دو هزار و ده", "می خواهم", "رییس".
//! This turns that into the way they write: "۲۰۱۰", "می‌خواهم", "رئیس".

const ZWNJ: char = '\u{200c}';

/// Numbers in digits, and one spelling for the words that have a hamza. Half-spaces are `tidy`'s.
pub fn written(text: &str) -> String {
    text.split('\n').map(|line| numbers(&hamza(line))).collect::<Vec<_>>().join("\n")
}

/// Words the model writes without their hamza. None of the left ones is a word of its own.
const HAMZA: &[(&str, &str)] = &[
    ("رییس", "رئیس"),
    ("ارایه", "ارائه"),
    ("مسایل", "مسائل"),
    ("جزییات", "جزئیات"),
    ("جزیی", "جزئی"),
    ("علایم", "علائم"),
    ("قایل", "قائل"),
    ("مسوول", "مسئول"),
    ("مسوولیت", "مسئولیت"),
    ("مسوولان", "مسئولان"),
    ("مسوولین", "مسئولین"),
    ("مطمین", "مطمئن"),
    ("اسراییل", "اسرائیل"),
    ("اسراییلی", "اسرائیلی"),
    ("سویدی", "سوئدی"),
    ("سوییس", "سوئیس"),
    ("سوییسی", "سوئیسی"),
    ("پروتیین", "پروتئین"),
    ("تیاتر", "تئاتر"),
    ("ژوییه", "ژوئیه"),
    ("ژوین", "ژوئن"),
    ("کاکایو", "کاکائو"),
    ("ناپلیون", "ناپلئون"),
    ("هیات", "هیئت"),
    ("امریکا", "آمریکا"),
    ("امریکایی", "آمریکایی"),
];

fn is_mark(c: char) -> bool {
    !c.is_alphanumeric() && c != ZWNJ
}

fn hamza(line: &str) -> String {
    line.split(' ')
        .map(|token| {
            let word = token.trim_matches(is_mark);
            // Endings hang on with a half-space: رییس‌جمهور.
            let (stem, rest) = word.find(ZWNJ).map_or((word, ""), |i| word.split_at(i));
            match HAMZA.iter().find(|(from, _)| *from == stem) {
                Some((_, to)) => token.replacen(word, &format!("{to}{rest}"), 1),
                None => token.to_owned(),
            }
        })
        .collect::<Vec<_>>()
        .join(" ")
}

/// Part of a spoken number.
#[derive(Clone, Copy, PartialEq, Debug)]
enum Part {
    /// 1 to 9.
    One(u64),
    /// 10 to 19.
    Teen(u64),
    /// 20, 30, … 90.
    Ten(u64),
    /// 100, 200, … 900.
    Hundred(u64),
    /// Thousand, million, …
    Times(u64),
}

fn part(word: &str) -> Option<Part> {
    use Part::{Hundred, One, Teen, Ten, Times};
    Some(match word {
        "یک" => One(1),
        "دو" => One(2),
        "سه" => One(3),
        "چهار" | "چار" => One(4),
        "پنج" => One(5),
        "شش" | "شیش" => One(6),
        "هفت" => One(7),
        "هشت" => One(8),
        "نه" => One(9),
        "ده" => Teen(10),
        "یازده" => Teen(11),
        "دوازده" => Teen(12),
        "سیزده" => Teen(13),
        "چهارده" | "چارده" => Teen(14),
        "پانزده" | "پونزده" => Teen(15),
        "شانزده" | "شونزده" => Teen(16),
        "هفده" | "هیفده" => Teen(17),
        "هجده" | "هیجده" | "هژده" => Teen(18),
        "نوزده" => Teen(19),
        "بیست" => Ten(20),
        "سی" => Ten(30),
        "چهل" => Ten(40),
        "پنجاه" => Ten(50),
        "شصت" => Ten(60),
        "هفتاد" => Ten(70),
        "هشتاد" => Ten(80),
        "نود" => Ten(90),
        "صد" | "یکصد" => Hundred(100),
        "دویست" => Hundred(200),
        "سیصد" => Hundred(300),
        "چهارصد" | "چارصد" => Hundred(400),
        "پانصد" | "پونصد" => Hundred(500),
        "ششصد" | "شیشصد" => Hundred(600),
        "هفتصد" => Hundred(700),
        "هشتصد" => Hundred(800),
        "نهصد" => Hundred(900),
        "هزار" => Times(1_000),
        "میلیون" => Times(MILLION),
        "میلیارد" => Times(BILLION),
        _ => return None,
    })
}
const MILLION: u64 = 1_000_000;
const BILLION: u64 = 1_000_000_000;

/// Letters of the Latin alphabet, as in بی بی سی: the سی there isn't thirty.
const LETTERS: &[&str] =
    &["ای", "بی", "سی", "دی", "اف", "جی", "اچ", "آی", "کی", "ال", "ام", "ان", "او", "پی", "آر", "اس", "تی", "یو", "وی", "ایکس"];
const MONTHS: &[&str] = &[
    "ژانویه",
    "فوریه",
    "مارس",
    "آوریل",
    "مه",
    "ژوئن",
    "ژوئیه",
    "جولای",
    "اوت",
    "آگوست",
    "سپتامبر",
    "اکتبر",
    "نوامبر",
    "دسامبر",
    "فروردین",
    "اردیبهشت",
    "خرداد",
    "تیر",
    "مرداد",
    "شهریور",
    "مهر",
    "آبان",
    "آذر",
    "دی",
    "بهمن",
    "اسفند",
];

/// A number that was said, from token `from` to before `to`.
struct Number {
    from: usize,
    to: usize,
    value: u64,
    /// Said last, "میلیون" stays a word. What it's worth and how it's called.
    unit: Option<(u64, &'static str)>,
    /// What hangs on the last word: "ساله" of "سیزده‌ساله".
    rest: String,
}

/// A word without the marks around it, and what hangs on it with a half-space.
fn split(token: &str) -> (&str, &str) {
    let word = token.trim_matches(is_mark);
    word.split_once(ZWNJ).unwrap_or((word, ""))
}

/// The longest number that starts at `from`.
fn number(tokens: &[&str], from: usize) -> Option<Number> {
    let (mut total, mut group) = (0, 0);
    // What the next part has to be below: in its group of three digits, and as a multiplier.
    let (mut below, mut times) = (1_000, u64::MAX);
    let mut best = None;
    let mut at = from;
    while let Some(token) = tokens.get(at) {
        let (stem, rest) = split(token);
        // A mark before a word ends what came before it.
        if at > from && token.starts_with(is_mark) {
            break;
        }
        match part(stem) {
            Some(Part::One(v)) if below >= 10 => (group, below) = (group + v, 1),
            Some(Part::Teen(v)) if below >= 100 => (group, below) = (group + v, 1),
            Some(Part::Ten(v)) if below >= 100 => (group, below) = (group + v, 10),
            Some(Part::Hundred(v)) if below >= 1_000 => (group, below) = (group + v, 100),
            Some(Part::Times(v)) if v < times && (group > 0 || at == from) => {
                total += group.max(1) * v;
                (group, below, times) = (0, 1_000, v);
            }
            _ => break,
        }
        at += 1;
        let unit = [(BILLION, "میلیارد"), (MILLION, "میلیون")].into_iter().find(|(v, name)| *name == stem && total == total / v * v);
        best = Some(Number { from, to: at, value: total + group, unit, rest: rest.into() });
        if token.ends_with(is_mark) || !rest.is_empty() {
            break;
        }
        // On with "و" and a smaller part, or with a multiplier right behind.
        let next = |i: usize| tokens.get(i).and_then(|t| part(split(t).0));
        if tokens.get(at) == Some(&"و") {
            if !matches!(next(at + 1), Some(p) if !matches!(p, Part::Times(_))) {
                break;
            }
            at += 1;
        } else if !matches!(next(at), Some(Part::Times(_))) {
            break;
        }
    }
    best
}

fn persian_digits(n: u64) -> String {
    let plain = n.to_string();
    let mut out = String::new();
    for (i, c) in plain.chars().enumerate() {
        // Years have four digits and no separator.
        if i > 0 && plain.len() > 4 && (plain.len() - i).is_multiple_of(3) {
            out.push('٬');
        }
        out.extend(char::from_u32('۰' as u32 + c as u32 - '0' as u32));
    }
    out
}

/// Units after which even a round "صد" or "هزار" is a measurement, not a figure of speech.
const UNITS: &[&str] = &[
    "فوت",
    "متر",
    "کیلومتر",
    "سانتی‌متر",
    "سانتیمتر",
    "میلی‌متر",
    "میلیمتر",
    "اینچ",
    "مایل",
    "گرم",
    "کیلوگرم",
    "کیلو",
    "تن",
    "لیتر",
    "درجه",
    "دلار",
    "یورو",
    "پوند",
    "تومان",
    "ریال",
];

/// The end of "بیست و یکم": an ordinal stays in words, all of it.
fn ordinal(token: &str) -> bool {
    let word = token.trim_matches(is_mark);
    ["مین", "می", "م"].iter().any(|e| word.strip_suffix(e).is_some_and(|w| part(w).is_some())) || matches!(word, "سوم" | "سومین" | "سومی")
}

/// Numbers above ten in digits; the small ones stay words, as people write them.
fn numbers(line: &str) -> String {
    let tokens: Vec<&str> = line.split(' ').filter(|t| !t.is_empty()).collect();
    let bare = |i: usize| tokens.get(i).map_or("", |t| t.trim_matches(is_mark));
    let mut found: Vec<Number> = Vec::new();
    let mut at = 0;
    while at < tokens.len() {
        let n = number(&tokens, at);
        at = n.as_ref().map_or(at + 1, |n| n.to);
        found.extend(n);
    }
    let digits: Vec<bool> = found
        .iter()
        .map(|n| {
            let (before, after) = (n.from.checked_sub(1).map_or("", bare), bare(n.to));
            if n.to == n.from + 1 {
                match split(tokens[n.from]).0 {
                    // A figure of speech as often as a number, except before a measurement unit.
                    "صد" | "هزار" if !UNITS.contains(&after) => return false,
                    "میلیون" | "میلیارد" => return false,
                    "سی" if LETTERS.contains(&before) || LETTERS.contains(&after) => return false,
                    _ => {}
                }
            }
            if after == "و" && ordinal(bare(n.to + 1)) {
                return false;
            }
            n.value / n.unit.map_or(1, |u| u.0) > 10 || (n.value <= 10 && MONTHS.contains(&after))
        })
        .collect();
    let mut out: Vec<String> = Vec::new();
    let mut at = 0;
    for (k, n) in found.iter().enumerate() {
        out.extend(tokens[at..n.from].iter().map(|t| (*t).to_owned()));
        at = n.to;
        // "ده تا پانزده": both the same way.
        let joined = |a: &Number, b: &Number| a.to + 1 == b.from && matches!(bare(a.to), "تا" | "الی" | "یا");
        let like_neighbour = n.value > 1
            && (k > 0 && digits[k - 1] && joined(&found[k - 1], n) || found.get(k + 1).is_some_and(|m| digits[k + 1] && joined(n, m)));
        if !(digits[k] || like_neighbour) {
            out.extend(tokens[n.from..n.to].iter().map(|t| (*t).to_owned()));
            continue;
        }
        let (first, last) = (tokens[n.from], tokens[n.to - 1]);
        let mut s = first[..first.len() - first.trim_start_matches(is_mark).len()].to_owned();
        match n.unit {
            Some((worth, name)) => s += &format!("{} {name}", persian_digits(n.value / worth)),
            None => s += &persian_digits(n.value),
        }
        if !n.rest.is_empty() {
            s.push(if n.unit.is_some() { ZWNJ } else { ' ' });
            s += &n.rest;
        }
        s += &last[last.trim_end_matches(is_mark).len()..];
        out.push(s);
    }
    out.extend(tokens[at..].iter().map(|t| (*t).to_owned()));
    out.join(" ")
}

#[cfg(test)]
mod tests {
    use super::written as w;

    #[test]
    fn numbers_as_people_write_them() {
        assert_eq!(w("در سال یک هزار و نهصد و هفتاد و نه."), "در سال ۱۹۷۹.");
        assert_eq!(w("هزار و سیصد و هشتاد و سه"), "۱۳۸۳");
        assert_eq!(w("(دو هزار و ده) نفر"), "(۲۰۱۰) نفر");
        assert_eq!(w("چهارصد هزار نفر"), "۴۰۰٬۰۰۰ نفر");
        assert_eq!(w("هفت هزار و پنجاه"), "۷۰۵۰");
        assert_eq!(w("چهل و پنج دقیقه، بیست تا"), "۴۵ دقیقه، ۲۰ تا");
        assert_eq!(w("یکصد و شانزده"), "۱۱۶");
        assert_eq!(w("سه میلیون و دویست هزار"), "۳٬۲۰۰٬۰۰۰");
        assert_eq!(w("چهل میلیون نفر و دو میلیون"), "۴۰ میلیون نفر و دو میلیون");
        assert_eq!(w("سیزده‌ساله"), "۱۳ ساله");
    }

    #[test]
    fn small_ones_stay_words() {
        for s in ["دو نفر", "نه، نمی‌خوام", "یک روز", "هزار بار گفتم", "صد درصد", "پنج یا شش روز", "یکی دو تا", "هزاران نفر"]
        {
            assert_eq!(w(s), s);
        }
        assert_eq!(w("ده تا پانزده نفر"), "۱۰ تا ۱۵ نفر");
        assert_eq!(w("شش ژوییه"), "۶ ژوئیه");
        assert_eq!(w("عرض صد فوت"), "عرض ۱۰۰ فوت");
    }

    #[test]
    fn what_only_looks_like_a_number_stays() {
        for s in ["بی بی سی", "قرن بیست و یکم", "مقام بیست و چهارمی", "سی و سومین", "قرن نوزدهم", "و", ""]
        {
            assert_eq!(w(s), s);
        }
        assert_eq!(w("بیست، سی و پنج"), "۲۰، ۳۵", "a comma ends a number");
        assert_eq!(w("هفتاد و نه هزار و نهصد و هزار"), "۷۹٬۹۰۰ و هزار");
        assert_eq!(w("پنجاه پنجاه"), "۵۰ ۵۰");
        assert_eq!(w("بیست و ده"), "۲۰ و ده");
    }

    #[test]
    fn hamza() {
        assert_eq!(w("رییس، مسایل و جزییات را ارایه داد."), "رئیس، مسائل و جزئیات را ارائه داد.");
        assert_eq!(w("رییس‌جمهور"), "رئیس‌جمهور");
        assert_eq!(w("وسایل"), "وسایل");
    }
}
