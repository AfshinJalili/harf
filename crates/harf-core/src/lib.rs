//! Everything in Harf that needs no window: the speech engines, what happens to the text they
//! give, the word list, the history and the settings.

pub mod audio;
pub mod engine;
pub mod history;
pub mod ipc;
pub mod lang;
pub mod log;
pub mod metrics;
pub mod models;
pub mod paths;
pub mod persian;
pub mod settings;
pub mod stats;
pub mod tidy;
pub mod words;
