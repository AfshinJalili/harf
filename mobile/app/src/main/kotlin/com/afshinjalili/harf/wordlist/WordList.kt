package com.afshinjalili.harf.wordlist

import java.util.Locale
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
 * Applies Local-mode Word list replacements in a single pass: entries with a non-blank
 * [WordListEntry.spoken] form are matched longest-first so multi-word phrases win over sub-words
 * without one entry's output being re-rewritten by another entry. Entries without a spoken form
 * still bias tinyasr's beam search via context biasing.
 */
object LocalWordListReplacer {
    fun apply(text: String, entries: List<WordListEntry>): String {
        if (text.isBlank() || entries.isEmpty()) return text
        val active = entries
            .map { it.spoken.trim() to it.written.trim() }
            .filter { (spoken, written) -> spoken.isNotEmpty() && written.isNotEmpty() }
            .sortedByDescending { (spoken, _) -> spoken.length }
        if (active.isEmpty()) return text

        val lookup = LinkedHashMap<String, String>(active.size)
        val alternatives = ArrayList<String>(active.size)
        for ((spoken, written) in active) {
            val key = spoken.lowercase(Locale.ROOT)
            if (lookup.putIfAbsent(key, written) == null) {
                alternatives.add(Regex.escape(spoken))
            }
        }
        val combined = Regex(
            "(?<![\\p{L}\\p{N}_])(?:${alternatives.joinToString("|")})(?![\\p{L}\\p{N}_])",
            RegexOption.IGNORE_CASE,
        )
        return combined.replace(text) { match ->
            lookup[match.value.lowercase(Locale.ROOT)] ?: match.value
        }
    }

    /** Formats Word list terms for tinyasr's native context biasing API. */
    fun contextBiasString(entries: List<WordListEntry>): String? {
        val terms = entries
            .map { it.written.trim() }
            .filter(String::isNotEmpty)
            .distinct()
        return if (terms.isEmpty()) null else terms.joinToString(" ")
    }
}
