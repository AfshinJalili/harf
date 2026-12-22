//! Pauses music and videos while recording, and starts them again.

use std::sync::Mutex;
use std::time::Duration;

use rune_dbus::Connection;

/// The players Harf paused; only these start again.
static PAUSED: Mutex<Vec<String>> = Mutex::new(Vec::new());
const PATH: &str = "/org/mpris/MediaPlayer2";
const PLAYER: &str = "org.mpris.MediaPlayer2.Player";
const LIMIT: Duration = Duration::from_millis(800);

fn call(bus: &Connection, player: &str, method: &str) -> bool {
    bus.call::<(), ()>(Some(player), PATH, Some(PLAYER), method, &(), LIMIT).is_ok()
}

pub fn pause() {
    let Ok(bus) = Connection::session_timeout(LIMIT) else { return };
    let Ok(names) = bus.call::<(), Vec<String>>(
        Some("org.freedesktop.DBus"),
        "/org/freedesktop/DBus",
        Some("org.freedesktop.DBus"),
        "ListNames",
        &(),
        LIMIT,
    ) else {
        return;
    };
    for name in names.into_iter().filter(|n| n.starts_with("org.mpris.MediaPlayer2.")) {
        let playing = bus.get_property::<String>(&name, PATH, PLAYER, "PlaybackStatus", LIMIT).is_ok_and(|s| s == "Playing");
        if playing && call(&bus, &name, "Pause") {
            PAUSED.lock().unwrap_or_else(std::sync::PoisonError::into_inner).push(name);
        }
    }
}

pub fn resume() {
    let paused = std::mem::take(&mut *PAUSED.lock().unwrap_or_else(std::sync::PoisonError::into_inner));
    if paused.is_empty() {
        return;
    }
    let Ok(bus) = Connection::session_timeout(LIMIT) else { return };
    for name in paused {
        call(&bus, &name, "Play");
    }
}
