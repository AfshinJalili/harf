//! Icons, from Lucide (ISC licence, https://lucide.dev), on its grid of 24.

use rune::Icon;

macro_rules! icons {
    ($($name:ident = $body:literal;)*) => {
        $(pub static $name: Icon = Icon {
            name: concat!("harf-", stringify!($name)),
            view: 24.0,
            body: concat!(r#"<g fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">"#, $body, "</g>"),
        };)*
    };
}

icons! {
    HOME = r#"<path d="M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/><path d="M9 21v-7a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v7"/>"#;
    HISTORY = r#"<path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8"/><path d="M3 3v5h5"/><path d="M12 7v5l4 2"/>"#;
    BOOK = r#"<path d="M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H19a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1H6.500a1 1 0 0 1 0-5H20"/><path d="m8 13 4-7 4 7"/><path d="M9.100 11h5.700"/>"#;
    MIC = r#"<path d="M12 19v3"/><path d="M19 10v2a7 7 0 0 1-14 0v-2"/><rect x="9" y="2" width="6" height="13" rx="3"/>"#;
    TEXT = r#"<path d="M15 12h6"/><path d="M15 6h6"/><path d="m3 13 3.553-7.724a.5.5 0 0 1 .894 0L11 13"/><path d="M3 18h18"/><path d="M3.920 11h6.160"/>"#;
    KEYBOARD = r#"<path d="M10 8h.010"/><path d="M12 12h.010"/><path d="M14 8h.010"/><path d="M16 12h.010"/><path d="M18 8h.010"/><path d="M6 8h.010"/><path d="M7 16h10"/><path d="M8 12h.010"/><rect width="20" height="16" x="2" y="4" rx="2"/>"#;
    SLIDERS = r#"<path d="M20 7h-9"/><path d="M14 17H5"/><circle cx="17" cy="17" r="3"/><circle cx="7" cy="7" r="3"/>"#;
    INFO = r#"<circle cx="12" cy="12" r="10"/><path d="M12 16v-4"/><path d="M12 8h.010"/>"#;
    COPY = r#"<rect width="14" height="14" x="8" y="8" rx="2"/><path d="M4 16c-1.100 0-2-.900-2-2V4c0-1.100.900-2 2-2h10c1.100 0 2 .900 2 2"/>"#;
    PASTE = r#"<path d="M11 14h10"/><path d="M16 4h2a2 2 0 0 1 2 2v1.344"/><path d="m17 18 4-4-4-4"/><path d="M8 4H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 1.793-1.113"/><rect x="8" y="2" width="8" height="4" rx="1"/>"#;
    RETRY = r#"<path d="M3 12a9 9 0 0 1 9-9 9.750 9.750 0 0 1 6.740 2.740L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.750 9.750 0 0 1-6.740-2.740L3 16"/><path d="M8 16H3v5"/>"#;
    TRASH = r#"<path d="M3 6h18"/><path d="M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6"/><path d="M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2"/>"#;
    SEARCH = r#"<circle cx="11" cy="11" r="8"/><path d="m21 21-4.300-4.300"/>"#;
    PLUS = r#"<path d="M5 12h14"/><path d="M12 5v14"/>"#;
    CLOSE = r#"<path d="M18 6 6 18"/><path d="m6 6 12 12"/>"#;
    CHECK = r#"<path d="M20 6 9 17l-5-5"/>"#;
    DOWNLOAD = r#"<path d="M12 15V3"/><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><path d="m7 10 5 5 5-5"/>"#;
    LAPTOP = r#"<rect width="18" height="12" x="3" y="4" rx="2"/><path d="M2 20h20"/>"#;
    CLOUD = r#"<path d="M17.500 19H9a7 7 0 1 1 6.710-9h1.790a4.500 4.500 0 1 1 0 9Z"/>"#;
    SPARKLES = r#"<path d="M9.937 15.500A2 2 0 0 0 8.500 14.063l-6.135-1.582a.500.500 0 0 1 0-.962L8.500 9.936A2 2 0 0 0 9.937 8.500l1.582-6.135a.500.500 0 0 1 .963 0L14.063 8.500A2 2 0 0 0 15.500 9.937l6.135 1.581a.500.500 0 0 1 0 .964L15.500 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.500.500 0 0 1-.963 0z"/>"#;
    ALERT = r#"<path d="m21.730 18-8-14a2 2 0 0 0-3.480 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 0 0 1.730-3"/><path d="M12 9v4"/><path d="M12 17h.010"/>"#;
    CHEVRON = r#"<path d="m6 9 6 6 6-6"/>"#;
    FORWARD = r#"<path d="M5 12h14"/><path d="m12 5 7 7-7 7"/>"#;
    BACK = r#"<path d="M19 12H5"/><path d="m12 19-7-7 7-7"/>"#;
    WINDOW = r#"<rect x="2" y="4" width="20" height="16" rx="2"/><path d="M2 9h20"/>"#;
    POWER = r#"<path d="M12 2v10"/><path d="M18.400 6.600a9 9 0 1 1-12.770.040"/>"#;
    GLOBE = r#"<circle cx="12" cy="12" r="10"/><path d="M12 2a14.500 14.500 0 0 0 0 20 14.500 14.500 0 0 0 0-20"/><path d="M2 12h20"/>"#;
    KEY = r#"<path d="m15.500 7.500 2.300 2.300a1 1 0 0 0 1.400 0l2.100-2.100a1 1 0 0 0 0-1.400L19 4"/><path d="m21 2-9.600 9.600"/><circle cx="7.500" cy="15.500" r="5.500"/>"#;
    LINK = r#"<path d="M15 3h6v6"/><path d="M10 14 21 3"/><path d="M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6"/>"#;
}
