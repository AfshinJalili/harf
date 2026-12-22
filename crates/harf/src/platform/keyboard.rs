//! Presses Ctrl+V for the user, with a virtual keyboard of three keys.

use std::os::fd::{AsFd, FromRawFd, OwnedFd};
use std::time::Duration;

use wayland_client::globals::{GlobalListContents, registry_queue_init};
use wayland_client::protocol::{wl_registry, wl_seat};
use wayland_client::{Connection, Dispatch, QueueHandle, delegate_noop};
use wayland_protocols_misc::zwp_virtual_keyboard_v1::client::{
    zwp_virtual_keyboard_manager_v1::ZwpVirtualKeyboardManagerV1 as Manager, zwp_virtual_keyboard_v1::ZwpVirtualKeyboardV1 as Keyboard,
};

struct State;
impl Dispatch<wl_registry::WlRegistry, GlobalListContents> for State {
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
delegate_noop!(State: ignore wl_seat::WlSeat);
delegate_noop!(State: Manager);
delegate_noop!(State: Keyboard);

/// The keys where a real keyboard has them, so apps that look at positions agree.
const KEYMAP: &str = r#"xkb_keymap {
xkb_keycodes "harf" { minimum = 8; maximum = 255; <LCTL> = 37; <LFSH> = 50; <AB04> = 55; };
xkb_types "harf" { include "complete" };
xkb_compatibility "harf" { include "complete" };
xkb_symbols "harf" {
  key <LCTL> { [ Control_L ] };
  key <LFSH> { [ Shift_L ] };
  key <AB04> { [ v, V ] };
  modifier_map Control { <LCTL> };
  modifier_map Shift { <LFSH> };
};
};
"#;
const CTRL: u32 = 29;
const SHIFT: u32 = 42;
const V: u32 = 47;

fn memfd(data: &str) -> std::io::Result<OwnedFd> {
    let fd = unsafe { libc::memfd_create(c"harf-keymap".as_ptr(), libc::MFD_CLOEXEC) };
    if fd < 0 {
        return Err(std::io::Error::last_os_error());
    }
    let mut file = unsafe { std::fs::File::from_raw_fd(fd) };
    std::io::Write::write_all(&mut file, data.as_bytes())?;
    std::io::Write::write_all(&mut file, &[0])?;
    Ok(file.into())
}

/// Whether the desktop allows it: wlroots compositors and Hyprland do, GNOME and KDE don't.
pub fn available() -> bool {
    Connection::connect_to_env()
        .ok()
        .and_then(|c| registry_queue_init::<State>(&c).ok())
        .is_some_and(|(g, _)| g.contents().clone_list().iter().any(|g| g.interface == "zwp_virtual_keyboard_manager_v1"))
}

/// Ctrl+V, or Ctrl+Shift+V.
pub fn paste(shift: bool) -> Result<(), String> {
    let e = |e: &dyn std::fmt::Display| e.to_string();
    let c = Connection::connect_to_env().map_err(|x| e(&x))?;
    let (globals, mut queue) = registry_queue_init::<State>(&c).map_err(|x| e(&x))?;
    let h = queue.handle();
    let seat: wl_seat::WlSeat = globals.bind(&h, 1..=7, ()).map_err(|x| e(&x))?;
    let manager: Manager = globals.bind(&h, 1..=1, ()).map_err(|_| "this desktop doesn't let apps press keys".to_owned())?;
    let keyboard = manager.create_virtual_keyboard(&seat, &h, ());
    let fd = memfd(KEYMAP).map_err(|x| e(&x))?;
    keyboard.keymap(1, fd.as_fd(), KEYMAP.len() as u32 + 1);
    let mut state = State;
    queue.roundtrip(&mut state).map_err(|x| e(&x))?;
    let start = std::time::Instant::now();
    let mut step = |f: &dyn Fn(u32), pause: u64| -> Result<(), String> {
        f(start.elapsed().as_millis() as u32);
        queue.roundtrip(&mut state).map_err(|x| x.to_string())?;
        std::thread::sleep(Duration::from_millis(pause));
        Ok(())
    };
    // The app has just been told about a new keyboard; some need a moment to read its layout.
    step(&|_| keyboard.modifiers(0, 0, 0, 0), 12)?;
    let mods = 4 | u32::from(shift);
    step(&|t| keyboard.key(t, CTRL, 1), 0)?;
    if shift {
        step(&|t| keyboard.key(t, SHIFT, 1), 0)?;
    }
    step(&|_| keyboard.modifiers(mods, 0, 0, 0), 4)?;
    step(&|t| keyboard.key(t, V, 1), 12)?;
    step(&|t| keyboard.key(t, V, 0), 4)?;
    if shift {
        step(&|t| keyboard.key(t, SHIFT, 0), 0)?;
    }
    step(&|t| keyboard.key(t, CTRL, 0), 0)?;
    step(&|_| keyboard.modifiers(0, 0, 0, 0), 12)?;
    keyboard.destroy();
    queue.roundtrip(&mut state).map_err(|x| e(&x))?;
    Ok(())
}
