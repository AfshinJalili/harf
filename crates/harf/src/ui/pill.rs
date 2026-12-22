//! The pill: a small capsule above everything while you talk. It takes no clicks and no keys.

use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant};

use harf_core::settings::{PillPlace, Settings};
use rune::{
    Align, Cx, El, OverlayHandle, OverlayInput, OverlayOptions, OverlayPlacement, OverlaySpec, ScreenEdge, col, el, icon, row, text,
};

use super::mark::{Bars, meter};
use super::{FIRUZEH, Lang, hex, icons, kit};
use crate::dictation::{Failure, Nothing, Pill};
use crate::insert::Landed;

/// Room for the widest pill and its shadow.
const SIZE: (f32, f32) = (640.0, 110.0);
const HEIGHT: f32 = 46.0;

pub struct State {
    pub pill: Pill,
    pub text: String,
    pub tail: String,
    pub fell_back: bool,
    pub bars: Bars,
    pub settings: Arc<Settings>,
    /// Shows the last pill while it fades away.
    pub shown: bool,
}

pub fn state(settings: Arc<Settings>) -> State {
    State { pill: Pill::Hidden, text: String::new(), tail: String::new(), fell_back: false, bars: Bars::new(24.0), settings, shown: false }
}

fn placement(s: &Settings) -> OverlayPlacement {
    let edge = if s.pill_place == PillPlace::Top { ScreenEdge::Top } else { ScreenEdge::Bottom };
    OverlayPlacement::Edge { edge, margin: 28.0, align: Align::Center, inset: 0.0 }
}

pub fn overlay(s: &Settings) -> OverlaySpec<State> {
    OverlaySpec::new("harf-pill", SIZE, view).options(OverlayOptions {
        placement: Some(placement(s)),
        input: OverlayInput::None,
        prewarm: true,
        ..OverlayOptions::default()
    })
}

/// How long a pill stays once there's nothing more to come.
fn stays(p: &Pill) -> Option<Duration> {
    Some(Duration::from_millis(match p {
        Pill::Hidden => 0,
        Pill::Listening { .. } | Pill::Transcribing | Pill::CleaningUp => return None,
        Pill::Done { landed: Landed::Pasted, .. } => 900,
        Pill::Done { landed: Landed::Copied, .. } => 3200,
        Pill::Nothing(Nothing::Cancelled) => 700,
        Pill::Nothing(_) => 1600,
        Pill::Failed(..) => 4200,
    }))
}

/// Drives the overlay from the dictation's news.
#[derive(Clone)]
pub struct Handle {
    overlay: OverlayHandle<State>,
    bars: Bars,
    /// Counts the pills, so an old one's timer doesn't hide a new one.
    turn: Arc<AtomicU64>,
    since: Instant,
}
impl Handle {
    pub fn new(overlay: OverlayHandle<State>, bars: Bars) -> Self {
        Self { overlay, bars, turn: Arc::default(), since: Instant::now() }
    }
    pub fn level(&self, level: f32) {
        self.bars.level(level, self.since.elapsed().as_secs_f32());
    }
    pub fn words(&self, text: String, tail: String) {
        self.overlay.update(|s, _| (s.text, s.tail) = (text, tail));
    }
    pub fn fell_back(&self) {
        self.overlay.update(|s, _| s.fell_back = true);
    }
    pub fn settings(&self, new: Arc<Settings>) {
        self.overlay.set_placement(Some(placement(&new)));
        self.overlay.update(|s, _| s.settings = new);
    }
    pub fn show(&self, pill: Pill) {
        let turn = self.turn.fetch_add(1, Ordering::Relaxed) + 1;
        let mine = {
            let t = self.turn.clone();
            move || t.load(Ordering::Relaxed) == turn
        };
        let (bars, overlay, since) = (self.bars.clone(), self.overlay.clone(), self.since);
        match &pill {
            Pill::Listening { .. } => bars.level(0.0, 0.0),
            Pill::Transcribing | Pill::CleaningUp => {
                let mine = mine.clone();
                std::thread::spawn(move || {
                    while mine() {
                        bars.ripple(since.elapsed().as_secs_f32());
                        std::thread::sleep(Duration::from_millis(33));
                    }
                });
            }
            _ => bars.rest(),
        }
        let stay = stays(&pill);
        let fresh = matches!(pill, Pill::Listening { latched: false, .. });
        self.overlay.update(move |s, _| {
            if !s.settings.pill {
                return;
            }
            if fresh {
                (s.text, s.tail, s.fell_back) = (String::new(), String::new(), false);
            }
            s.shown = pill != Pill::Hidden;
            if s.shown {
                s.pill = pill;
            }
        });
        self.overlay.show();
        let Some(stay) = stay else { return };
        std::thread::spawn(move || {
            std::thread::sleep(stay);
            if mine() {
                overlay.update(|s, _| s.shown = false);
            }
            // After it has faded, the surface goes too.
            std::thread::sleep(Duration::from_millis(400));
            if mine() {
                overlay.hide();
            }
        });
    }
}

/// `kept`: it's in the history.
fn failure(l: Lang, f: Failure, kept: bool) -> String {
    let what = match f {
        Failure::NoModel => {
            l.t("The speech model isn't here yet. Open Harf to get it.", "مدل گفتار هنوز نیست. حرف را باز کن و دریافتش کن.")
        }
        Failure::NoKey => l.t("Gemini needs your API key. Open Harf to add it.", "Gemini کلید API لازم دارد. حرف را باز کن و اضافه‌اش کن."),
        Failure::BadKey => l.t("Gemini refused the API key.", "Gemini کلید API را نپذیرفت."),
        Failure::Quota => l.t("The API key's quota is used up.", "سهمیه‌ی کلید تمام شده."),
        Failure::Network => l.t("Gemini can't be reached.", "Gemini در دسترس نیست."),
        Failure::NoMicrophone => l.t("The microphone can't be opened.", "میکروفون باز نمی‌شود."),
        Failure::CantCopy => l.t("Couldn't paste it.", "نشد بچسبانم."),
        Failure::Other => l.t("That didn't work.", "نشد."),
    };
    let where_ = match f {
        _ if !kept => "",
        Failure::CantCopy => l.t(" It's in History.", " در تاریخچه هست."),
        _ => l.t(" The recording is in History.", " صدا در تاریخچه است."),
    };
    format!("{what}{where_}")
}

pub fn view(s: &State, _: &mut Cx<State>) -> El {
    let l = Lang::of(&s.settings);
    // Dark on every desktop: it floats over other apps' windows.
    let k = &kit(&Settings { theme: harf_core::settings::Theme::Dark, ..(*s.settings).clone() }, true);
    let (paper, soft, voice) = (hex(0xF6_F3EC), hex(0xA9_AFB6), if s.settings.omarchy_accent { k.c.bg_accent } else { hex(FIRUZEH) });
    let say = |t: String, ink| text(t).key("say").font(k.ty.body_medium).color(ink);
    let lead: El;
    let mut body: Option<El> = None;
    let working = matches!(s.pill, Pill::Listening { .. } | Pill::Transcribing | Pill::CleaningUp);
    if working {
        lead = meter(&s.bars, paper, voice);
        let live = harf_core_join(&s.text, &s.tail);
        body = if s.settings.live_words && !live.is_empty() {
            // One line that keeps its newest words in sight.
            let recent = recent(&live, 58);
            Some(
                text(recent.clone())
                    .key("live")
                    .font(k.ty.body)
                    .color(if matches!(s.pill, Pill::Listening { .. }) { paper } else { soft })
                    .dir_by_paragraph()
                    .max_w(430.0),
            )
        } else {
            match s.pill {
                Pill::Listening { latched: true, .. } => {
                    Some(say(l.t("Listening. Press again to finish.", "می‌شنوم. برای پایان دوباره بزن.").into(), soft))
                }
                Pill::Listening { .. } => Some(say(l.t("Listening", "می‌شنوم").into(), soft)),
                _ => Some(say(l.t("Writing", "می‌نویسم").into(), soft)),
            }
        };
        if s.pill == Pill::CleaningUp {
            body = body.map(|b| row().key("cleaning").gap(10.0).center_y().child(b).child(icon(&icons::SPARKLES, 15.0).color(voice)));
        }
    } else {
        let (glyph, ink, words): (&'static rune::Icon, _, String) = match &s.pill {
            Pill::Done { landed: Landed::Pasted, words } => {
                (&icons::CHECK, voice, if *words == 1 { l.t("1 word", "۱ کلمه").into() } else { l.with("{} words", "{} کلمه", words) })
            }
            Pill::Done { landed: Landed::Copied, .. } if s.settings.insert == harf_core::settings::Insert::Clipboard => {
                (&icons::COPY, voice, l.t("Copied", "کپی شد").into())
            }
            Pill::Done { .. } => (&icons::COPY, voice, l.t("Copied. Press Ctrl+V to paste it.", "کپی شد. برای چسباندن Ctrl+V بزن.").into()),
            Pill::Nothing(Nothing::Cancelled) => (&icons::CLOSE, soft, l.t("Cancelled", "لغو شد").into()),
            Pill::Nothing(Nothing::TooShort) => {
                (&icons::MIC, soft, l.t("Too short. Hold the key while you talk.", "خیلی کوتاه بود. موقع حرف زدن کلید را نگه دار.").into())
            }
            Pill::Nothing(Nothing::Silence) => (&icons::MIC, soft, l.t("Didn't hear anything", "چیزی نشنیدم").into()),
            Pill::Failed(f, kept) => (&icons::ALERT, hex(0xF2_8B7D), failure(l, *f, *kept)),
            _ => (&icons::CHECK, soft, String::new()),
        };
        lead = icon(glyph, 18.0).color(ink);
        if !words.is_empty() {
            body = Some(say(words, paper));
        }
    }
    let mut pill = row()
        .key("pill")
        .h(HEIGHT)
        .px(18.0)
        .gap(13.0)
        .center_y()
        .radius(HEIGHT / 2.0)
        .fill(hex(0x14_191F).alpha(0.96))
        .border(1.0, rune::Color::WHITE.alpha(0.13))
        .shadow(6.0, 22.0, rune::Color::BLACK.alpha(0.38))
        .motion(rune::tok::motion::SNAPPY)
        .child(lead);
    if let Some(b) = body {
        // New words come in while the pill is still growing: they show as the room for them does.
        pill = pill.child(row().key("body").center_y().motion(rune::tok::motion::SNAPPY).clip_x().child(b));
    }
    if s.fell_back && working {
        pill = pill.child(icon(&icons::LAPTOP, 15.0).key("here").color(soft));
    }
    let up = if s.settings.pill_place == PillPlace::Top { -10.0 } else { 10.0 };
    let frame = col().w_full().h_full().items_center().justify_center().dir(l.dir());
    if s.shown { frame.child(pill.transition(crate::ui::rise(up))) } else { frame.child(el().key("none")) }
}

fn harf_core_join(a: &str, b: &str) -> String {
    match (a.trim(), b.trim()) {
        ("", x) | (x, "") => x.into(),
        (a, b) => format!("{a} {b}"),
    }
}

/// The end of a text, from a whole word on.
fn recent(t: &str, most: usize) -> String {
    let t = t.split_whitespace().collect::<Vec<_>>().join(" ");
    let n = t.chars().count();
    if n <= most {
        return t;
    }
    let end: String = t.chars().skip(n - most).collect();
    format!("…{}", end.split_once(' ').map_or(end.as_str(), |(_, rest)| rest))
}

#[cfg(test)]
mod tests {
    #[test]
    fn keeps_the_newest_whole_words() {
        assert_eq!(super::recent("short", 10), "short");
        assert_eq!(super::recent("one two three four", 11), "…three four");
        assert_eq!(super::recent("یک دو سه چهار", 9), "…سه چهار");
    }
}
