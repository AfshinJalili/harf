package com.afshinjalili.harf.history

import com.afshinjalili.harf.engine.DictationMode
import com.afshinjalili.harf.io.writeTextAtomically
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * One Final text saved in History: kept on the phone for 24 hours so a failed Insertion is never lost.
 */
@Serializable
data class HistoryEntry(
    val id: String,
    val text: String,
    val timestampMillis: Long,
    val appLabel: String = "",
    val mode: DictationMode = DictationMode.Local,
)

/**
 * Single owner of Harf's 24-hour local History store. Automatically prunes expired entries on load,
 * on every write, and via [prune]. Supports deleting individual items as well as clearing all.
 */
class HistoryStore(
    private val storageFile: File,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val retentionMillis: Long = RETENTION_24_HOURS_MS,
    private val ioScope: CoroutineScope? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val stateLock = Any()
    private val diskLock = Any()
    private var loadedFromDisk = false
    private val deletedBeforeLoad = mutableSetOf<String>()
    private val mutableEntries = MutableStateFlow(emptyList<HistoryEntry>())
    val entries: StateFlow<List<HistoryEntry>> = mutableEntries.asStateFlow()
    private val loadJob: Job?

    init {
        if (ioScope != null) {
            loadJob = ioScope.launch {
                val loaded = synchronized(diskLock) { loadFromDisk() }
                synchronized(stateLock) {
                    if (!loadedFromDisk) {
                        val validLoaded = pruneList(loaded).filterNot { it.id in deletedBeforeLoad }
                        val early = mutableEntries.value
                        val merged = if (early.isEmpty()) {
                            validLoaded
                        } else {
                            pruneList(early + validLoaded).distinctBy { it.id }.take(MAX_ENTRIES)
                        }
                        mutableEntries.value = merged
                        deletedBeforeLoad.clear()
                        loadedFromDisk = true
                    }
                }
            }
        } else {
            loadJob = null
            mutableEntries.value = pruneList(loadFromDisk())
            loadedFromDisk = true
        }
    }

    fun record(text: String, appLabel: String = "", mode: DictationMode = DictationMode.Local) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        synchronized(stateLock) {
            val entry = HistoryEntry(
                id = UUID.randomUUID().toString(),
                text = clean,
                timestampMillis = clockMillis(),
                appLabel = appLabel.trim(),
                mode = mode,
            )
            val next = pruneList(listOf(entry) + mutableEntries.value).take(MAX_ENTRIES)
            mutableEntries.value = next
        }
        persistCurrent()
    }

    fun delete(id: String) {
        val changed = synchronized(stateLock) {
            if (!loadedFromDisk) deletedBeforeLoad.add(id)
            val current = mutableEntries.value
            val next = current.filterNot { it.id == id }
            if (next.size == current.size) {
                false
            } else {
                mutableEntries.value = next
                true
            }
        }
        if (changed) persistCurrent(deleteIfEmpty = true)
    }

    fun prune() {
        val changed = synchronized(stateLock) {
            val current = mutableEntries.value
            val pruned = pruneList(current)
            if (pruned == current) {
                false
            } else {
                mutableEntries.value = pruned
                true
            }
        }
        if (changed) persistCurrent()
    }

    fun clear() {
        synchronized(stateLock) {
            loadedFromDisk = true
            deletedBeforeLoad.clear()
            mutableEntries.value = emptyList()
        }
        persistCurrent(deleteIfEmpty = true)
    }

    private fun persistCurrent(deleteIfEmpty: Boolean = false) {
        val writeTask = {
            synchronized(diskLock) {
                val current = synchronized(stateLock) { mutableEntries.value }
                if (deleteIfEmpty && current.isEmpty()) {
                    if (storageFile.exists()) storageFile.delete()
                } else {
                    storageFile.writeTextAtomically(json.encodeToString(current))
                }
            }
        }
        if (ioScope != null) {
            ioScope.launch {
                loadJob?.join()
                writeTask()
            }
        } else {
            writeTask()
        }
    }

    private fun pruneList(list: List<HistoryEntry>): List<HistoryEntry> {
        val cutoff = clockMillis() - retentionMillis
        return list.filter { it.timestampMillis >= cutoff }
    }

    private fun loadFromDisk(): List<HistoryEntry> {
        if (!storageFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<HistoryEntry>>(storageFile.readText())
        }.getOrDefault(emptyList())
    }

    companion object {
        const val RETENTION_24_HOURS_MS = 24L * 60L * 60L * 1000L
        const val MAX_ENTRIES = 100
    }
}
