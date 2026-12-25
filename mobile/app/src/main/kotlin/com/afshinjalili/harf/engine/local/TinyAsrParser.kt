package com.afshinjalili.harf.engine.local

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Parses JSON event arrays returned by `tinyasr_session_push`, `tinyasr_session_finish`, and
 * `tinyasr_file_next`, and assembles committed + open + tail text with tinyasr's `join` rules.
 */
internal object TinyAsrParser {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class WordDto(
        val text: String = "",
        val join: Boolean = false,
        val start: Double = 0.0,
        val end: Double = 0.0,
    )

    @Serializable
    data class EventDto(
        val type: String = "",
        val words: List<WordDto> = emptyList(),
        val open: List<WordDto> = emptyList(),
        val tail: List<WordDto> = emptyList(),
        val lang: String? = null,
        val at: Double = 0.0,
        val p: Double = 0.0,
    )

    fun parseEvents(rawJson: String): List<EventDto> {
        val trimmed = rawJson.trim()
        if (trimmed.length <= 2) return emptyList()
        return runCatching { json.decodeFromString<List<EventDto>>(trimmed) }.getOrDefault(emptyList())
    }

    fun parseFileChunks(rawJson: String): List<WordDto> {
        val trimmed = rawJson.trim()
        if (trimmed.length <= 2) return emptyList()
        val chunks = runCatching { json.decodeFromString<List<List<WordDto>>>(trimmed) }.getOrDefault(emptyList())
        return chunks.flatten()
    }

    fun appendWords(base: StringBuilder, words: List<WordDto>) {
        for (word in words) {
            val text = word.text
            if (text.isEmpty()) continue
            if (text == "\n" || text == "\n\n") {
                if (base.isNotEmpty()) base.append(text)
                continue
            }
            if (base.isNotEmpty() && !word.join) {
                base.append(' ')
            }
            base.append(text)
        }
    }

    fun joinWords(words: List<WordDto>): String = buildString { appendWords(this, words) }

    fun concatText(a: String, b: String, join: Boolean = false): String {
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        return if (join) a + b else "$a $b"
    }

    fun firstJoins(open: List<WordDto>, tail: List<WordDto>): Boolean {
        val first = open.firstOrNull() ?: tail.firstOrNull()
        return first?.join == true
    }
}

/** Mutable transcript state accumulated from a stream of tinyasr session events. */
internal class TranscriptBuffer {
    private val committed = StringBuilder()
    private var openText: String = ""
    private var tailText: String = ""
    private var partialJoin: Boolean = false
    private var tailJoin: Boolean = false
    var detectedLanguage: String? = null
        private set

    fun reset(initialLanguage: String?) {
        committed.clear()
        openText = ""
        tailText = ""
        partialJoin = false
        tailJoin = false
        detectedLanguage = initialLanguage
    }

    fun apply(events: List<TinyAsrParser.EventDto>): Boolean {
        var changed = false
        for (event in events) {
            when (event.type) {
                "commit" -> {
                    TinyAsrParser.appendWords(committed, event.words)
                    changed = true
                }
                "partial" -> {
                    partialJoin = TinyAsrParser.firstJoins(event.open, event.tail)
                    tailJoin = event.tail.firstOrNull()?.join == true
                    openText = TinyAsrParser.joinWords(event.open)
                    tailText = TinyAsrParser.joinWords(event.tail)
                    changed = true
                }
                "replace" -> {
                    committed.clear()
                    TinyAsrParser.appendWords(committed, event.words)
                    openText = ""
                    tailText = ""
                    changed = true
                }
                "language" -> {
                    if (!event.lang.isNullOrBlank()) {
                        detectedLanguage = event.lang
                        changed = true
                    }
                }
            }
        }
        return changed
    }

    fun replaceWithWords(words: List<TinyAsrParser.WordDto>, language: String?) {
        committed.clear()
        TinyAsrParser.appendWords(committed, words)
        openText = ""
        tailText = ""
        partialJoin = false
        if (!language.isNullOrBlank()) detectedLanguage = language
    }

    fun clearOpenPartial() {
        openText = ""
        tailText = ""
        partialJoin = false
    }

    fun unstableTail(): String = tailText

    fun fullText(): String {
        val partial = TinyAsrParser.concatText(openText, tailText, join = tailJoin)
        return TinyAsrParser.concatText(committed.toString(), partial, partialJoin)
    }

    fun committedText(): String = committed.toString().trim()
}
