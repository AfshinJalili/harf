// Written by packaging/catalog.py from the files themselves; don't edit by hand.

const HOME: &str = "https://raw.githubusercontent.com/dkaraush/tinyasr/27a9038d667b49350b529dfcadb45c210f98be75/models/";
/// Has the same bytes, for the models marked `mirrored`.
const MIRROR: &str = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/444b8ff30da9237f4b0e9532bf483d158dde40cb/models/";

/// Hears whether someone is talking.
pub const VAD: Model = Model { id: "voice", file: "silero_vad.onnx", langs: &[], size: 1936861, mirrored: true, sha256: "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", url: "" };
/// Hears which language it is.
pub const LID: Model = Model { id: "languages", file: "tinylid.bin", langs: &[], size: 3878012, mirrored: false, sha256: "3c5a84e8ef21c8245f07a9fe1f3ea2c0bf1366b2a2db7ecc26668d491ecf8e79", url: "" };

pub const ALL: &[Model] = &[
    Model { id: "en-ru-uk", file: "en-ru-uk.tzf", langs: &["en", "ru", "uk"], size: 33400935, mirrored: true, sha256: "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", url: "" },
    Model { id: "en-fa", file: "en-fa.tzf", langs: &["en", "fa"], size: 30111631, mirrored: true, sha256: "026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411", url: "" },
    Model { id: "fa", file: "fa.tzf", langs: &["fa"], size: 35815700, mirrored: false, sha256: "aaec798b1752cac92070a21f76ade1eb5773d118990345006f92891978a81514", url: "" },
    Model { id: "en-es-it-pt", file: "en-es-it-pt.tzf", langs: &["en", "es", "it", "pt"], size: 32201841, mirrored: true, sha256: "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20", url: "" },
    Model { id: "fr-de", file: "fr-de.tzf", langs: &["fr", "de"], size: 32274593, mirrored: true, sha256: "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226", url: "" },
    Model { id: "ar", file: "ar.tzf", langs: &["ar"], size: 31288207, mirrored: false, sha256: "5fe1ead077de58c3ad899b9ca8f25bf64797872ca8f8a380d41a8ed927e8cbb4", url: "" },
    Model { id: "tr-az", file: "tr-az.tzf", langs: &["tr", "az"], size: 31313514, mirrored: false, sha256: "84120b4649fa4d0d44888ef149d03cac9e4cdfd895d3dd17739f07cc63c85f67", url: "" },
    Model { id: "hi-mr-ur", file: "hi-mr-ur.tzf", langs: &["hi", "mr", "ur"], size: 31845599, mirrored: false, sha256: "5f537351717b1770462a9d5b5c073e02a8f861b7610afcf517f7b7127cff3840", url: "" },
    Model { id: "zh", file: "zh.tzf", langs: &["zh"], size: 37248441, mirrored: false, sha256: "5c381dab6ed388ac485c957835e3fe0d67edaebf00c98163b0666dabab478eea", url: "" },
    Model { id: "ja", file: "ja.tzf", langs: &["ja"], size: 38764152, mirrored: true, sha256: "a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7", url: "" },
    Model { id: "ko", file: "ko.tzf", langs: &["ko"], size: 37771646, mirrored: true, sha256: "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0", url: "" },
    Model { id: "pl-cs-sk", file: "pl-cs-sk.tzf", langs: &["pl", "cs", "sk"], size: 31813790, mirrored: false, sha256: "571550b959e5214de3d8426db75cf108eda63bb532795200c32f0838fbb91849", url: "" },
    Model { id: "nl-sv-no-da-is-af", file: "nl-sv-no-da-is-af.tzf", langs: &["nl", "sv", "no", "da", "is", "af"], size: 38278216, mirrored: true, sha256: "f3953e13b986071c11fc333ae6d9ca973fc0a67e9364fb5203e4ac7082e8d234", url: "" },
    Model { id: "id-ms", file: "id-ms.tzf", langs: &["id", "ms"], size: 31307751, mirrored: false, sha256: "6182c427226c7ac59e92690fb86cde8414eba8ecb41af1d048bfb19d0e552756", url: "" },
    Model { id: "vi", file: "vi.tzf", langs: &["vi"], size: 36794081, mirrored: false, sha256: "3181dd5e2382c447fb09e204b90dd43f5cf93d44dab32ee20bb2b162cee139bb", url: "" },
    Model { id: "am", file: "am.tzf", langs: &["am"], size: 36730123, mirrored: true, sha256: "51a75b6df8bdc1b1d220015c5a9849499dfe63b8e1c59b7e9d4fa5777f6bb827", url: "" },
    Model { id: "be", file: "be.tzf", langs: &["be"], size: 36771925, mirrored: true, sha256: "550c75a2e67f7d9a8f9a294a30d174ea3d4e6823035ce7905581f034c406f744", url: "" },
    Model { id: "bg-sr-hr-bs-sl-mk", file: "bg-sr-hr-bs-sl-mk.tzf", langs: &["bg", "sr", "hr", "bs", "sl", "mk"], size: 36792926, mirrored: false, sha256: "633afa5ce0d5f8395bf340c40d74135e8c688e9039d7a29b2f3793ceb1fe55a9", url: "" },
    Model { id: "bn", file: "bn.tzf", langs: &["bn"], size: 35834382, mirrored: true, sha256: "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791", url: "" },
    Model { id: "el", file: "el.tzf", langs: &["el"], size: 35845004, mirrored: true, sha256: "d3f8672c1908d2bcc34c92ee33b32ea89deea0c0e94559b923d5b4a7f3cc2361", url: "" },
    Model { id: "en-km", file: "en-km.tzf", langs: &["en", "km"], size: 30127841, mirrored: true, sha256: "3c967ecf85208ef859f8610084df306b844f01a82f072aeda1413f960774d590", url: "" },
    Model { id: "gu-bn-pa-si-or-as", file: "gu-bn-pa-si-or-as.tzf", langs: &["gu", "bn", "pa", "si", "or", "as"], size: 38290793, mirrored: true, sha256: "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d", url: "" },
    Model { id: "he", file: "he.tzf", langs: &["he"], size: 37799563, mirrored: true, sha256: "dcda824d137c690816796803af6dfccaab82beb3a1d9387e446803b12aa2d365", url: "" },
    Model { id: "hu-fi-et", file: "hu-fi-et.tzf", langs: &["hu", "fi", "et"], size: 37774766, mirrored: true, sha256: "1a9748a89206e1dd0d34111d36e9c26e6ce81118da9258287601adcaaebca353", url: "" },
    Model { id: "ka-hy", file: "ka-hy.tzf", langs: &["ka", "hy"], size: 36813389, mirrored: true, sha256: "28977ea8f4dae34968e1bc8f717dc8c34773fdbad97e5991c4fa369e22e5d73b", url: "" },
    Model { id: "kk-ky", file: "kk-ky.tzf", langs: &["kk", "ky"], size: 37766871, mirrored: false, sha256: "8cebf29c2f128fbbeed46a93681f47303dc80d0418a723671ba56fe2c2da1f06", url: "" },
    Model { id: "ku", file: "ku.tzf", langs: &["ku"], size: 36787172, mirrored: false, sha256: "9036cad19914bbdef6e57e75632c397bfea8a38fa2c247ac07098deb73e4b04a", url: "" },
    Model { id: "lt-lv", file: "lt-lv.tzf", langs: &["lt", "lv"], size: 36807639, mirrored: true, sha256: "908d833e27a77289c20ff114b9567e45836d33eb7b79af037df649906b7d6991", url: "" },
    Model { id: "mn", file: "mn.tzf", langs: &["mn"], size: 36715471, mirrored: true, sha256: "4ad0c074a4996f2e7de27a96504b5967fb53dc218b1c701c7c7b34d87f50f295", url: "" },
    Model { id: "my", file: "my.tzf", langs: &["my"], size: 35838550, mirrored: true, sha256: "d0deec7b8c745e5f66424c3b98e745d300b0c5f881372a040216dfcbdffda7ce", url: "" },
    Model { id: "ro-sq", file: "ro-sq.tzf", langs: &["ro", "sq"], size: 36809390, mirrored: true, sha256: "3ded1e7a2330cf38ebabbf1521d90f91ab6f3c32fbf01be009910fc190546d91", url: "" },
    Model { id: "ta-te-kn-ml", file: "ta-te-kn-ml.tzf", langs: &["ta", "te", "kn", "ml"], size: 38749394, mirrored: true, sha256: "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853", url: "" },
    Model { id: "tg", file: "tg.tzf", langs: &["tg"], size: 36742404, mirrored: false, sha256: "33eaf337b15c98673606e8865be06aa5847c329aed16fd623ac80cdf46592785", url: "" },
    Model { id: "th-lo", file: "th-lo.tzf", langs: &["th", "lo"], size: 36804890, mirrored: false, sha256: "eb8454822468b5d6b84846cd51ad92b1714278d435cefb818f8b43de68916e5c", url: "" },
    Model { id: "tk", file: "tk.tzf", langs: &["tk"], size: 36778359, mirrored: true, sha256: "17c8a03f92f6a80f3d20536fea81b685b8fe801f7b2226c767cf0f27fb27c967", url: "" },
    Model { id: "tt-ba", file: "tt-ba.tzf", langs: &["tt", "ba"], size: 37754690, mirrored: false, sha256: "ef115fb5378a2dfed47504c39383fb64a57561fdc417044e1732a2959b7feb7c", url: "" },
    Model { id: "uz", file: "uz.tzf", langs: &["uz"], size: 34192850, mirrored: false, sha256: "525696fb30a35ca5adb5615faec55553f451b9c2aa5401b33fa15bec2ae833b6", url: "" },
    Model { id: "yue", file: "yue.tzf", langs: &["yue"], size: 39728127, mirrored: true, sha256: "8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e", url: "" },
];
