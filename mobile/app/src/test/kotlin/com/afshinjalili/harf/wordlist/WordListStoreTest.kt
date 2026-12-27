package com.afshinjalili.harf.wordlist

import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class WordListStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `persists add update delete, builds context bias string, and applies longest spoken phrase first`() {
        val file = File(tempFolder.root, "word_list.json")
        val store = WordListStore(file)

        store.add(written = "Harf", spoken = "حرف")
        store.add(written = "Claude Opus", spoken = "کلود اوپوس")
        store.add(written = "Claude", spoken = "کلود")

        val reloaded = WordListStore(file)
        assertEquals(3, reloaded.current().size)
        assertEquals("Claude Claude Opus Harf", LocalWordListReplacer.contextBiasString(reloaded.current()))

        val replaced = LocalWordListReplacer.apply(
            "با کلود اوپوس و کلود برای حرف کار می‌کنیم",
            reloaded.current(),
        )
        assertEquals("با Claude Opus و Claude برای Harf کار می‌کنیم", replaced)

        val harfId = reloaded.current().first { it.written == "Harf" }.id
        reloaded.update(harfId, written = "Harf Mobile", spoken = "حرف")
        assertEquals("Harf Mobile", LocalWordListReplacer.apply("حرف", reloaded.current()))

        reloaded.delete(harfId)
        assertEquals(2, reloaded.current().size)
    }

    @Test
    fun `single-pass replacement prevents cascading rewrites`() {
        val entries = listOf(
            WordListEntry("1", written = "Alpha Beta", spoken = "alpha"),
            WordListEntry("2", written = "Gamma", spoken = "beta"),
        )
        assertEquals("Alpha Beta and Gamma", LocalWordListReplacer.apply("alpha and beta", entries))
    }

    @Test
    fun `async add before initial disk load preserves existing persisted entries`() {
        val file = File(tempFolder.root, "word_list_async.json")
        WordListStore(file).add(written = "Harf", spoken = "حرف")

        val ioScope = TestScope(StandardTestDispatcher())
        val store = WordListStore(file, ioScope = ioScope)
        store.add(written = "TinyASR", spoken = "تاینی")
        ioScope.advanceUntilIdle()

        val reloaded = WordListStore(file)
        assertEquals(setOf("Harf", "TinyASR"), reloaded.current().map { it.written }.toSet())
    }
}
