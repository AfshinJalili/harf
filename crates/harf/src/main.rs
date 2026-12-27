//! Harf: talk, and the words land where the cursor is.
//!
//! One program: `harf` opens the window of the running app, starting it if needed, and
//! `harf <command>` tells it what to do.

mod app;
mod cli;
mod dictation;
mod doctor;
mod gesture;
mod import;
mod insert;
mod platform;
mod scenes;
mod ui;

/// The name the desktop knows Harf by: the .desktop file, the windows, the tray.
pub const APP_ID: &str = "harf";

fn main() {
    // Tune glibc malloc before spawning any threads: cap per-thread arenas (default is 8 * ncpus,
    // trapping tens of MiB across short-lived worker threads) and mmap/munmap temporary buffers
    // >= 128 KiB (such as 34 MiB model files and audio recordings) directly back to the OS on drop.
    #[cfg(all(target_os = "linux", target_env = "gnu"))]
    unsafe {
        libc::mallopt(libc::M_ARENA_MAX, 2);
        libc::mallopt(libc::M_MMAP_THRESHOLD, 128 * 1024);
    }
    let args: Vec<String> = std::env::args().skip(1).collect();
    if args.first().is_some_and(|a| a == harf_core::engine::big::COMMAND) {
        return harf_core::engine::big::serve();
    }
    // Rune's own flags draw the window without a desktop, for tests and pictures.
    if args.iter().any(|a| {
        matches!(
            a.as_str(),
            "--snap" | "--tree" | "--list-scenes" | "--script" | "--frames" | "--video" | "--trace" | "--list-windows" | "--strip"
        )
    }) {
        return scenes::run();
    }
    std::process::exit(cli::run(&args));
}
