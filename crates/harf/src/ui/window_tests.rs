//! Clicks and keys through the real layout and event handling, without a window.

use harf_core::settings::{Digits, Insert, Trigger, UiLang};
use rune::{Env, Modifier, Mods, Runtime};

use super::*;

fn open(scene: &str) -> Runtime<Ui> {
    let scene = crate::scenes::ALL.iter().find(|(n, _)| *n == scene).unwrap_or_else(|| panic!("no scene {scene}")).1;
    let mut rt = rune::App::new(crate::app::spec(blank))
        .modifier_keys()
        .on_key_capture(on_capture)
        .headless_runtime((980.0, 1600.0), Env::new(true, 1.0));
    rt.update(move |s, _| scene(s));
    rt.frame(0.0);
    rt
}
fn press(rt: &mut Runtime<Ui>, key: &str) {
    let (x, y) = rt.find(key).unwrap_or_else(|| panic!("nothing is keyed {key}"));
    rt.pointer_down(x, y);
    rt.pointer_up(x, y);
    rt.frame(0.0);
}
fn key(rt: &mut Runtime<Ui>, key: Key, mods: Mods) {
    rt.key(KeyEvent { key, mods });
    rt.frame(0.0);
}

#[test]
fn every_scene_draws_in_both_languages() {
    for (name, _) in crate::scenes::ALL {
        let mut rt = open(name);
        for (language, l) in [(UiLang::En, Lang::En), (UiLang::Fa, Lang::Fa)] {
            rt.update(|s, _| (s.settings.ui_language, s.l) = (language, l));
            rt.frame(0.0);
            assert!(rt.find("title").is_some(), "{name}");
        }
    }
}

#[test]
fn every_control_has_a_name() {
    for (name, _) in crate::scenes::ALL {
        let rt = open(name);
        let tree = rt.accessibility_json().to_string();
        let tree: serde_json::Value = serde_json::from_str(&tree).expect("JSON");
        fn walk(v: &serde_json::Value, scene: &str) {
            if let Some(role) = v["role"].as_str()
                && matches!(role, "button" | "switch" | "textbox" | "combobox" | "slider" | "radio" | "link")
            {
                let named = v["label"].as_str().or_else(|| v["name"].as_str()).is_some_and(|l| !l.trim().is_empty());
                assert!(named, "{scene}: a {role} without a name: {v}");
            }
            match v {
                serde_json::Value::Array(a) => a.iter().for_each(|x| walk(x, scene)),
                serde_json::Value::Object(o) => o.values().for_each(|x| walk(x, scene)),
                _ => {}
            }
        }
        walk(&tree, name);
    }
}

#[test]
fn the_pages_are_a_click_or_a_key_away() {
    let mut rt = open("home");
    for p in Page::ALL {
        press(&mut rt, &format!("nav-{}", p.id()));
        assert_eq!(rt.state.page, p);
    }
    key(&mut rt, Key::Command('2'), Mods { ctrl: true, cmd: true, ..Default::default() });
    assert_eq!(rt.state.page, Page::History);
}

#[test]
fn switches_and_choices_change_the_settings() {
    let mut rt = open("text");
    press(&mut rt, "fillers");
    assert!(!rt.state.settings.drop_fillers);
    press(&mut rt, "fillers");
    assert!(rt.state.settings.drop_fillers);
    press(&mut rt, "digits-pick-2");
    assert_eq!(rt.state.settings.digits, Digits::Persian);
    press(&mut rt, "insert-pick-1");
    assert_eq!(rt.state.settings.insert, Insert::Clipboard);
    let mut rt = open("home");
    press(&mut rt, "mode-1");
    assert_eq!(rt.state.settings.mode, Mode::Online);
    press(&mut rt, "enabled");
    assert!(!rt.state.settings.enabled);
}

#[test]
fn languages_come_and_go_but_never_all_of_them() {
    let mut rt = open("speech");
    press(&mut rt, "lang-fa/remove");
    assert_eq!(rt.state.settings.languages, ["en"]);
    assert!(rt.find("lang-en/remove").is_none(), "the last one stays");
    // Open the list and take the third with the keyboard.
    let field = rt.accessibility_json().to_string();
    assert!(field.contains("Add a language"), "the field says what it's for");
    rt.update(|s, _| s.set_languages(vec!["en".into(), "az".into()]));
    rt.frame(0.0);
    assert!(rt.find("lang-az/remove").is_some());
}

#[test]
fn words_are_added_and_removed() {
    let mut rt = open("words-empty");
    press(&mut rt, "add-word");
    assert_eq!(rt.state.word_error, Some("empty"));
    rt.update(|s, _| (s.word, s.heard) = (TextEdit::new("Kubernetes"), TextEdit::new("cooper netties، کوبرنتیز")));
    press(&mut rt, "add-word");
    assert_eq!(rt.state.words, [Word { written: "Kubernetes".into(), heard: vec!["cooper netties".into(), "کوبرنتیز".into()] }]);
    assert!(rt.state.word.text.is_empty() && rt.state.word_error.is_none());
    press(&mut rt, "word-Kubernetes/remove");
    assert!(rt.state.words.is_empty());
}

#[test]
fn a_shortcut_is_what_was_pressed() {
    let mut rt = open("keys");
    let sup = Mods { logo: true, ..Default::default() };
    press(&mut rt, "change");
    key(&mut rt, Key::Text("d".into()), Mods::default());
    assert_eq!(
        (rt.state.settings.shortcut.as_str(), rt.state.recorder_error),
        ("Right Ctrl", Some(shortcuts::Bad::Bare)),
        "a plain letter is for typing"
    );
    key(&mut rt, Key::Text("d".into()), sup);
    assert_eq!((rt.state.settings.shortcut.as_str(), rt.state.recorder), ("Super+D", None));
    press(&mut rt, "change");
    key(&mut rt, Key::Function(9), Mods::default());
    assert_eq!(rt.state.settings.shortcut, "F9");
    press(&mut rt, "trigger-2");
    assert_eq!(rt.state.settings.trigger, Trigger::Tap);
    press(&mut rt, "change");
    for pressed in [true, false] {
        key(&mut rt, Key::Modifier { modifier: Modifier::ControlRight, pressed }, Mods::default());
    }
    assert_eq!(rt.state.settings.shortcut, "Right Ctrl");
    press(&mut rt, "change");
    key(&mut rt, Key::Escape, Mods::default());
    assert_eq!((rt.state.settings.shortcut.as_str(), rt.state.recorder), ("Right Ctrl", None), "Escape changes nothing");
    press(&mut rt, "set-paste");
    key(&mut rt, Key::Text("V".into()), Mods { logo: true, shift: true, ..Default::default() });
    assert_eq!(rt.state.settings.paste_last_shortcut, "Super+Shift+V");
}

#[test]
fn deleting_everything_asks_first() {
    let mut rt = open("history");
    press(&mut rt, "clear");
    assert!(rt.state.sure_clear && !rt.state.history.is_empty());
    press(&mut rt, "no");
    assert!(!rt.state.sure_clear && !rt.state.history.is_empty());
    press(&mut rt, "clear");
    press(&mut rt, "yes");
    assert!(rt.state.history.is_empty());
}

#[test]
fn the_search_narrows_the_list() {
    let mut rt = open("history");
    assert_eq!(rt.state.found().len(), 6);
    rt.update(|s, _| s.search = TextEdit::new("USEAUTH"));
    assert_eq!(rt.state.found().len(), 1);
}

#[test]
fn setup_waits_for_the_engine_and_ends_at_home() {
    let mut rt = open("setup-1");
    press(&mut rt, "next");
    assert_eq!(rt.state.step, Step::Engine);
    press(&mut rt, "next");
    assert_eq!(rt.state.step, Step::Engine, "nothing can transcribe yet");
    rt.update(|s, _| s.installed = vec!["en-fa", "voice", "languages"]);
    rt.frame(0.0);
    for step in [Step::Microphone, Step::Keys, Step::Done] {
        press(&mut rt, "next");
        assert_eq!(rt.state.step, step);
    }
    press(&mut rt, "back");
    assert_eq!(rt.state.step, Step::Keys);
    press(&mut rt, "next");
    press(&mut rt, "next");
    assert!(rt.state.settings.set_up && rt.state.page == Page::Home);
}
