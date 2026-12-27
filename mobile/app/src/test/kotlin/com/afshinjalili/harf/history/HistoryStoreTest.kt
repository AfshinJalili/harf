package com.afshinjalili.harf.history

import com.afshinjalili.harf.engine.DictationMode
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
class HistoryStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `records entries newest first, deletes individually, and prunes entries older than 24 hours`() {
        var now = 1_000_000L
        val file = File(tempFolder.root, "history.json")
        val store = HistoryStore(file, clockMillis = { now })

        store.record("اول", appLabel = "Notes", mode = DictationMode.Local)
        now += 1_000L
        store.record("دوم", appLabel = "Chrome", mode = DictationMode.Online)
        now += 1_000L
        store.record("سوم", appLabel = "Harf", mode = DictationMode.Local)
        assertEquals(listOf("سوم", "دوم", "اول"), store.entries.value.map { it.text })

        val thirdId = store.entries.value.first().id
        store.delete(thirdId)
        assertEquals(listOf("دوم", "اول"), store.entries.value.map { it.text })

        now = 1_000_000L + HistoryStore.RETENTION_24_HOURS_MS + 500L
        store.prune()
        assertEquals(listOf("دوم"), store.entries.value.map { it.text })

        val reloaded = HistoryStore(file, clockMillis = { now })
        assertEquals(listOf("دوم"), reloaded.entries.value.map { it.text })

        now += 10_000L
        reloaded.prune()
        assertEquals(emptyList<HistoryEntry>(), reloaded.entries.value)
    }

    @Test
    fun `clear before async initial disk load finishes does not resurrect old entries`() {
        val now = 1_000_000L
        val file = File(tempFolder.root, "history-async.json")
        HistoryStore(file, clockMillis = { now }).record("old text")

        val dispatcher = StandardTestDispatcher()
        val ioScope = TestScope(dispatcher)
        val store = HistoryStore(file, clockMillis = { now }, ioScope = ioScope)
        store.clear()
        ioScope.advanceUntilIdle()

        assertEquals(emptyList<HistoryEntry>(), store.entries.value)
        assertEquals(false, file.exists())
    }

    @Test
    fun `record before async initial disk load merges without wiping persisted history`() {
        var now = 1_000_000L
        val file = File(tempFolder.root, "history-async-merge.json")
        HistoryStore(file, clockMillis = { now }).record("saved earlier")

        now += 1_000L
        val ioScope = TestScope(StandardTestDispatcher())
        val store = HistoryStore(file, clockMillis = { now }, ioScope = ioScope)
        store.record("new entry")
        ioScope.advanceUntilIdle()

        val reloaded = HistoryStore(file, clockMillis = { now })
        assertEquals(listOf("new entry", "saved earlier"), reloaded.entries.value.map { it.text })
    }
}
