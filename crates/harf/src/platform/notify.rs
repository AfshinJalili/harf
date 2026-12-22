//! One notification that changes as a dictation goes on, for desktops where the pill can't float
//! (GNOME): there it would be a window like any other, and take the focus from the one you write in.

use std::sync::mpsc::{Sender, channel};
use std::time::Duration;

use rune_dbus::{Connection, Value, VarDict};

const NAME: &str = "org.freedesktop.Notifications";
const PATH: &str = "/org/freedesktop/Notifications";
const LIMIT: Duration = Duration::from_secs(2);

/// What to show; None takes it away.
pub type Note = Option<(String, String)>;

/// Sends notes in the order they come. Only the newest matters, so late ones are skipped.
#[derive(Clone)]
pub struct Notifier(Sender<Note>);
impl Notifier {
    pub fn new() -> Self {
        let (tx, rx) = channel::<Note>();
        let _ = std::thread::Builder::new().name("notifications".into()).spawn(move || {
            let mut id = 0u32;
            let mut bus = None;
            while let Ok(mut note) = rx.recv() {
                while let Ok(newer) = rx.try_recv() {
                    note = newer;
                }
                let Some(c) = bus.get_or_insert_with(|| Connection::session_timeout(LIMIT).ok()) else {
                    bus = None;
                    continue;
                };
                let sent = match note {
                    Some((title, text)) => {
                        let hints = VarDict::from([
                            ("transient".to_owned(), Value::Bool(true)),
                            ("suppress-sound".to_owned(), Value::Bool(true)),
                            ("desktop-entry".to_owned(), Value::Str(crate::APP_ID.into())),
                        ]);
                        let args = ("Harf", id, "harf", title.as_str(), escaped(&text), Vec::<String>::new(), hints, 4000i32);
                        c.call::<_, u32>(Some(NAME), PATH, Some(NAME), "Notify", &args, LIMIT).map(|new| id = new)
                    }
                    None if id == 0 => Ok(()),
                    None => c.call::<_, ()>(Some(NAME), PATH, Some(NAME), "CloseNotification", &(std::mem::take(&mut id),), LIMIT),
                };
                if let Err(e) = sent {
                    harf_core::log!("notification: {e:?}");
                    bus = None;
                }
            }
        });
        Self(tx)
    }
    pub fn show(&self, note: Note) {
        let _ = self.0.send(note);
    }
}

/// The text of a notification may have markup.
fn escaped(t: &str) -> String {
    t.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;")
}
