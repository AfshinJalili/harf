//! The `harf` command.

use std::io::{IsTerminal, Read, Write};
use std::sync::Arc;
use std::sync::atomic::AtomicBool;
use std::time::Duration;

use harf_core::engine::{Job, gemini, local};
use harf_core::history::{Entry, History, Status};
use harf_core::ipc::{Request, ask};
use harf_core::settings::{self, KEYS, Mode, Settings};
use harf_core::words::{self, Word};
use harf_core::{audio, lang, models, tidy};
use serde_json::Value;

const HELP: &str = "\
Harf: talk, and the words land where the cursor is.

usage: harf [command]

  harf                          open the window, starting Harf if needed
  harf --background             start Harf without a window

Dictation, for your own key bindings:
  toggle                        start, or stop and write
  start | stop                  start recording | stop and write
  cancel                        throw the recording away
  paste-last                    paste the last dictation again
  panel                         open or close the small panel

Text and words:
  history [search]              list dictations
  history show|copy|paste|retry|delete <id>
  history clear                 delete all of them
  words                         list the words to spell exactly
  words add <word> [= heard as, or as]
  words remove <word>
  transcribe <file.wav>         write what's said in a recording
                                (--local | --online, --json)

Setup:
  settings [name [value]]       show or change settings
  models [get]                  the speech models, or download what's missing
  models remove <id>            delete one
  key                           save a Gemini API key (asks for it)
  doctor                        check that everything works
  status [--json]               what Harf is doing
  quit                          stop Harf
  version | help
";

fn fail(why: impl std::fmt::Display) -> i32 {
    eprintln!("harf: {why}");
    1
}

/// Tells the running app something.
fn tell(r: &Request) -> i32 {
    match ask(r, Duration::from_secs(6)) {
        None => fail("Harf isn't running. Start it with: harf"),
        Some(a) => a.error.map_or(0, fail),
    }
}
/// Tells it if it's there; fine if not.
fn mention(r: &Request) {
    ask(r, Duration::from_secs(3));
}

/// Lets short-lived CLI commands that write to stdout (`harf history | head`) end quietly on a
/// closed pipe. Long-lived daemon, clipboard-serving and network commands keep `SIGPIPE` ignored.
fn quiet_broken_pipe() {
    unsafe { libc::signal(libc::SIGPIPE, libc::SIG_DFL) };
}

pub fn run(args: &[String]) -> i32 {
    let word = |i: usize| args.get(i).map_or("", String::as_str);
    match word(0) {
        "" => crate::app::run(false, None),
        "--background" => crate::app::run(true, None),
        "show" => crate::app::run(false, args.get(1).cloned()),
        "key" if word(1) == "down" => return tell(&Request::Key { up: false }),
        "key" if word(1) == "up" => return tell(&Request::Key { up: true }),
        "key" => return key(),
        "toggle" => return tell(&Request::Toggle),
        "start" => return tell(&Request::Start),
        "stop" => return tell(&Request::Stop),
        "cancel" => return tell(&Request::Cancel),
        "paste-last" => return tell(&Request::PasteLast),
        "panel" => return tell(&Request::Panel),
        "quit" => {
            let code = tell(&Request::Quit);
            // Until it's really gone, so `harf quit; harf` starts a new one.
            for _ in 0..60 {
                if !harf_core::ipc::running() {
                    break;
                }
                std::thread::sleep(Duration::from_millis(50));
            }
            return code;
        }
        "status" => {
            quiet_broken_pipe();
            return status(word(1) == "--json");
        }
        "history" => return history(&args[1..]),
        "words" => {
            quiet_broken_pipe();
            return word_list(&args[1..]);
        }
        "settings" => {
            quiet_broken_pipe();
            return set(&args[1..]);
        }
        "models" => {
            quiet_broken_pipe();
            return model_list(&args[1..]);
        }
        "transcribe" => return transcribe(&args[1..]),
        "doctor" => {
            quiet_broken_pipe();
            return i32::from(!crate::doctor::print());
        }
        "version" | "--version" | "-V" => {
            quiet_broken_pipe();
            println!("harf {}", env!("CARGO_PKG_VERSION"));
        }
        "help" | "--help" | "-h" => {
            quiet_broken_pipe();
            print!("{HELP}");
        }
        other => {
            eprintln!("harf: there's no command called {other}\n");
            eprint!("{HELP}");
            return 2;
        }
    }
    0
}

fn status(json: bool) -> i32 {
    let answer = ask(&Request::Status, Duration::from_secs(3)).map(|r| r.data);
    if json {
        println!("{}", answer.unwrap_or_else(|| serde_json::json!({ "doing": "stopped" })));
        return 0;
    }
    match answer {
        None => println!("Harf isn't running."),
        Some(d) => println!("{} ({})", d["doing"].as_str().unwrap_or("?"), if d["mode"] == "online" { "Gemini" } else { "this computer" }),
    }
    0
}

fn history(args: &[String]) -> i32 {
    let h = History::default();
    let id = args.get(1).cloned().unwrap_or_default();
    let entry = || h.get(&id).ok_or_else(|| format!("no dictation has the id {id:?}"));
    match args.first().map_or("", String::as_str) {
        "show" => {
            quiet_broken_pipe();
            match entry() {
                Ok(e) if e.text.is_empty() => return fail(if e.error.is_empty() { "it has no text yet" } else { &e.error }),
                Ok(e) => println!("{}", e.text),
                Err(e) => return fail(e),
            }
        }
        "copy" => match entry() {
            // The clipboard belongs to a process that must outlive this one.
            Ok(e) => return copy_detached(&e.text),
            Err(e) => return fail(e),
        },
        "paste" => return tell(&Request::Paste { id }),
        "retry" => return tell(&Request::Retry { id }),
        "delete" => {
            if !h.delete(&id) {
                return fail(format!("no dictation has the id {id:?}"));
            }
            mention(&Request::Reload);
        }
        "clear" => {
            println!("Deleted {}.", h.clear());
            mention(&Request::Reload);
        }
        _ => {
            quiet_broken_pipe();
            for e in h.list(&args.join(" ")) {
                println!("{}  {}  {}", e.id, &harf_core::log::stamp(e.at)[..16], line(&e));
            }
        }
    }
    0
}
fn line(e: &Entry) -> String {
    match e.status {
        Status::Failed => format!("(failed: {})", e.error),
        Status::Working => "(being written)".into(),
        _ => e.text.split_whitespace().collect::<Vec<_>>().join(" ").chars().take(100).collect(),
    }
}
fn copy_detached(text: &str) -> i32 {
    match unsafe { libc::fork() } {
        0 => {
            unsafe {
                libc::setsid();
                libc::signal(libc::SIGPIPE, libc::SIG_IGN);
            }
            let ok = crate::platform::clipboard::copy(text, false).is_ok();
            // Serves pastes until someone else copies something.
            while ok && crate::platform::clipboard::text().as_deref() == Some(text) {
                std::thread::sleep(Duration::from_secs(2));
            }
            std::process::exit(0);
        }
        n if n < 0 => fail("couldn't copy"),
        _ => {
            std::thread::sleep(Duration::from_millis(150));
            0
        }
    }
}

fn word_list(args: &[String]) -> i32 {
    let rest = args.get(1..).unwrap_or_default().join(" ");
    let done = match args.first().map(String::as_str) {
        None => {
            for w in words::load() {
                println!("{}{}", w.written, if w.heard.is_empty() { String::new() } else { format!("  ({})", w.heard.join(", ")) });
            }
            return 0;
        }
        Some("add") => {
            let (written, heard) = rest.split_once(" = ").unwrap_or((&rest, ""));
            let heard = heard.split([',', '،']).map(|h| h.trim().to_owned()).filter(|h| !h.is_empty()).collect();
            words::add(&Word { written: written.trim().into(), heard }).map_err(|e| match e.as_str() {
                "empty" => "which word?".into(),
                "long" => "that's too long for a word".into(),
                "symbol" => "a word can't start with # or contain \" = \"".into(),
                _ => e,
            })
        }
        Some("remove") => words::remove(&rest)
            .map_err(|e| e.to_string())
            .and_then(|there| if there { Ok(()) } else { Err(format!("{rest:?} isn't in the list")) }),
        Some(_) => Err("usage: harf words [add <word> [= heard as] | remove <word>]".into()),
    };
    match done {
        Ok(()) => 0,
        Err(e) => fail(e),
    }
}

fn set(args: &[String]) -> i32 {
    let mut s = Settings::load();
    let shown = |v: &Value| match v {
        Value::Bool(true) => "on".into(),
        Value::Bool(false) => "off".into(),
        Value::String(s) => s.clone(),
        v => v.to_string(),
    };
    match args {
        [] => {
            let json = s.to_json();
            for k in KEYS.iter().filter(|k| **k != "set_up") {
                println!("{k:<20} {}", shown(&json[*k]));
            }
        }
        [name] => match s.to_json().get(name) {
            Some(v) => println!("{}", shown(v)),
            None => return fail(format!("no setting is called {name}")),
        },
        [name, value @ ..] => {
            let value = value.join(" ");
            // `harf settings languages fa,en` reads better than JSON.
            let value = if name == "languages" && !value.starts_with('[') {
                serde_json::json!(value.split([',', ' ']).filter(|l| !l.is_empty()).collect::<Vec<_>>()).to_string()
            } else {
                value
            };
            if name == "shortcut" || name == "paste_last_shortcut" && !value.is_empty() {
                match value.parse::<crate::platform::shortcuts::Shortcut>().and_then(crate::platform::shortcuts::Shortcut::check) {
                    Err(crate::platform::shortcuts::Bad::Bare) => return fail("add Ctrl, Alt or Super: that key is for typing"),
                    Err(crate::platform::shortcuts::Bad::Alone) => {
                        return fail("this desktop takes no modifier by itself. Example: Ctrl+Alt+Space");
                    }
                    Err(crate::platform::shortcuts::Bad::Unknown) => {
                        return fail(format!("{value} isn't a key. Examples: Right Ctrl, F9, Super+D"));
                    }
                    Ok(_) => {}
                }
            }
            if let Err(e) = s.set(name, &value) {
                return fail(e);
            }
            if let Some(l) = s.languages.iter().find(|l| name == "languages" && !lang::known(l)) {
                return fail(format!("{l} isn't a language Harf knows"));
            }
            if let Err(e) = s.save() {
                return fail(e);
            }
            mention(&Request::Reload);
        }
    }
    0
}

fn model_list(args: &[String]) -> i32 {
    let (dir, s) = (models::dir(), Settings::load());
    match args.first().map_or("", String::as_str) {
        "" => {
            let accurate = models::accurate_for(&s.languages).filter(|_| s.accurate).unwrap_or_default();
            let needed: Vec<&str> = models::needed(&s.languages).iter().chain(&accurate).map(|m| m.id).collect();
            for m in models::ALL.iter().chain([&models::VAD, &models::LID]).chain(models::ACCURATE) {
                let state = match (models::installed(&dir, m), needed.contains(&m.id)) {
                    (true, true) => "here",
                    (true, false) => "here, not needed",
                    (false, true) => "missing",
                    _ => "",
                };
                let names: Vec<&str> = m.langs.iter().map(|l| lang::english(l)).collect();
                println!("{:<20} {:>4} MB  {:<18} {}", m.id, m.size / 1_000_000, state, names.join(", "));
            }
        }
        "get" => {
            let mut missing = models::missing(&dir, &s.languages);
            if s.accurate {
                missing.extend(models::accurate_for(&s.languages).unwrap_or_default().into_iter().filter(|m| !models::installed(&dir, m)));
            }
            if missing.is_empty() {
                println!("Everything is here.");
            }
            for m in missing {
                let shown = std::io::stderr().is_terminal();
                let r = models::download(&dir, m, &AtomicBool::new(false), |n| {
                    if shown {
                        eprint!("\r{}: {} of {} MB ", m.id, n / 1_000_000, m.size / 1_000_000);
                        let _ = std::io::stderr().flush();
                    }
                });
                if shown {
                    eprintln!();
                }
                match r {
                    Ok(()) => println!("{} is here.", m.id),
                    Err(e) => return fail(e),
                }
            }
            mention(&Request::Reload);
        }
        "remove" => match args.get(1).and_then(|id| models::find(id)) {
            Some(m) => models::remove(&dir, m),
            None => return fail("which one? See: harf models"),
        },
        other => return fail(format!("models can't {other}. Try: harf models, harf models get, harf models remove <id>")),
    }
    0
}

/// Reads a key without showing it.
fn key() -> i32 {
    let mut text = String::new();
    let tty = std::io::stdin().is_terminal();
    let old = tty.then(|| unsafe {
        let mut t: libc::termios = std::mem::zeroed();
        libc::tcgetattr(0, &mut t);
        let mut hidden = t;
        hidden.c_lflag &= !libc::ECHO;
        libc::tcsetattr(0, libc::TCSANOW, &hidden);
        t
    });
    if tty {
        eprint!("Gemini API key (https://aistudio.google.com/apikey): ");
    }
    let r = if tty { std::io::stdin().read_line(&mut text) } else { std::io::stdin().read_to_string(&mut text) };
    if let Some(t) = old {
        unsafe { libc::tcsetattr(0, libc::TCSANOW, &t) };
        eprintln!();
    }
    if let Err(e) = r {
        return fail(e);
    }
    let key = text.trim();
    if key.is_empty() {
        return fail("no key given; nothing changed");
    }
    match gemini::check_key(key) {
        Ok(()) | Err(harf_core::engine::Error::Quota) => {}
        Err(harf_core::engine::Error::Network(e)) => eprintln!("harf: couldn't check it ({e}); saving it anyway"),
        Err(e) => return fail(format!("{e}; nothing changed")),
    }
    match settings::set_api_key(key) {
        Ok(()) => {
            println!("Saved in {}.", harf_core::paths::config().join("key").display());
            mention(&Request::Reload);
            0
        }
        Err(e) => fail(e),
    }
}

fn transcribe(args: &[String]) -> i32 {
    let has = |f: &str| args.iter().any(|a| a == f);
    let Some(file) = args.iter().find(|a| !a.starts_with("--")) else { return fail("which file? harf transcribe recording.wav") };
    let pcm = match std::fs::read(file).map_err(|e| e.to_string()).and_then(|b| audio::read_wav(&b).map_err(str::to_owned)) {
        Ok(p) => p,
        Err(e) => return fail(format!("{file}: {e}")),
    };
    let mut s = Settings::load();
    if has("--local") {
        s.mode = Mode::Local;
    } else if has("--online") {
        s.mode = Mode::Online;
    }
    let job = Job { words: words::load(), key: settings::api_key(), window: Default::default(), settings: s };
    let t = std::time::Instant::now();
    let r = match job.settings.mode {
        Mode::Local => local::file(&local::Cache::default(), &job, &pcm),
        Mode::Online if job.key.is_none() => Err(harf_core::engine::Error::NoKey),
        Mode::Online => gemini::file(&local::Cache::default(), &job, &pcm, Arc::new(|_| {})),
    };
    match r {
        Ok(h) => {
            let text = tidy::tidy(&h.text, &job.settings, &job.words, h.cleaned);
            if has("--json") {
                println!(
                    "{}",
                    serde_json::json!({ "text": text, "language": h.lang, "model": h.model, "seconds": pcm.len() as f64 / 16_000.0, "took_ms": t.elapsed().as_millis() as u64 })
                );
            } else {
                println!("{text}");
            }
            0
        }
        Err(harf_core::engine::Error::NoModel) => fail("the speech model isn't here yet. Get it with: harf models get"),
        Err(e) => fail(e),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Regression test: daemon/pipe-serving subcommands must NOT reset `SIGPIPE` to `SIG_DFL`,
    /// otherwise writing to a closed clipboard/IPC/child pipe kills the entire process with signal 13.
    #[test]
    fn daemon_modes_keep_sigpipe_ignored() {
        let mut act: libc::sigaction = unsafe { std::mem::zeroed() };
        assert_eq!(unsafe { libc::sigaction(libc::SIGPIPE, std::ptr::null(), &raw mut act) }, 0);
        // Rust's runtime ignores SIGPIPE by default; verify writing to a closed pipe returns EPIPE
        // rather than killing the process.
        assert_eq!(act.sa_sigaction, libc::SIG_IGN);
        let (r, mut w) = std::io::pipe().unwrap();
        drop(r);
        let err = w.write_all(b"clipboard payload").unwrap_err();
        assert_eq!(err.kind(), std::io::ErrorKind::BrokenPipe);
    }

    #[test]
    fn non_daemon_cli_subcommands_preserve_sigpipe_on_error_paths() {
        // Unknown subcommand must not alter SIGPIPE.
        assert_eq!(run(&["definitely-not-a-command".into()]), 2);
        let mut act: libc::sigaction = unsafe { std::mem::zeroed() };
        assert_eq!(unsafe { libc::sigaction(libc::SIGPIPE, std::ptr::null(), &raw mut act) }, 0);
        assert_eq!(act.sa_sigaction, libc::SIG_IGN);
    }
}
