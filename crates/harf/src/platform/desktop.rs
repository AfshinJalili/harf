//! Which desktop this is, and its focused window.

use std::io::{Read, Write};
use std::os::unix::net::UnixStream;
use std::time::Duration;

use serde_json::Value;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Desktop {
    Hyprland,
    Sway,
    /// Another Wayland compositor.
    Wayland,
    X11,
    None,
}

pub fn desktop() -> Desktop {
    let has = |v: &str| std::env::var_os(v).is_some_and(|s| !s.is_empty());
    if !has("WAYLAND_DISPLAY") {
        return if has("DISPLAY") { Desktop::X11 } else { Desktop::None };
    }
    if has("HYPRLAND_INSTANCE_SIGNATURE") {
        Desktop::Hyprland
    } else if has("SWAYSOCK") {
        Desktop::Sway
    } else {
        Desktop::Wayland
    }
}

/// Whether shortcuts here come from the desktop's portal, which has no bare modifiers.
pub fn portal() -> bool {
    matches!(desktop(), Desktop::Wayland | Desktop::X11)
}

/// Whether something can float above the windows without being one: the wlr layer shell.
pub fn floats() -> bool {
    use wayland_client::globals::{GlobalListContents, registry_queue_init};
    use wayland_client::protocol::wl_registry::{Event, WlRegistry};
    use wayland_client::{Connection, Dispatch, QueueHandle};
    struct Nobody;
    impl Dispatch<WlRegistry, GlobalListContents> for Nobody {
        fn event(_: &mut Self, _: &WlRegistry, _: Event, _: &GlobalListContents, _: &Connection, _: &QueueHandle<Self>) {}
    }
    if desktop() != Desktop::Wayland {
        return true;
    }
    let Ok(c) = Connection::connect_to_env() else { return true };
    let Ok((globals, _)) = registry_queue_init::<Nobody>(&c) else { return true };
    globals.contents().with_list(|l| l.iter().any(|g| g.interface == "zwlr_layer_shell_v1"))
}

/// The focused window.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Window {
    /// Empty when no window has the focus.
    pub id: String,
    pub class: String,
    pub title: String,
}

/// Hyprland's answer to a command, over its socket.
pub fn hyprland(command: &str) -> Option<String> {
    let dir = hyprland_dir()?;
    let mut s = UnixStream::connect(dir.join(".socket.sock")).ok()?;
    s.set_read_timeout(Some(Duration::from_secs(1))).ok()?;
    s.write_all(command.as_bytes()).ok()?;
    let mut out = String::new();
    s.read_to_string(&mut out).ok()?;
    Some(out)
}
pub fn hyprland_dir() -> Option<std::path::PathBuf> {
    let runtime = std::env::var_os("XDG_RUNTIME_DIR")?;
    let id = std::env::var_os("HYPRLAND_INSTANCE_SIGNATURE").filter(|v| !v.is_empty())?;
    Some(std::path::PathBuf::from(runtime).join("hypr").join(id))
}

/// Sway's answer to a message of a kind, over its socket.
pub fn sway(kind: u32, payload: &str) -> Option<Value> {
    let mut s = UnixStream::connect(std::env::var_os("SWAYSOCK")?).ok()?;
    s.set_read_timeout(Some(Duration::from_secs(1))).ok()?;
    let mut m = b"i3-ipc".to_vec();
    m.extend((payload.len() as u32).to_ne_bytes());
    m.extend(kind.to_ne_bytes());
    m.extend(payload.as_bytes());
    s.write_all(&m).ok()?;
    let mut head = [0; 14];
    s.read_exact(&mut head).ok()?;
    let len = u32::from_ne_bytes([head[6], head[7], head[8], head[9]]) as usize;
    let mut body = vec![0; len.min(64 << 20)];
    s.read_exact(&mut body).ok()?;
    serde_json::from_slice(&body).ok()
}

fn focused(node: &Value) -> Option<&Value> {
    if node["focused"] == true {
        return Some(node);
    }
    ["nodes", "floating_nodes"].iter().flat_map(|k| node[k].as_array().into_iter().flatten()).find_map(focused)
}

/// None when this desktop can't be asked.
pub fn focused_window() -> Option<Window> {
    let text = |v: &Value| v.as_str().unwrap_or_default().to_owned();
    match desktop() {
        Desktop::Hyprland => {
            let w: Value = serde_json::from_str(&hyprland("j/activewindow")?).ok()?;
            Some(Window { id: text(&w["address"]), class: text(&w["class"]), title: text(&w["title"]) })
        }
        Desktop::Sway => {
            let tree = sway(4, "")?;
            // A focused empty workspace is no window: it has no process.
            let w = focused(&tree).filter(|n| n["pid"].is_number());
            Some(w.map_or_else(Window::default, |n| Window {
                id: n["id"].to_string(),
                class: n["app_id"].as_str().or_else(|| n["window_properties"]["class"].as_str()).unwrap_or_default().into(),
                title: text(&n["name"]),
            }))
        }
        _ => None,
    }
}

/// Terminals paste with Ctrl+Shift+V.
pub fn is_terminal(class: &str) -> bool {
    const NAMES: &[&str] = &[
        "alacritty",
        "kitty",
        "foot",
        "ghostty",
        "wezterm",
        "konsole",
        "gnome-terminal",
        "org.gnome.console",
        "xterm",
        "tilix",
        "terminator",
        "ptyxis",
        "com.raggesilver.blackbox",
        "st-256color",
        "urxvt",
        "warp",
    ];
    let class = class.to_lowercase();
    class == "rio" || class == "st" || NAMES.iter().any(|n| class.contains(n))
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn finds_the_focused_node() {
        let tree = json!({"focused": false, "nodes": [{"focused": false, "floating_nodes": [{"focused": true, "id": 7, "pid": 1}]}]});
        assert_eq!(focused(&tree).unwrap()["id"], 7);
        assert!(focused(&json!({"focused": false})).is_none());
    }
    #[test]
    fn knows_terminals() {
        assert!(is_terminal("com.mitchellh.ghostty") && is_terminal("Alacritty") && is_terminal("foot"));
        assert!(!is_terminal("firefox") && !is_terminal("com.example.studio"));
    }
}
