//! Whether Harf starts with the desktop: an XDG autostart entry, written by Rune.

fn options() -> rune::LoginItemOptions {
    rune::LoginItemOptions::new().app_id(crate::APP_ID).display_name("Harf").arg("--background")
}
pub fn set(on: bool) {
    if let Err(e) = rune::login_item::set_enabled_with(on, &options()) {
        harf_core::log!("launch at login: {e:?}");
    }
}
