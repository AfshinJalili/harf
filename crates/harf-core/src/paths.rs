//! Where Harf keeps things. `HARF_HOME` puts all of it under one folder, for tests and trials.

use std::io::Write;
use std::path::{Path, PathBuf};

fn xdg(var: &str, fallback: &str) -> PathBuf {
    if let Some(home) = std::env::var_os("HARF_HOME").filter(|v| !v.is_empty()) {
        return PathBuf::from(home).join(fallback.rsplit('/').next().unwrap_or(fallback));
    }
    let base = std::env::var_os(var).map(PathBuf::from).filter(|p| p.is_absolute()).unwrap_or_else(|| home().join(fallback));
    base.join("harf")
}

pub fn home() -> PathBuf {
    std::env::var_os("HOME").map_or_else(|| PathBuf::from("/"), PathBuf::from)
}
/// Settings, the word list, the API key.
pub fn config() -> PathBuf {
    xdg("XDG_CONFIG_HOME", ".config")
}
/// History, statistics and the log.
pub fn state() -> PathBuf {
    xdg("XDG_STATE_HOME", ".local/state")
}
/// Speech models.
pub fn data() -> PathBuf {
    xdg("XDG_DATA_HOME", ".local/share")
}
/// The control socket.
pub fn runtime() -> PathBuf {
    if let Some(home) = std::env::var_os("HARF_HOME").filter(|v| !v.is_empty()) {
        return PathBuf::from(home).join("run");
    }
    std::env::var_os("XDG_RUNTIME_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|| std::env::temp_dir().join(format!("harf-{}", unsafe { libc::getuid() })))
        .join("harf")
}

/// Makes a folder only its owner can open.
pub fn private_dir(dir: &Path) -> std::io::Result<()> {
    use std::os::unix::fs::DirBuilderExt;
    std::fs::DirBuilder::new().recursive(true).mode(0o700).create(dir)
}

/// Replaces `file` in one step, so a reader or a crash never sees half of it. Only the owner can
/// read it. A symlink keeps pointing where it did: people keep their settings in dotfiles.
pub fn write_atomic(file: &Path, data: &[u8]) -> std::io::Result<()> {
    use std::os::unix::fs::OpenOptionsExt;
    use std::sync::atomic::{AtomicU64, Ordering};
    static SEQ: AtomicU64 = AtomicU64::new(0);
    let file = std::fs::canonicalize(file).unwrap_or_else(|_| file.to_path_buf());
    let dir = file.parent().unwrap_or(Path::new("/"));
    private_dir(dir)?;
    let name = file.file_name().unwrap_or_default().to_string_lossy();
    let seq = SEQ.fetch_add(1, Ordering::Relaxed);
    let tmp = dir.join(format!(".{name}.{}.{seq}.tmp", std::process::id()));
    let result = (|| {
        let mut f = std::fs::OpenOptions::new().write(true).create(true).truncate(true).mode(0o600).open(&tmp)?;
        f.write_all(data)?;
        f.sync_data()?;
        std::fs::rename(&tmp, &file)
    })();
    if result.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    result
}

/// Gives free heap pages back to the OS so long-running processes stay small at rest.
pub fn reclaim_memory() {
    #[cfg(all(target_os = "linux", target_env = "gnu"))]
    unsafe {
        libc::malloc_trim(0);
    }
}

/// Milliseconds since 1970.
pub fn now_ms() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_millis() as u64)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn write_atomic_handles_concurrent_writers() {
        let dir = tempfile::tempdir().unwrap();
        let target = dir.path().join("settings.json");
        std::thread::scope(|s| {
            for i in 0..8usize {
                let p = target.clone();
                s.spawn(move || {
                    for j in 0..25usize {
                        let payload = format!(r#"{{"t":{i},"n":{j}}}"#);
                        write_atomic(&p, payload.as_bytes()).unwrap();
                    }
                });
            }
        });
        let final_text = std::fs::read_to_string(&target).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&final_text).unwrap();
        assert!(parsed.is_object());
        // No leftover temp files.
        let leftovers: Vec<_> =
            std::fs::read_dir(dir.path()).unwrap().flatten().filter(|e| e.file_name().to_string_lossy().ends_with(".tmp")).collect();
        assert!(leftovers.is_empty(), "leftover tmp files: {leftovers:?}");
    }
}
