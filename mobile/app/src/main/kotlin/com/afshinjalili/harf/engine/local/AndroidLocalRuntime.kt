package com.afshinjalili.harf.engine.local

import com.afshinjalili.harf.engine.SpeechModelMissingException
import com.afshinjalili.harf.model.InstalledSpeechModel
import com.afshinjalili.harf.model.SpeechModelCatalog
import com.afshinjalili.harf.model.SpeechModelStore

/**
 * Caches the loaded native tinyasr + tinylid handles in process so repeated Dictations start
 * immediately without re-reading ~35 MB of weights from disk. Automatically reloads if the user
 * switches to a different installed Speech model or deletes the active one.
 */
class CachedLocalRuntimeLoader(
    private val store: SpeechModelStore,
    private val preferredModelId: () -> String = { SpeechModelCatalog.DEFAULT_MODEL_ID },
) : LocalRuntimeLoader, AutoCloseable {
    private val lock = Any()
    private var cached: CachedEntry? = null

    override fun load(): LocalRuntime {
        val installed = store.installedOrFirst(preferredModelId()) ?: run {
            close()
            throw SpeechModelMissingException()
        }
        synchronized(lock) {
            val existing = cached
            if (existing != null && existing.installed == installed) {
                return existing.runtime
            }
            cached = null
            existing?.runtime?.close()
            val asr = TinyAsrBridge.loadAsr(installed.baseDir, installed.asrFile, installed.vadFile)
            val lidFile = installed.lidFile
            val lid = try {
                if (lidFile != null && lidFile.isFile) {
                    try {
                        TinyAsrBridge.loadLid(installed.baseDir, lidFile)
                    } catch (_: java.io.IOException) {
                        null
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                } else {
                    null
                }
            } catch (t: Throwable) {
                asr.close()
                throw t
            }
            val runtime = object : LocalRuntime {
                override val asr: AsrModelsHandle = asr
                override val lid: LidModelHandle? = lid
                override fun pinFastCores() = TinyAsrBridge.pinFastCores()
                override fun close() {
                    asr.close()
                    lid?.close()
                }
            }
            cached = CachedEntry(installed, runtime)
            return runtime
        }
    }

    override fun close() {
        synchronized(lock) {
            cached?.runtime?.close()
            cached = null
        }
    }

    private data class CachedEntry(val installed: InstalledSpeechModel, val runtime: LocalRuntime)
}
