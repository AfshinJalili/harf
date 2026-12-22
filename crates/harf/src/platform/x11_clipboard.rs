//! The clipboard for desktops that don't let a Wayland app in the background set it (GNOME). They do
//! take it over from X11 apps, whether those have a window or not.

use x11rb::connection::{Connection, RequestConnection as _};
use x11rb::protocol::Event;
use x11rb::protocol::xproto::{
    Atom, AtomEnum, ConnectionExt as _, CreateWindowAux, EventMask, PropMode, SELECTION_NOTIFY_EVENT, SelectionNotifyEvent, WindowClass,
};
use x11rb::wrapper::ConnectionExt as _;

x11rb::atom_manager! {
    Atoms: Cookies {
        CLIPBOARD,
        TARGETS,
        UTF8_STRING,
        TEXT,
        UTF8_PLAIN: b"text/plain;charset=utf-8",
        PLAIN: b"text/plain",
    }
}

/// Offers the text until someone else copies something.
pub fn copy(text: &str) -> Result<(), String> {
    let e = |e: &dyn std::fmt::Display| e.to_string();
    let (c, screen) = x11rb::connect(None).map_err(|x| e(&x))?;
    // A property takes no more than one request in one go. No dictation comes near it.
    if text.len() + 64 > c.maximum_request_bytes() {
        return Err("too long for the clipboard".into());
    }
    let atoms = Atoms::new(&c).map_err(|x| e(&x))?.reply().map_err(|x| e(&x))?;
    let me = c.generate_id().map_err(|x| e(&x))?;
    let root = c.setup().roots[screen].root;
    c.create_window(0, me, root, 0, 0, 1, 1, 0, WindowClass::INPUT_ONLY, 0, &CreateWindowAux::new()).map_err(|x| e(&x))?;
    c.set_selection_owner(me, atoms.CLIPBOARD, x11rb::CURRENT_TIME).map_err(|x| e(&x))?;
    let owner = c.get_selection_owner(atoms.CLIPBOARD).map_err(|x| e(&x))?.reply().map_err(|x| e(&x))?.owner;
    if owner != me {
        return Err("someone else holds the clipboard".into());
    }
    let text = text.to_owned();
    let _ = std::thread::Builder::new().name("x11 clipboard".into()).spawn(move || while serve(&c, &atoms, &text).is_some() {});
    Ok(())
}

/// Answers one event. None when it's over.
fn serve(c: &impl Connection, a: &Atoms, text: &str) -> Option<()> {
    match c.wait_for_event().ok()? {
        Event::SelectionRequest(r) => {
            // Very old programs leave the property out.
            let property = if r.property == x11rb::NONE { r.target } else { r.property };
            let string: Atom = AtomEnum::STRING.into();
            let texts = [a.UTF8_STRING, a.UTF8_PLAIN, a.PLAIN, a.TEXT, string];
            let given = if r.target == a.TARGETS {
                let all: Vec<Atom> = std::iter::once(a.TARGETS).chain(texts).collect();
                c.change_property32(PropMode::REPLACE, r.requestor, property, AtomEnum::ATOM, &all).is_ok()
            } else if texts.contains(&r.target) {
                let kind = if r.target == a.TEXT { a.UTF8_STRING } else { r.target };
                c.change_property8(PropMode::REPLACE, r.requestor, property, kind, text.as_bytes()).is_ok()
            } else {
                false
            };
            let answer = SelectionNotifyEvent {
                response_type: SELECTION_NOTIFY_EVENT,
                sequence: 0,
                time: r.time,
                requestor: r.requestor,
                selection: r.selection,
                target: r.target,
                property: if given { property } else { x11rb::NONE },
            };
            c.send_event(false, r.requestor, EventMask::NO_EVENT, answer).ok()?;
            c.flush().ok()
        }
        Event::SelectionClear(_) => None,
        _ => Some(()),
    }
}
