package com.afshinjalili.harf.engine

import kotlinx.coroutines.flow.Flow

/** The user's chosen Engine. Local is the default. */
enum class DictationMode {
    Local,
    Online,
}

/**
 * Language preference for recognition. [Auto] detects automatically across the user's enabled
 * spoken languages; specific values lock recognition to one language.
 */
enum class DictationLanguage(
    val tinyasrCode: String?,
    val bcp47Hints: List<String>,
    val chipLabel: String,
    val nativeName: String,
    val englishName: String,
) {
    Auto(
        tinyasrCode = null,
        bcp47Hints = listOf("fa-IR", "en-US"),
        chipLabel = "Auto",
        nativeName = "Auto",
        englishName = "Auto",
    ),
    Persian(
        tinyasrCode = "fa",
        bcp47Hints = listOf("fa-IR"),
        chipLabel = "فارسی",
        nativeName = "فارسی",
        englishName = "Persian",
    ),
    English(
        tinyasrCode = "en",
        bcp47Hints = listOf("en-US"),
        chipLabel = "EN",
        nativeName = "English",
        englishName = "English",
    ),
    Turkish(
        tinyasrCode = "tr",
        bcp47Hints = listOf("tr-TR"),
        chipLabel = "TR",
        nativeName = "Türkçe",
        englishName = "Turkish",
    ),
    Azerbaijani(
        tinyasrCode = "az",
        bcp47Hints = listOf("az-AZ"),
        chipLabel = "AZ",
        nativeName = "Azərbaycan",
        englishName = "Azerbaijani",
    ),
    Arabic(
        tinyasrCode = "ar",
        bcp47Hints = listOf("ar-SA"),
        chipLabel = "AR",
        nativeName = "العربية",
        englishName = "Arabic",
    ),
    German(
        tinyasrCode = "de",
        bcp47Hints = listOf("de-DE"),
        chipLabel = "DE",
        nativeName = "Deutsch",
        englishName = "German",
    ),
    French(
        tinyasrCode = "fr",
        bcp47Hints = listOf("fr-FR"),
        chipLabel = "FR",
        nativeName = "Français",
        englishName = "French",
    ),
    Spanish(
        tinyasrCode = "es",
        bcp47Hints = listOf("es-ES"),
        chipLabel = "ES",
        nativeName = "Español",
        englishName = "Spanish",
    ),
    Italian(
        tinyasrCode = "it",
        bcp47Hints = listOf("it-IT"),
        chipLabel = "IT",
        nativeName = "Italiano",
        englishName = "Italian",
    ),
    Portuguese(
        tinyasrCode = "pt",
        bcp47Hints = listOf("pt-PT"),
        chipLabel = "PT",
        nativeName = "Português",
        englishName = "Portuguese",
    );

    companion object {
        val DEFAULT_SPOKEN: List<DictationLanguage> = listOf(Persian, English)
        val ALL_SPOKEN: List<DictationLanguage> = listOf(
            Persian,
            English,
            Turkish,
            Azerbaijani,
            Arabic,
            German,
            French,
            Spanish,
            Italian,
            Portuguese,
        )

        fun normalizeSpoken(languages: Collection<DictationLanguage>): List<DictationLanguage> {
            val filtered = ALL_SPOKEN.filter { it in languages }
            return filtered.ifEmpty { DEFAULT_SPOKEN }
        }

        fun effectiveBcp47Hints(
            selected: DictationLanguage,
            spoken: List<DictationLanguage> = DEFAULT_SPOKEN,
        ): List<String> = if (selected == Auto) {
            normalizeSpoken(spoken).flatMap { it.bcp47Hints }.distinct()
        } else {
            selected.bcp47Hints
        }
    }
}

/** Which post-speech pass is running before Insertion. */
enum class FinishingPhase {
    Inserting,
    SecondPass,
    Cleanup,
}

/**
 * What turns audio into text. No Android types, so the Local engine (tinyasr) and the Online engine
 * (Gemini) implement it cleanly behind one contract.
 */
fun interface Engine {
    /**
     * Transcribes [audio], 16 kHz mono 16-bit PCM frames. While the audio flows it emits
     * [EngineEvent.Partial] (and optionally [EngineEvent.Level] / [EngineEvent.ActiveEngine]);
     * when the audio completes it emits one [EngineEvent.Final] and completes. A failure, its own
     * or the audio's, is thrown from the flow, never swallowed.
     */
    fun transcribe(audio: Flow<ShortArray>): Flow<EngineEvent>
}

sealed interface EngineEvent {
    /** Which Engine is handling this Dictation, and whether Online fell back to Local. */
    data class ActiveEngine(val mode: DictationMode, val fellBackToLocal: Boolean = false) : EngineEvent

    /** Normalized microphone level in [0f, 1f] for the Bubble and Card level wave. */
    data class Level(val value: Float) : EngineEvent

    /** The Partial text so far, whole: each one replaces the last. */
    data class Partial(
        val text: String,
        val unstableTail: String = "",
        val detectedLanguage: String? = null,
    ) : EngineEvent

    /** Signals the Second pass (Local) or Cleanup (Online) while finishing. */
    data class Phase(val phase: FinishingPhase) : EngineEvent

    /** The Final text of the Dictation. */
    data class Final(val text: String) : EngineEvent
}

/** Thrown by the Local engine when no Speech model is installed on the phone. */
class SpeechModelMissingException : IllegalStateException("Speech model is not installed")

/** Thrown by the Online engine when no Gemini API key has been saved. */
class ApiKeyMissingException : IllegalStateException("Gemini API key is missing")

/** Thrown by the Online engine when Gemini rejects the configured API key (401/403). */
class ApiKeyInvalidException : IllegalStateException("Gemini API key was rejected")

/** Thrown by the Online engine when Gemini quota is exhausted (429). */
class QuotaExceededException : IllegalStateException("Gemini API quota exceeded")

/** Thrown by the Online engine when the phone is offline and no Local fallback is available. */
class OfflineEngineException : IllegalStateException("No network connection")
