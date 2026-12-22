//! Names of the languages Harf can hear.

/// Code, English name, own name.
pub const NAMES: &[(&str, &str, &str)] = &[
    ("af", "Afrikaans", "Afrikaans"),
    ("am", "Amharic", "አማርኛ"),
    ("ar", "Arabic", "العربية"),
    ("as", "Assamese", "অসমীয়া"),
    ("az", "Azerbaijani", "Azərbaycanca"),
    ("ba", "Bashkir", "Башҡортса"),
    ("be", "Belarusian", "Беларуская"),
    ("bg", "Bulgarian", "Български"),
    ("bn", "Bengali", "বাংলা"),
    ("bs", "Bosnian", "Bosanski"),
    ("cs", "Czech", "Čeština"),
    ("da", "Danish", "Dansk"),
    ("de", "German", "Deutsch"),
    ("el", "Greek", "Ελληνικά"),
    ("en", "English", "English"),
    ("es", "Spanish", "Español"),
    ("et", "Estonian", "Eesti"),
    ("fa", "Persian", "فارسی"),
    ("fi", "Finnish", "Suomi"),
    ("fr", "French", "Français"),
    ("gu", "Gujarati", "ગુજરાતી"),
    ("he", "Hebrew", "עברית"),
    ("hi", "Hindi", "हिन्दी"),
    ("hr", "Croatian", "Hrvatski"),
    ("hu", "Hungarian", "Magyar"),
    ("hy", "Armenian", "Հայերեն"),
    ("id", "Indonesian", "Bahasa Indonesia"),
    ("is", "Icelandic", "Íslenska"),
    ("it", "Italian", "Italiano"),
    ("ja", "Japanese", "日本語"),
    ("ka", "Georgian", "ქართული"),
    ("kk", "Kazakh", "Қазақша"),
    ("km", "Khmer", "ខ្មែរ"),
    ("kn", "Kannada", "ಕನ್ನಡ"),
    ("ko", "Korean", "한국어"),
    ("ku", "Kurdish", "Kurdî"),
    ("ky", "Kyrgyz", "Кыргызча"),
    ("lo", "Lao", "ລາວ"),
    ("lt", "Lithuanian", "Lietuvių"),
    ("lv", "Latvian", "Latviešu"),
    ("mk", "Macedonian", "Македонски"),
    ("ml", "Malayalam", "മലയാളം"),
    ("mn", "Mongolian", "Монгол"),
    ("mr", "Marathi", "मराठी"),
    ("ms", "Malay", "Bahasa Melayu"),
    ("my", "Burmese", "မြန်မာ"),
    ("nl", "Dutch", "Nederlands"),
    ("no", "Norwegian", "Norsk"),
    ("or", "Odia", "ଓଡ଼ିଆ"),
    ("pa", "Punjabi", "ਪੰਜਾਬੀ"),
    ("pl", "Polish", "Polski"),
    ("pt", "Portuguese", "Português"),
    ("ro", "Romanian", "Română"),
    ("ru", "Russian", "Русский"),
    ("si", "Sinhala", "සිංහල"),
    ("sk", "Slovak", "Slovenčina"),
    ("sl", "Slovenian", "Slovenščina"),
    ("sq", "Albanian", "Shqip"),
    ("sr", "Serbian", "Српски"),
    ("sv", "Swedish", "Svenska"),
    ("ta", "Tamil", "தமிழ்"),
    ("te", "Telugu", "తెలుగు"),
    ("tg", "Tajik", "Тоҷикӣ"),
    ("th", "Thai", "ไทย"),
    ("tk", "Turkmen", "Türkmençe"),
    ("tr", "Turkish", "Türkçe"),
    ("tt", "Tatar", "Татарча"),
    ("uk", "Ukrainian", "Українська"),
    ("ur", "Urdu", "اردو"),
    ("uz", "Uzbek", "Oʻzbekcha"),
    ("vi", "Vietnamese", "Tiếng Việt"),
    ("yue", "Cantonese", "粵語"),
    ("zh", "Chinese", "中文"),
];

/// `fa-IR` and `uz_cyrillic` without their endings.
pub fn base(code: &str) -> &str {
    code.split(['-', '_']).next().unwrap_or(code)
}
fn entry(code: &str) -> Option<&'static (&'static str, &'static str, &'static str)> {
    NAMES.iter().find(|(c, ..)| c.eq_ignore_ascii_case(base(code)))
}
pub fn english(code: &str) -> &str {
    entry(code).map_or(code, |e| e.1)
}
pub fn own(code: &str) -> &str {
    entry(code).map_or(code, |e| e.2)
}
pub fn known(code: &str) -> bool {
    entry(code).is_some()
}
/// Whether text in this language runs right to left.
pub fn rtl(code: &str) -> bool {
    matches!(base(code), "fa" | "ar" | "he" | "ur")
}
/// A regional code, for Gemini's hints.
pub fn regional(code: &str) -> String {
    if code.contains('-') {
        return code.into();
    }
    let region = match code {
        "en" => "US",
        "fa" => "IR",
        "ar" => "EG",
        "zh" => "CN",
        "ja" => "JP",
        "ko" => "KR",
        "hi" => "IN",
        "bn" => "BD",
        "ur" => "PK",
        "uk" => "UA",
        "cs" => "CZ",
        "da" => "DK",
        "sv" => "SE",
        "el" => "GR",
        "he" => "IL",
        "vi" => "VN",
        "pt" => "BR",
        "et" => "EE",
        "sl" => "SI",
        "sq" => "AL",
        "sr" => "RS",
        "ka" => "GE",
        "hy" => "AM",
        "kk" => "KZ",
        "ta" | "te" | "kn" | "ml" | "mr" | "gu" | "pa" => "IN",
        "ms" => "MY",
        "km" => "KH",
        "lo" => "LA",
        "my" => "MM",
        "be" => "BY",
        "bs" => "BA",
        "am" => "ET",
        "af" => "ZA",
        "si" => "LK",
        "no" => "NO",
        other => return format!("{other}-{}", other.to_uppercase()),
    };
    format!("{code}-{region}")
}

#[cfg(test)]
mod tests {
    #[test]
    fn names_and_regions() {
        assert_eq!(super::english("fa-IR"), "Persian");
        assert_eq!(super::own("uz_cyrillic"), "Oʻzbekcha");
        assert_eq!(super::regional("fa"), "fa-IR");
        assert_eq!(super::regional("fr"), "fr-FR");
        assert_eq!(super::regional("en-GB"), "en-GB");
        assert_eq!(super::english("xx"), "xx");
    }
}
