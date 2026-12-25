//! Combines tinyasr and tinylid into one static archive so both share one copy of std,
//! allocator and panic runtime while exporting their `#[no_mangle]` C APIs unchanged.

extern crate tinyasr;
extern crate tinylid;
