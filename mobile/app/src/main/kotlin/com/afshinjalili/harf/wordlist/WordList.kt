package com.afshinjalili.harf.wordlist

import kotlinx.serialization.Serializable

/**
 * One Word list entry: a word or name the user wants spelled as [written], with an optional
 * [spoken] form used for exact replacement in Local mode and as a hint in Online Cleanup.
 */
@Serializable
data class WordListEntry(
    val id: String,
    val written: String,
    val spoken: String = "",
)

/**
 * Applies Local-mode Word list replacements: entries with a non-blank [WordListEntry.spoken] form
 * are replaced longest-first so multi-word phrases win over sub-words. Entries without a spoken
 * form still bias tinyasr's beam search via context biasing.
 */
object LocalWordListReplacer {
    fun apply(text: String, entries: List<WordListEntry>): String {
        if (text.isBlank() || entries.isEmpty()) return text
        val active = entries
            .map { it.spoken.trim() to it.written.trim() }
            .filter { (spoken, written) -> spoken.isNotEmpty() && written.isNotEmpty() }
            .sortedByDescending { (spoken, _) -> spoken.length }
        if (active.isEmpty()) return text

        var result = text
        for ((spoken, written) in active) {
            val pattern = buildBoundaryRegex(spoken)
            result = pattern.replace(result, Regex.escapeReplacement(written))
        }
        return result
    }

    /** Formats Word list terms for tinyasr's native context biasing API. */
    fun contextBiasString(entries: List<WordListEntry>): String? {
        val terms = entries
            .map { it.written.trim() }
            .filter(String::isNotEmpty)
            .distinct()
        return if (terms.isEmpty()) null else terms.joinToString(" ")
    }

    private fun buildBoundaryRegex(spoken: String): Regex {
        val escaped = Regex.escape(spoken)
        return Regex("(?<![\\p{L}\\p{N}_])$escaped(?![\\p{L}\\p{N}_])", RegexOption.IGNORE_CASE)
    }
}
