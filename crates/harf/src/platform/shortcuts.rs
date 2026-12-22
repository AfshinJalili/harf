//! The shortcuts, system-wide. How depends on the desktop, and none of the ways edits a config
//! file:
//!
//! - Hyprland: Harf registers global shortcuts and binds keys to them while it runs. Binds made
//!   this way are gone after a config reload, so they're made again.
//! - Sway: the same with `bindsym`, which runs `harf key down` and `harf key up`.
//! - KDE, GNOME and others: the desktop's own shortcuts portal, through Rune.
//! - Anywhere: `harf start`, `harf stop` and `harf toggle`, bound by hand.

use std::io::{BufRead, BufReader};
use std::os::unix::net::UnixStream;
use std::sync::Arc;
use std::sync::mpsc::{Receiver, Sender, channel};
use std::time::Duration;

use serde_json::Value;
use wayland_client::globals::{GlobalListContents, registry_queue_init};
use wayland_client::protocol::wl_registry;
use wayland_client::{Connection, Dispatch, QueueHandle, delegate_noop};
use wayland_protocols_hyprland::global_shortcuts::v1::client::{
    hyprland_global_shortcut_v1::{Event as ShortcutEvent, HyprlandGlobalShortcutV1 as Global},
    hyprland_global_shortcuts_manager_v1::HyprlandGlobalShortcutsManagerV1 as Manager,
};

use super::desktop::{self, Desktop, hyprland, sway};
use crate::gesture::{Input, Kind};

/// A key with its modifiers, as people write it: `Right Ctrl`, `F9`, `Super+D`.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Shortcut {
    pub ctrl: bool,
    pub alt: bool,
    pub shift: bool,
    pub logo: bool,
    /// The key's X name: `Control_R`, `F9`, `d`.
    pub key: String,
}

/// Modifier keys that can be a shortcut by themselves: name, X name, the modifier they press.
const ALONE: &[(&str, &str, &str)] = &[
    ("Right Ctrl", "Control_R", "CTRL"),
    ("Right Alt", "Alt_R", "ALT"),
    ("Right Shift", "Shift_R", "SHIFT"),
    ("Right Super", "Super_R", "SUPER"),
    ("Left Ctrl", "Control_L", "CTRL"),
    ("Left Alt", "Alt_L", "ALT"),
    ("Left Super", "Super_L", "SUPER"),
];
/// What the right Alt key is called on layouts that write with it.
const ALT_GR: &str = "ISO_Level3_Shift";
const NAMED: &[(&str, &str)] = &[
    ("Space", "space"),
    ("Tab", "Tab"),
    ("Enter", "Return"),
    ("Esc", "Escape"),
    ("Insert", "Insert"),
    ("Delete", "Delete"),
    ("Home", "Home"),
    ("End", "End"),
    ("Page Up", "Prior"),
    ("Page Down", "Next"),
    ("Pause", "Pause"),
    ("Scroll Lock", "Scroll_Lock"),
    ("Print", "Print"),
    ("Menu", "Menu"),
    ("Up", "Up"),
    ("Down", "Down"),
    ("Left", "Left"),
    ("Right", "Right"),
    ("Backspace", "BackSpace"),
    ("`", "grave"),
    ("-", "minus"),
    ("=", "equal"),
    ("[", "bracketleft"),
    ("]", "bracketright"),
    ("\\", "backslash"),
    (";", "semicolon"),
    ("'", "apostrophe"),
    (",", "comma"),
    (".", "period"),
    ("/", "slash"),
];

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Bad {
    /// Not a key.
    Unknown,
    /// A letter by itself: it couldn't be typed any more.
    Bare,
    /// A modifier by itself, on a desktop that takes none.
    Alone,
}

impl std::str::FromStr for Shortcut {
    type Err = Bad;
    fn from_str(s: &str) -> Result<Self, Bad> {
        let s = s.trim();
        if let Some((_, key, _)) = ALONE.iter().find(|(n, ..)| n.eq_ignore_ascii_case(s)) {
            return Ok(Self { key: (*key).into(), ..Default::default() });
        }
        let mut out = Self::default();
        // "Ctrl++" is the plus key with Ctrl.
        let (mods, key) = match s.strip_suffix("++") {
            Some(m) => (m, "="),
            None => s.rsplit_once('+').unwrap_or(("", s)),
        };
        for m in mods.split('+').map(str::trim).filter(|m| !m.is_empty()) {
            match m.to_lowercase().as_str() {
                "ctrl" | "control" => out.ctrl = true,
                "alt" => out.alt = true,
                "shift" => out.shift = true,
                "super" | "logo" | "win" | "meta" => out.logo = true,
                _ => return Err(Bad::Unknown),
            }
        }
        let key = key.trim();
        let lower = key.to_lowercase();
        out.key = if let Some((_, x)) = NAMED.iter().find(|(n, _)| n.eq_ignore_ascii_case(key)) {
            (*x).into()
        } else if lower.strip_prefix('f').and_then(|n| n.parse::<u8>().ok()).is_some_and(|n| (1..=24).contains(&n)) {
            lower.to_uppercase()
        } else if lower.len() == 1 && lower.bytes().all(|b| b.is_ascii_alphanumeric()) {
            lower
        } else {
            return Err(Bad::Unknown);
        };
        let types = out.key.len() == 1
            || NAMED[..5].iter().chain(&NAMED[14..]).any(|(_, x)| *x == out.key) && !matches!(out.key.as_str(), "Escape");
        if (types || out.key == "Escape") && !(out.ctrl || out.alt || out.logo) {
            return Err(Bad::Bare);
        }
        Ok(out)
    }
}

impl std::fmt::Display for Shortcut {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        if let Some((name, ..)) = self.modifier() {
            return f.write_str(name);
        }
        for (on, name) in [(self.logo, "Super"), (self.ctrl, "Ctrl"), (self.alt, "Alt"), (self.shift, "Shift")] {
            if on {
                write!(f, "{name}+")?;
            }
        }
        match NAMED.iter().find(|(_, x)| *x == self.key) {
            Some((n, _)) => f.write_str(n),
            None => f.write_str(&self.key.to_uppercase()),
        }
    }
}

impl Shortcut {
    fn modifier(&self) -> Option<&'static (&'static str, &'static str, &'static str)> {
        ALONE.iter().find(|(_, x, _)| *x == self.key)
    }
    /// Whether this desktop can have it.
    pub fn check(self) -> Result<Self, Bad> {
        if self.alone() && desktop::portal() { Err(Bad::Alone) } else { Ok(self) }
    }
    /// Whether it's a modifier key by itself.
    pub fn alone(&self) -> bool {
        self.modifier().is_some()
    }
    /// The same key under every name it may have.
    fn names(&self) -> Vec<Self> {
        let alt_gr = (self.key == "Alt_R").then(|| Self { key: ALT_GR.into(), ..Default::default() });
        std::iter::once(self.clone()).chain(alt_gr).collect()
    }
    /// How it works on this desktop.
    pub fn kind(&self) -> Kind {
        match (self.alone(), desktop::desktop()) {
            (false, _) => Kind::Key,
            (true, Desktop::Sway) => Kind::TappedModifier,
            (true, _) => Kind::Modifier,
        }
    }
    /// `SUPER + SHIFT + d`, with `sep` between. Hyprland names a lone modifier with itself held.
    fn hyprland(&self, sep: &str) -> (String, String) {
        let mods = match self.modifier() {
            Some((_, _, m)) => (*m).to_owned(),
            None => [(self.logo, "SUPER"), (self.ctrl, "CTRL"), (self.alt, "ALT"), (self.shift, "SHIFT")]
                .iter()
                .filter(|(on, _)| *on)
                .map(|(_, n)| *n)
                .collect::<Vec<_>>()
                .join(sep),
        };
        (mods, self.key.clone())
    }
    fn mask(&self) -> u64 {
        match self.modifier() {
            Some((_, _, m)) => match *m {
                "SHIFT" => 1,
                "CTRL" => 4,
                "ALT" => 8,
                _ => 64,
            },
            None => u64::from(self.shift) | u64::from(self.ctrl) << 2 | u64::from(self.alt) << 3 | u64::from(self.logo) << 6,
        }
    }
    fn sway(&self) -> String {
        let mods = [(self.logo, "Mod4+"), (self.ctrl, "Ctrl+"), (self.alt, "Mod1+"), (self.shift, "Shift+")]
            .iter()
            .filter(|(on, _)| *on)
            .map(|(_, n)| *n)
            .collect::<String>();
        format!("{mods}{}", self.key)
    }
    /// As Rune's portal shortcuts want it.
    pub fn accelerator(&self) -> String {
        self.to_string().replace(' ', "")
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Event {
    Dictate(Input),
    Cancel,
    PasteLast,
}

/// Which shortcuts to have.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Wanted {
    pub dictate: Option<Shortcut>,
    pub paste_last: Option<Shortcut>,
}

/// How the shortcuts work here.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum How {
    /// Harf binds them itself.
    Bound,
    /// The desktop's portal decides.
    Portal,
    /// Only the commands work.
    #[default]
    ByHand,
}

/// What came of asking for them.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Status {
    pub how: How,
    /// What else the dictation key does.
    pub conflict: Option<String>,
    pub error: Option<String>,
}

enum Cmd {
    Want(Wanted),
    /// Escape cancels, but only while recording.
    Escape(bool),
    /// The desktop forgot everything.
    Again,
    Quit(Sender<()>),
}

/// Keeps the shortcuts bound until dropped.
pub struct Shortcuts {
    tx: Sender<Cmd>,
}

pub type OnEvent = Arc<dyn Fn(Event) + Send + Sync>;
pub type OnStatus = Arc<dyn Fn(Status) + Send + Sync>;

impl Shortcuts {
    pub fn new(on: OnEvent, status: OnStatus) -> Self {
        let (tx, rx) = channel();
        let again = tx.clone();
        let _ = std::thread::Builder::new().name("shortcuts".into()).spawn(move || match desktop::desktop() {
            Desktop::Hyprland => run_hyprland(&rx, again, &on, &status),
            Desktop::Sway => run_sway(&rx, again, &status),
            Desktop::Wayland | Desktop::X11 => run_other(&rx, How::Portal, &status),
            Desktop::None => run_other(&rx, How::ByHand, &status),
        });
        Self { tx }
    }
    pub fn want(&self, wanted: Wanted) {
        let _ = self.tx.send(Cmd::Want(wanted));
    }
    pub fn escape(&self, on: bool) {
        let _ = self.tx.send(Cmd::Escape(on));
    }
    /// Takes the binds away. Waits, because the process is about to end.
    pub fn quit(&self) {
        let (tx, rx) = channel();
        let _ = self.tx.send(Cmd::Quit(tx));
        let _ = rx.recv_timeout(Duration::from_secs(1));
    }
}

fn run_other(rx: &Receiver<Cmd>, how: How, status: &OnStatus) {
    status(Status { how, ..Default::default() });
    while let Ok(cmd) = rx.recv() {
        if let Cmd::Quit(done) = cmd {
            let _ = done.send(());
            return;
        }
    }
}

// ---------------------------------------------------------------- Hyprland

struct Globals {
    on: OnEvent,
}
impl Dispatch<wl_registry::WlRegistry, GlobalListContents> for Globals {
    fn event(
        _: &mut Self,
        _: &wl_registry::WlRegistry,
        _: wl_registry::Event,
        _: &GlobalListContents,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
    }
}
delegate_noop!(Globals: Manager);
impl Dispatch<Global, Event> for Globals {
    fn event(me: &mut Self, _: &Global, event: ShortcutEvent, what: &Event, _: &Connection, _: &QueueHandle<Self>) {
        // Press, hold and release are binds of their own. A bind for a release says "released".
        let fired = matches!(event, ShortcutEvent::Pressed { .. }) != (*what == Event::Dictate(Input::Up));
        if fired {
            (me.on)(*what);
        }
    }
}

const GLOBALS: [(&str, Event, &str); 5] = [
    ("down", Event::Dictate(Input::Down), "Dictate (key pressed)"),
    ("held", Event::Dictate(Input::Held), "Dictate (key held)"),
    ("up", Event::Dictate(Input::Up), "Dictate (key released)"),
    ("cancel", Event::Cancel, "Cancel the dictation"),
    ("paste-last", Event::PasteLast, "Paste the last dictation again"),
];

/// Registers the global shortcuts and delivers them for as long as the compositor lives.
fn serve_globals(on: OnEvent) -> Result<(), String> {
    let c = Connection::connect_to_env().map_err(|e| e.to_string())?;
    let (globals, mut queue) = registry_queue_init::<Globals>(&c).map_err(|e| e.to_string())?;
    let h = queue.handle();
    let manager: Manager = globals.bind(&h, 1..=1, ()).map_err(|e| e.to_string())?;
    let mut state = Globals { on };
    let mine: Vec<Global> = GLOBALS
        .iter()
        .map(|(id, event, what)| manager.register_shortcut((*id).into(), "harf".into(), format!("Harf: {what}"), String::new(), &h, *event))
        .collect();
    queue.roundtrip(&mut state).map_err(|e| e.to_string())?;
    let _ = std::thread::Builder::new().name("global shortcuts".into()).spawn(move || {
        while queue.blocking_dispatch(&mut state).is_ok() {}
        drop(mine);
    });
    Ok(())
}

/// Options of a bind, in both of Hyprland's config languages.
struct Bind {
    key: Shortcut,
    global: &'static str,
    options: &'static [&'static str],
}

fn binds(w: &Wanted) -> Vec<Bind> {
    let mut out = Vec::new();
    let mut bind = |key: &Shortcut, global, options| out.push(Bind { key: key.clone(), global, options });
    if let Some(dictate) = &w.dictate {
        for key in &dictate.names() {
            if dictate.alone() {
                // The key keeps working in other shortcuts: it's never taken from the apps.
                bind(key, "down", &["ignore_mods", "non_consuming"]);
                bind(key, "held", &["ignore_mods", "non_consuming", "long_press"]);
            } else {
                bind(key, "down", &[]);
            }
            bind(key, "up", &["release", "transparent", "ignore_mods", "non_consuming"]);
        }
    }
    if let Some(key) = &w.paste_last {
        bind(key, "paste-last", &[]);
    }
    out
}
fn cancel() -> Bind {
    // Also while the shortcut's own modifiers are down.
    Bind { key: Shortcut { key: "Escape".into(), ..Default::default() }, global: "cancel", options: &["ignore_mods"] }
}

/// Lua that replaces the binds in this list with these. Escape has a list of its own: it comes and goes
/// while the dictation key is down, and Hyprland forgets how long a key was held when its binds change.
fn lua(list: &str, binds: &[Bind]) -> String {
    let mut out = format!("for _, b in ipairs({list} or {{}}) do pcall(function() b:remove() end) end {list} = {{}}");
    for b in binds {
        let (mods, key) = b.key.hyprland(" + ");
        let keys = if mods.is_empty() { key } else { format!("{mods} + {key}") };
        let options: String = b.options.iter().map(|o| format!("{o} = true, ")).collect();
        out += &format!(
            " {list}[#{list} + 1] = hl.bind(\"{keys}\", hl.dsp.global(\"harf:{}\"), {{ {options}description = \"Harf\" }})",
            b.global
        );
    }
    out
}

/// The same for the older config language. A key's binds can only be removed together, so a key
/// someone else uses too keeps the old one.
fn keywords(old: &[Shortcut], binds: &[Bind]) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    for key in old {
        let (mods, key) = key.hyprland(" ");
        out.push(format!("keyword unbind {mods}, {key}"));
    }
    for b in binds {
        let (mods, key) = b.key.hyprland(" ");
        let flags: String = b
            .options
            .iter()
            .map(|o| match *o {
                "ignore_mods" => 'i',
                "non_consuming" => 'n',
                "long_press" => 'o',
                "release" => 'r',
                _ => 't',
            })
            .collect();
        out.push(format!("keyword bind{flags}d {mods}, {key}, Harf, global, harf:{}", b.global));
    }
    out
}

/// Undoes the binds of a Harf that didn't get to take its own away. (With Lua, `harf_binds` still has them.)
fn leftovers(list: &Value) -> Vec<String> {
    let mut out: Vec<String> = list
        .as_array()
        .into_iter()
        .flatten()
        .filter(|b| b["arg"].as_str().is_some_and(|a| a.starts_with("harf:")))
        .map(|b| {
            let mask = b["modmask"].as_u64().unwrap_or(0);
            let mods: Vec<&str> =
                [(64, "SUPER"), (4, "CTRL"), (8, "ALT"), (1, "SHIFT")].iter().filter(|(bit, _)| mask & bit != 0).map(|(_, n)| *n).collect();
            format!("keyword unbind {}, {}", mods.join(" "), b["key"].as_str().unwrap_or_default())
        })
        .collect();
    out.dedup();
    out
}

/// What else this key does, from Hyprland's list of binds.
fn conflict(list: &Value, key: &Shortcut) -> Option<String> {
    list.as_array()?.iter().find_map(|b| {
        let same = b["key"].as_str().is_some_and(|k| k.eq_ignore_ascii_case(&key.key))
            && b["modmask"].as_u64() == Some(key.mask())
            && b["release"] != true;
        let what = [&b["description"], &b["arg"]]
            .iter()
            .filter_map(|v| v.as_str())
            .find(|s| !s.is_empty() && s.parse::<u32>().is_err())
            .unwrap_or("another shortcut")
            .to_owned();
        (same && what != "Harf").then_some(what)
    })
}

fn run_hyprland(rx: &Receiver<Cmd>, again: Sender<Cmd>, on: &OnEvent, status: &OnStatus) {
    if let Err(e) = serve_globals(on.clone()) {
        harf_core::log!("shortcuts: {e}");
        return run_other(rx, How::Portal, status);
    }
    // Tells us when a config reload has dropped the binds.
    if let Some(events) = desktop::hyprland_dir().and_then(|d| UnixStream::connect(d.join(".socket2.sock")).ok()) {
        let again = again.clone();
        let _ = std::thread::Builder::new().name("hyprland events".into()).spawn(move || {
            for line in BufReader::new(events).lines().map_while(Result::ok) {
                if line.starts_with("configreloaded") && again.send(Cmd::Again).is_err() {
                    return;
                }
            }
        });
    }
    let is_lua = hyprland("eval harf_binds = harf_binds or {}").is_some_and(|r| r.trim() == "ok");
    if !is_lua && let Some(list) = hyprland("j/binds").and_then(|b| serde_json::from_str(&b).ok()) {
        for c in leftovers(&list) {
            hyprland(&c);
        }
    }
    let escape_key = cancel().key;
    if is_lua {
        // From a Harf that ended while recording.
        hyprland(&format!("eval {}", lua("harf_escape", &[])));
    }
    let (mut wanted, mut esc) = (Wanted::default(), false);
    let mut bound: Vec<Shortcut> = Vec::new();
    let run = |commands: Vec<String>| {
        let mut error = None;
        for c in commands {
            match hyprland(&c) {
                Some(r) if r.trim() == "ok" => {}
                Some(r) => error = Some(r.trim().to_owned()),
                None => error = Some("Hyprland didn't answer".into()),
            }
        }
        error
    };
    let escape = |on: bool| {
        let binds: Vec<Bind> = on.then(cancel).into_iter().collect();
        let e = run(if is_lua {
            vec![format!("eval {}", lua("harf_escape", &binds))]
        } else {
            keywords(if on { &[] } else { std::slice::from_ref(&escape_key) }, &binds)
        });
        if let Some(e) = e {
            harf_core::log!("shortcuts: Escape: {e}");
        }
    };
    while let Ok(cmd) = rx.recv() {
        let mut quit = None;
        match cmd {
            Cmd::Want(w) => wanted = w,
            Cmd::Escape(on) => {
                if on != esc {
                    escape(on);
                }
                esc = on;
                continue;
            }
            Cmd::Again => {
                bound.clear();
                if esc {
                    escape(true);
                }
            }
            Cmd::Quit(done) => {
                if esc {
                    escape(false);
                }
                (wanted, quit) = (Wanted::default(), Some(done));
            }
        }
        let binds = binds(&wanted);
        let error = run(if is_lua { vec![format!("eval {}", lua("harf_binds", &binds))] } else { keywords(&bound, &binds) });
        bound = binds.iter().map(|b| b.key.clone()).collect();
        bound.dedup();
        if let Some(done) = quit {
            let _ = done.send(());
            return;
        }
        if let Some(e) = &error {
            harf_core::log!("shortcuts: {e}");
        }
        let list: Value = hyprland("j/binds").and_then(|b| serde_json::from_str(&b).ok()).unwrap_or(Value::Null);
        status(Status { how: How::Bound, conflict: wanted.dictate.as_ref().and_then(|k| conflict(&list, k)), error });
    }
}

// ---------------------------------------------------------------- Sway

fn run_sway(rx: &Receiver<Cmd>, again: Sender<Cmd>, status: &OnStatus) {
    // A config reload drops our binds here too.
    let _ = std::thread::Builder::new().name("sway events".into()).spawn(move || {
        let mut child = std::process::Command::new("swaymsg")
            .args(["-t", "subscribe", "-m", r#"["workspace"]"#])
            .stdout(std::process::Stdio::piped())
            .spawn()
            .ok()?;
        for line in BufReader::new(child.stdout.take()?).lines().map_while(Result::ok) {
            if line.replace(' ', "").contains("\"change\":\"reload\"") && again.send(Cmd::Again).is_err() {
                break;
            }
        }
        let _ = child.kill();
        Some(())
    });
    let me = std::env::current_exe().map_or_else(|_| "harf".into(), |p| p.display().to_string());
    let (mut wanted, mut esc) = (Wanted::default(), false);
    let mut bound: Vec<String> = Vec::new();
    let run = |c: &str| {
        sway(0, c)
            .and_then(|r| {
                r[0]["success"].as_bool().map(|ok| if ok { None } else { Some(r[0]["error"].as_str().unwrap_or("refused").to_owned()) })
            })
            .unwrap_or(Some("Sway didn't answer".into()))
    };
    let escape = |on: bool, w: &Wanted| {
        // Also while the shortcut's own modifiers are down.
        let held = w.dictate.as_ref().map(|k| Shortcut { key: "Escape".into(), ..k.clone() }.sway());
        for keys in std::iter::once("Escape".to_owned()).chain(held.filter(|k| k != "Escape")) {
            run(&if on { format!("bindsym {keys} exec '{me}' cancel") } else { format!("unbindsym {keys}") });
        }
    };
    while let Ok(cmd) = rx.recv() {
        let mut quit = None;
        match cmd {
            Cmd::Want(w) => wanted = w,
            // By itself: the dictation key may be down right now, and Sway crashes when the binding of a
            // key that's down goes away.
            Cmd::Escape(on) => {
                if on != esc {
                    escape(on, &wanted);
                }
                esc = on;
                continue;
            }
            Cmd::Again => {
                bound.clear();
                esc = false;
            }
            Cmd::Quit(done) => {
                if esc {
                    escape(false, &wanted);
                }
                (wanted, quit) = (Wanted::default(), Some(done));
            }
        }
        for b in bound.drain(..) {
            run(&format!("unbindsym {b}"));
        }
        let mut error = None;
        let mut bind = |keys: String, command: &str| match run(&format!("bindsym {keys} exec '{me}' {command}")) {
            None => bound.push(keys.replace("--no-repeat ", "")),
            e => error = e,
        };
        for k in wanted.dictate.iter().flat_map(Shortcut::names) {
            bind(format!("--no-repeat {}", k.sway()), "key down");
            // Sway picks the release's command when the key goes down, and forgets it if another key joins.
            bind(format!("--release {}", k.sway()), "key up");
        }
        if let Some(k) = &wanted.paste_last {
            bind(format!("--no-repeat {}", k.sway()), "paste-last");
        }
        if let Some(done) = quit {
            let _ = done.send(());
            return;
        }
        status(Status { how: How::Bound, conflict: None, error });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn s(t: &str) -> Shortcut {
        t.parse().unwrap()
    }

    #[test]
    fn reads_what_people_write() {
        for t in ["Right Ctrl", "F9", "Super+D", "Ctrl+Alt+Space", "Super+Shift+1", "Pause", "Ctrl+/", "Ctrl+="] {
            assert_eq!(s(t).to_string(), t);
        }
        assert_eq!(s("right ctrl"), s("Right Ctrl"));
        assert_eq!(s("win + shift + f13").to_string(), "Super+Shift+F13");
        for (t, e) in [
            ("d", Bad::Bare),
            ("Shift+D", Bad::Bare),
            ("Space", Bad::Bare),
            ("Esc", Bad::Bare),
            (",", Bad::Bare),
            ("F25", Bad::Unknown),
            ("Hyper+X", Bad::Unknown),
            ("", Bad::Unknown),
            ("Ctrl", Bad::Unknown),
        ] {
            assert_eq!(t.parse::<Shortcut>(), Err(e), "{t}");
        }
    }

    #[test]
    fn cleans_up_after_a_crash() {
        let list = serde_json::json!([
            {"modmask": 0, "key": "F9", "dispatcher": "global", "arg": "harf:down"},
            {"modmask": 0, "key": "F9", "dispatcher": "global", "arg": "harf:up"},
            {"modmask": 65, "key": "v", "dispatcher": "global", "arg": "harf:paste-last"},
            {"modmask": 64, "key": "q", "dispatcher": "killactive", "arg": ""},
        ]);
        assert_eq!(leftovers(&list), ["keyword unbind , F9", "keyword unbind SUPER SHIFT, v"]);
    }
    #[test]
    fn right_alt_goes_by_two_names() {
        let w = Wanted { dictate: Some("Right Alt".parse().unwrap()), paste_last: None };
        let keys: Vec<String> = binds(&w).into_iter().map(|b| b.key.key).collect();
        assert_eq!(keys, ["Alt_R", "Alt_R", "Alt_R", ALT_GR, ALT_GR, ALT_GR]);
    }
    #[test]
    fn hyprland_binds() {
        let w = Wanted { dictate: Some(s("Right Ctrl")), paste_last: Some(s("Super+Shift+V")) };
        let code = lua("harf_binds", &binds(&w));
        assert!(code.contains(r#"hl.bind("CTRL + Control_R", hl.dsp.global("harf:down"), { ignore_mods = true, non_consuming = true, description = "Harf" })"#), "{code}");
        assert!(code.contains(r#"hl.dsp.global("harf:held"), { ignore_mods = true, non_consuming = true, long_press = true,"#));
        assert!(code.contains(r#"hl.bind("SUPER + SHIFT + v", hl.dsp.global("harf:paste-last")"#));
        let old = Wanted { dictate: Some(s("F9")), paste_last: None };
        assert_eq!(
            keywords(&[s("F9")], &binds(&old)),
            ["keyword unbind , F9", "keyword bindd , F9, Harf, global, harf:down", "keyword bindrtind , F9, Harf, global, harf:up"]
        );
    }

    #[test]
    fn sees_who_else_uses_the_key() {
        let list = serde_json::json!([
            {"key": "Control_R", "modmask": 4, "release": false, "description": "Start dictation (Gemini)", "arg": "307"},
            {"key": "F9", "modmask": 0, "release": false, "description": "", "arg": "notify-send hi"},
            {"key": "F8", "modmask": 0, "release": false, "description": "Harf", "arg": "harf:down"},
        ]);
        assert_eq!(conflict(&list, &s("Right Ctrl")).as_deref(), Some("Start dictation (Gemini)"));
        assert_eq!(conflict(&list, &s("F9")).as_deref(), Some("notify-send hi"));
        assert_eq!(conflict(&list, &s("F8")), None);
        assert_eq!(conflict(&list, &s("Super+F9")), None);
    }
}
