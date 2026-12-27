package com.afshinjalili.harf.wordlist

import com.afshinjalili.harf.io.writeTextAtomically
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Owns the user's persisted Word list stored as JSON inside app-private storage.
 * When [ioScope] is provided, disk reads/writes run off the calling thread.
 */
class WordListStore(
    private val storageFile: File,
    private val ioScope: CoroutineScope? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }
    private val stateLock = Any()
    private val diskLock = Any()
    private var loadedFromDisk = false
    private val deletedBeforeLoad = mutableSetOf<String>()
    private val mutableEntries = MutableStateFlow(emptyList<WordListEntry>())
    val entries: StateFlow<List<WordListEntry>> = mutableEntries.asStateFlow()
    private val loadJob: Job?

    init {
        if (ioScope != null) {
            loadJob = ioScope.launch {
                val loaded = synchronized(diskLock) { loadFromDisk() }
                synchronized(stateLock) {
                    if (!loadedFromDisk) {
                        val filtered = loaded.filterNot { it.id in deletedBeforeLoad }
                        val early = mutableEntries.value
                        val merged = if (early.isEmpty()) filtered else (early + filtered).distinctBy { it.id }
                        mutableEntries.value = merged
                        deletedBeforeLoad.clear()
                        loadedFromDisk = true
                    }
                }
            }
        } else {
            loadJob = null
            mutableEntries.value = loadFromDisk()
            loadedFromDisk = true
        }
    }

    fun current(): List<WordListEntry> = mutableEntries.value

    fun add(written: String, spoken: String = "") {
        val cleanWritten = written.trim()
        if (cleanWritten.isEmpty()) return
        val entry = WordListEntry(
            id = UUID.randomUUID().toString(),
            written = cleanWritten,
            spoken = spoken.trim(),
        )
        mutate { listOf(entry) + it }
    }

    fun update(id: String, written: String, spoken: String = "") {
        val cleanWritten = written.trim()
        if (cleanWritten.isEmpty()) return
        mutate { list ->
            list.map { entry ->
                if (entry.id == id) entry.copy(written = cleanWritten, spoken = spoken.trim()) else entry
            }
        }
    }

    fun delete(id: String) {
        mutate { list ->
            if (!loadedFromDisk) deletedBeforeLoad.add(id)
            list.filterNot { it.id == id }
        }
    }

    private fun mutate(transform: (List<WordListEntry>) -> List<WordListEntry>) {
        synchronized(stateLock) {
            mutableEntries.value = transform(mutableEntries.value)
        }
        val writeTask = {
            synchronized(diskLock) {
                val snapshot = synchronized(stateLock) { mutableEntries.value }
                storageFile.writeTextAtomically(json.encodeToString(snapshot))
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

    private fun loadFromDisk(): List<WordListEntry> {
        if (!storageFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<WordListEntry>>(storageFile.readText())
        }.getOrDefault(emptyList())
    }
}
