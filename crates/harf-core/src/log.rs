//! A small log of what happened and how long it took. It never holds what was said.

use std::io::Write;
use std::sync::Mutex;

static FILE: Mutex<Option<std::fs::File>> = Mutex::new(None);
const MAX: u64 = 1 << 20;

pub fn path() -> std::path::PathBuf {
    crate::paths::state().join("harf.log")
}

pub fn write(line: &str) {
    use std::os::unix::fs::OpenOptionsExt;
    if std::env::var_os("HARF_LOG_STDERR").is_some() {
        eprintln!("{line}");
    }
    let Ok(mut file) = FILE.lock() else { return };
    if file.is_none() {
        let path = path();
        let _ = crate::paths::private_dir(path.parent().unwrap_or(&path));
        if std::fs::metadata(&path).is_ok_and(|m| m.len() > MAX) {
            let _ = std::fs::rename(&path, path.with_extension("log.1"));
        }
        *file = std::fs::OpenOptions::new()
            .create(true)
            .append(true)
            .mode(0o600)
            .open(&path)
            .ok();
    }
    if let Some(f) = file.as_mut() {
        let _ = writeln!(f, "{} {line}", stamp(crate::paths::now_ms()));
    }
}

/// `2026-12-22 04:51:07.123` in local time.
pub fn stamp(ms: u64) -> String {
    let t = local(ms);
    format!(
        "{:04}-{:02}-{:02} {:02}:{:02}:{:02}.{:03}",
        t.tm_year + 1900,
        t.tm_mon + 1,
        t.tm_mday,
        t.tm_hour,
        t.tm_min,
        t.tm_sec,
        ms % 1000
    )
}

/// The local calendar time of a moment.
pub fn local(ms: u64) -> libc::tm {
    let secs = (ms / 1000) as libc::time_t;
    let mut tm: libc::tm = unsafe { std::mem::zeroed() };
    unsafe { libc::localtime_r(&secs, &mut tm) };
    tm
}

#[macro_export]
macro_rules! log {
    ($($t:tt)*) => { $crate::log::write(&format!($($t)*)) };
}
