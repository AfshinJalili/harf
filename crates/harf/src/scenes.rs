//! Made-up states of the window, the pill and the panel, for tests and pictures. Nothing here
//! reads or changes anything on this computer.

use std::sync::Arc;

use harf_core::history::{Entry, Status};
use harf_core::settings::{AppRule, Mode, Settings, Theme, UiLang};
use harf_core::words::Word;
use rune::TextEdit;

use crate::dictation::{Doing, Failure, Nothing, Pill};
use crate::doctor::{Check, State};
use crate::insert::Landed;
use crate::platform::mic::Source;
use crate::ui::window::{Page, Step, Ui, blank};
use crate::ui::{Lang, panel, pill};

fn entries() -> Vec<Entry> {
    let now = harf_core::paths::now_ms();
    let min = 60_000u64;
    let e = |n: u64, ago: u64, app: &str, secs: f32, engine: &str, text: &str| Entry {
        id: format!("{n}-1"),
        at: now.saturating_sub(ago),
        secs,
        status: Status::Pasted,
        text: text.into(),
        engine: engine.into(),
        app: app.into(),
        took: 240,
        ..Default::default()
    };
    vec![
        e(1, min, "com.mitchellh.ghostty", 6.0, "local", "Rename useSession to useAuth and run the tests again."),
        Entry {
            heard: "سلام اِ فردا ساعت ۵ می تونی بیای جلسه رو با هم مرور کنیم".into(),
            ..e(2, 9 * min, "org.telegram.desktop", 5.0, "local", "سلام، فردا ساعت ۵ می‌تونی بیای جلسه رو با هم مرور کنیم؟")
        },
        e(3, 24 * min, "zen", 11.0, "online", "این component رو تو فایل src/ui/panel.rs بذار و یه test هم براش بنویس."),
        Entry {
            status: Status::Failed,
            text: String::new(),
            error: "network: timed out".into(),
            audio: true,
            ..e(4, 65 * min, "obsidian", 14.0, "online", "")
        },
        e(
            5,
            26 * 60 * min,
            "thunderbird",
            19.0,
            "local",
            "Thanks for the quick reply. I'll send the revised plan on Monday, with the numbers for the second phase and a short list of open questions.",
        ),
        e(6, 27 * 60 * min, "org.telegram.desktop", 4.0, "local", "دارم میام، ده دقیقه دیگه اونجام."),
    ]
}

fn filled() -> Ui {
    let mut s = blank();
    s.settings.languages = vec!["fa".into(), "en".into()];
    s.settings.theme = Theme::Dark;
    s.settings.ui_language = UiLang::En;
    s.installed = vec!["en-fa", "voice", "languages"];
    s.history = Arc::new(entries());
    let now = harf_core::paths::now_ms();
    for (i, n) in [420, 0, 610, 380, 910, 240, 150, 730, 860, 540, 1020, 660, 310, 780].iter().enumerate() {
        if *n > 0 {
            let day = harf_core::stats::day(now - (13 - i as u64) * 86_400_000);
            s.stats.days.insert(day, harf_core::stats::Day { dictations: n / 22, words: *n, secs: *n as f32 * 60.0 / 142.0 });
        }
    }
    s.words = [("Hyprland", ""), ("kubectl", "cube control, کیوب کنترل"), ("Quickshell", ""), ("PostgreSQL", "post gress"), ("Afra", "")]
        .map(|(w, h)| Word { written: w.into(), heard: h.split(", ").filter(|h| !h.is_empty()).map(str::to_owned).collect() })
        .to_vec();
    s.sources = vec![
        Source { name: "a".into(), label: "Built-in Audio".into(), default: true },
        Source { name: "b".into(), label: "Yeti Nano".into(), default: false },
    ];
    let ok = |id, en, fa, what: &str| Check { id, name: (en, fa), state: State::Good, what: what.into() };
    s.checks = Some(vec![
        ok("desktop", "Desktop", "میزکار", "Hyprland"),
        ok("microphone", "Microphone", "میکروفون", "Built-in Audio"),
        ok("shortcut", "Shortcut", "کلید میان‌بر", "Right Ctrl"),
        ok("model", "Speech model", "مدل گفتار", "en-fa"),
    ]);
    s
}

fn at(s: &mut Ui, page: Page) {
    *s = filled();
    s.page = page;
}
fn persian(s: &mut Ui) {
    s.settings.ui_language = UiLang::Fa;
    s.l = Lang::Fa;
}
fn step(s: &mut Ui, step: Step) {
    *s = filled();
    s.settings.set_up = false;
    s.installed.clear();
    s.step = step;
}

pub const ALL: &[(&str, fn(&mut Ui))] = &[
    ("home", |s| at(s, Page::Home)),
    ("home-light", |s| {
        at(s, Page::Home);
        s.settings.theme = Theme::Light
    }),
    ("home-fa", |s| {
        at(s, Page::Home);
        persian(s)
    }),
    ("home-recording", |s| {
        at(s, Page::Home);
        s.doing = Doing::Recording;
        s.meter.level(0.7, 0.4)
    }),
    ("home-new", |s| {
        *s = blank();
        s.settings.theme = Theme::Dark;
        s.settings.ui_language = UiLang::En
    }),
    ("history", |s| at(s, Page::History)),
    ("history-fa", |s| {
        at(s, Page::History);
        persian(s)
    }),
    ("history-open", |s| {
        at(s, Page::History);
        s.open_entry = Some("2-1".into())
    }),
    ("history-empty", |s| {
        at(s, Page::History);
        s.history = Arc::default()
    }),
    ("history-clear", |s| {
        at(s, Page::History);
        s.sure_clear = true
    }),
    ("words", |s| at(s, Page::Words)),
    ("words-empty", |s| {
        at(s, Page::Words);
        s.words.clear();
        s.word_error = Some("empty")
    }),
    ("speech", |s| at(s, Page::Speech)),
    ("speech-light", |s| {
        at(s, Page::Speech);
        s.settings.theme = Theme::Light
    }),
    ("speech-fa", |s| {
        at(s, Page::Speech);
        persian(s)
    }),
    ("speech-missing", |s| {
        at(s, Page::Speech);
        s.installed.clear()
    }),
    ("speech-download", |s| {
        at(s, Page::Speech);
        s.installed.clear();
        s.downloads.insert("en-fa", crate::ui::window::Download { bytes: 17_300_000, trouble: None, stop: Arc::default() });
    }),
    ("speech-online", |s| {
        at(s, Page::Speech);
        s.settings.mode = Mode::Online
    }),
    ("speech-key", |s| {
        at(s, Page::Speech);
        s.settings.mode = Mode::Online;
        s.has_key = true
    }),
    ("text", |s| {
        at(s, Page::Text);
        s.settings.apps = vec![AppRule { app: "com.mitchellh.ghostty".into(), mode: Some(Mode::Online), ..Default::default() }]
    }),
    ("text-fa", |s| {
        at(s, Page::Text);
        persian(s)
    }),
    ("keys", |s| at(s, Page::Keys)),
    ("keys-fa", |s| {
        at(s, Page::Keys);
        persian(s)
    }),
    ("keys-recording", |s| {
        at(s, Page::Keys);
        s.settings.shortcut = "F9".into();
        s.recorder = Some(crate::ui::window::Recorder::Dictate);
        s.recorder_error = Some(crate::platform::shortcuts::Bad::Bare)
    }),
    ("keys-conflict", |s| {
        at(s, Page::Keys);
        s.settings.shortcut = "Super+D".into();
        s.shortcuts.conflict = Some("Launcher".into())
    }),
    ("general", |s| at(s, Page::General)),
    ("general-fa", |s| {
        at(s, Page::General);
        persian(s)
    }),
    ("about", |s| at(s, Page::About)),
    ("setup-1", |s| step(s, Step::Welcome)),
    ("setup-2", |s| step(s, Step::Engine)),
    ("setup-3", |s| {
        step(s, Step::Microphone);
        s.meter.level(0.8, 0.3);
        s.mic_heard = true
    }),
    ("setup-4", |s| step(s, Step::Keys)),
    ("setup-5", |s| step(s, Step::Done)),
    ("setup-1-fa", |s| {
        step(s, Step::Welcome);
        persian(s)
    }),
    ("setup-2-fa", |s| {
        step(s, Step::Engine);
        persian(s)
    }),
    ("trial", |s| {
        at(s, Page::Home);
        s.trial = TextEdit::new("It's written as fast as I can say it.\nبه همین راحتی، حتی وقتی وسط حرف زبان عوض می‌شه.");
    }),
];

fn pill_state(p: Pill, text: &str, tail: &str) -> pill::State {
    let mut s = pill::state(Arc::new(Settings { ui_language: UiLang::En, ..Default::default() }));
    (s.pill, s.text, s.tail, s.shown) = (p, text.into(), tail.into(), true);
    s
}

/// `harf --snap out.png --scene history`, and `--window pill:<name>` or `--window panel` for the
/// small ones.
pub fn run() {
    let arg = |f: &str| std::env::args().skip_while(|a| a != f).nth(1);
    let which = arg("--window").unwrap_or_default();
    let rest = || {
        let mut out: Vec<String> = Vec::new();
        let mut args = std::env::args().skip(1);
        while let Some(a) = args.next() {
            if a == "--window" {
                args.next();
            } else {
                out.push(a)
            }
        }
        out
    };
    if let Some(name) = which.strip_prefix("pill:") {
        let listening = Pill::Listening { online: false, latched: false };
        let s = match name {
            "listening" => pill_state(listening, "", ""),
            "words" => pill_state(listening, "Rename useSession to useAuth", "and run the"),
            "persian" => pill_state(listening, "سلام فردا ساعت ۵ می‌تونی بیای جلسه رو با هم", "مرور کنیم"),
            "writing" => pill_state(Pill::Transcribing, "", ""),
            "cleaning" => pill_state(Pill::CleaningUp, "Rename useSession to useAuth and run the tests", "again"),
            "done" => pill_state(Pill::Done { landed: Landed::Pasted, words: 9 }, "", ""),
            "copied" => pill_state(Pill::Done { landed: Landed::Copied, words: 9 }, "", ""),
            "silence" => pill_state(Pill::Nothing(Nothing::Silence), "", ""),
            _ => pill_state(Pill::Failed(Failure::Network, true), "", ""),
        };
        if matches!(s.pill, Pill::Listening { .. }) {
            s.bars.level(0.75, 0.35)
        } else {
            s.bars.ripple(0.4)
        }
        let mut app = rune::App::new(rune::AppSpec {
            fonts: crate::ui::FONTS,
            families: crate::ui::FAMILIES,
            ..rune::AppSpec::new("pill", (640.0, 110.0), || unreachable!(), pill::view)
        })
        .window_options(rune::WindowOptions::default().transparent(true))
        .args(rest());
        let mut once = Some(s);
        app = app.init(move || once.take().expect("made once"));
        return app.run();
    }
    if which.starts_with("panel") {
        let fa = which.ends_with("fa");
        let app = rune::App::new(rune::AppSpec {
            fonts: crate::ui::FONTS,
            families: crate::ui::FAMILIES,
            ..rune::AppSpec::new("panel", (376.0, 560.0), panel::blank, panel::view)
        })
        .window_options(rune::WindowOptions::default().transparent(true))
        .args(rest());
        return app
            .init(move || {
                let mut s = panel::blank();
                (s.open, s.history, s.copied) = (true, Arc::new(entries()), Some("1-1".into()));
                s.settings.theme = Theme::Dark;
                s.settings.ui_language = if fa { UiLang::Fa } else { UiLang::En };
                s
            })
            .run();
    }
    rune::App::new(crate::app::spec(filled)).run();
}
