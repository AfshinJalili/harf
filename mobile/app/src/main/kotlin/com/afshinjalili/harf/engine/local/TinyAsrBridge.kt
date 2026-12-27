package com.afshinjalili.harf.engine.local

import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.File
import java.io.IOException
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * The single JNI bridge to `libharf_native.so` (tinyasr + tinylid). Nothing else loads the library
 * or holds a native pointer.
 *
 * All raw `external` methods are `private`; public handles enforce bounds on both sides of JNI,
 * canonical descriptor access (no raw paths across JNI), and parent-tracked single-free ownership
 * so use-after-free and double-free are impossible.
 */
@Keep
object TinyAsrBridge {
    private const val MAX_PUSH_SAMPLES = 16_000 * 10
    private const val MAX_FILE_SAMPLES = 16_000 * 600
    private const val MAX_LID_SAMPLES = 16_000 * 30
    private const val MAX_LANG_ARG_BYTES = 127
    private const val MAX_CONTEXT_ARG_BYTES = 4095
    private const val MAX_BEAM = 8

    @Volatile
    private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                System.loadLibrary("harf_native")
                loaded = true
            }
        }
    }

    fun libraryVersion(): Int {
        ensureLoaded()
        return nativeVersion()
    }

    fun pinFastCores() {
        ensureLoaded()
        nativePinFast()
    }

    /**
     * Loads the Speech model (.tzf) and Silero VAD (.onnx) using read-only file descriptors after
     * confirming both files resolve inside [baseDir].
     */
    fun loadAsr(baseDir: File, asrFile: File, vadFile: File): AsrModelsHandle {
        ensureLoaded()
        val safeAsr = requireInside(baseDir, asrFile)
        val safeVad = requireInside(baseDir, vadFile)
        val handle = ParcelFileDescriptor.open(safeAsr, ParcelFileDescriptor.MODE_READ_ONLY).use { asrPfd ->
            ParcelFileDescriptor.open(safeVad, ParcelFileDescriptor.MODE_READ_ONLY).use { vadPfd ->
                nativeLoadAsr(asrPfd.fd, vadPfd.fd)
            }
        }
        if (handle == 0L) throw IOException("Unable to load Speech model")
        return try {
            NativeAsrModels(handle)
        } catch (t: Throwable) {
            nativeFreeAsr(handle)
            throw t
        }
    }

    /** Loads the optional spoken language identification model (`tinylid.bin`) via descriptor. */
    fun loadLid(baseDir: File, lidFile: File): LidModelHandle {
        ensureLoaded()
        val safeLid = requireInside(baseDir, lidFile)
        val handle = ParcelFileDescriptor.open(safeLid, ParcelFileDescriptor.MODE_READ_ONLY).use { lidPfd ->
            nativeLoadLid(lidPfd.fd)
        }
        if (handle == 0L) throw IOException("Unable to load language ID model")
        return try {
            NativeLidModel(handle)
        } catch (t: Throwable) {
            nativeFreeLid(handle)
            throw t
        }
    }

    private fun requireInside(baseDir: File, target: File): File {
        val canonicalBase = baseDir.canonicalFile
        val canonicalTarget = target.canonicalFile
        val prefix = canonicalBase.path.trimEnd(File.separatorChar) + File.separatorChar
        require(canonicalTarget.path.startsWith(prefix) && canonicalTarget.isFile) {
            "Model file must reside inside ${canonicalBase.path}"
        }
        return canonicalTarget
    }

    private fun encodeUtf8Arg(value: String?, maxBytes: Int = MAX_LANG_ARG_BYTES): ByteArray? {
        if (value.isNullOrEmpty()) return null
        if (maxBytes == MAX_LANG_ARG_BYTES) {
            val bytes = value.encodeToByteArray()
            if (bytes.size > maxBytes) {
                throw IllegalArgumentException("Language argument exceeds $maxBytes bytes")
            }
            require(bytes.none { it == 0.toByte() }) { "Argument must not contain NUL bytes" }
            return bytes
        }
        val clean = if ('\u0000' in value) value.replace("\u0000", "") else value
        if (clean.isEmpty()) return null
        val bytes = clean.encodeToByteArray()
        if (bytes.size <= maxBytes) return bytes
        // Truncate cleanly on a Unicode code-point boundary so UTF-8 stays valid and within maxBytes.
        var byteCount = 0
        var endIndex = 0
        while (endIndex < clean.length) {
            val cp = clean.codePointAt(endIndex)
            val charLen = Character.charCount(cp)
            val utf8Len = when {
                cp <= 0x7F -> 1
                cp <= 0x7FF -> 2
                cp <= 0xFFFF -> 3
                else -> 4
            }
            if (byteCount + utf8Len > maxBytes) break
            byteCount += utf8Len
            endIndex += charLen
        }
        return clean.substring(0, endIndex).encodeToByteArray().takeIf { it.isNotEmpty() }
    }

    private class NativeAsrModels(initialHandle: Long) : AsrModelsHandle {
        private val lock = ReentrantReadWriteLock()
        private val activeSessions = mutableSetOf<NativeAsrSession>()
        private var handle: Long = initialHandle

        override val languages: List<String> = lock.read {
            check(handle != 0L) { "Speech model handle is closed" }
            nativeAsrLangs(handle)?.decodeToString()
                ?.split(",")
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                ?: emptyList()
        }

        override fun openSession(
            langs: String?,
            startLang: String?,
            beam: Int,
            lowCpu: Boolean,
        ): AsrSessionHandle {
            require(beam in 0..MAX_BEAM) { "Beam width out of bounds: $beam" }
            val langsBytes = encodeUtf8Arg(langs)
            val startBytes = encodeUtf8Arg(startLang)
            return lock.read {
                check(handle != 0L) { "Speech model handle is closed" }
                val sessionPtr = nativeSessionNew(handle, langsBytes, startBytes, beam, lowCpu)
                check(sessionPtr != 0L) { "tinyasr_session_new returned null" }
                val session = NativeAsrSession(sessionPtr, this)
                synchronized(activeSessions) { activeSessions.add(session) }
                session
            }
        }

        override fun transcribeFile(
            pcm: ShortArray,
            count: Int,
            langs: String?,
            beam: Int,
            contextWords: String?,
        ): String {
            require(count in 1..MAX_FILE_SAMPLES && count <= pcm.size) {
                "Invalid PCM sample count: $count (array=${pcm.size})"
            }
            require(beam in 0..MAX_BEAM) { "Beam width out of bounds: $beam" }
            val langsBytes = encodeUtf8Arg(langs)
            val contextBytes = encodeUtf8Arg(contextWords, MAX_CONTEXT_ARG_BYTES)
            return lock.read {
                check(handle != 0L) { "Speech model handle is closed" }
                nativeTranscribeFile(handle, pcm, count, langsBytes, contextBytes, beam)?.decodeToString() ?: "[]"
            }
        }

        internal fun <T> withReadLock(block: (alive: Boolean) -> T): T = lock.read { block(handle != 0L) }

        internal fun unregister(session: NativeAsrSession) {
            synchronized(activeSessions) { activeSessions.remove(session) }
        }

        override fun close() {
            lock.write {
                val ptr = handle
                if (ptr != 0L) {
                    val children = synchronized(activeSessions) {
                        val copy = activeSessions.toList()
                        activeSessions.clear()
                        copy
                    }
                    children.forEach { it.closeWhileParentLocked() }
                    handle = 0L
                    nativeFreeAsr(ptr)
                }
            }
        }
    }

    private class NativeAsrSession(
        initialHandle: Long,
        private val parent: NativeAsrModels,
    ) : AsrSessionHandle {
        private val sessionLock = Any()
        private var handle: Long = initialHandle

        override fun setContext(words: String?, score: Float) {
            val bytes = encodeUtf8Arg(words, MAX_CONTEXT_ARG_BYTES)
            parent.withReadLock { alive ->
                synchronized(sessionLock) {
                    check(alive && handle != 0L) { "Session is closed" }
                    nativeSessionSetContext(handle, bytes, score)
                }
            }
        }

        override fun push(pcm: ShortArray, count: Int): String {
            require(count in 1..MAX_PUSH_SAMPLES && count <= pcm.size) {
                "Invalid PCM chunk size: $count (array=${pcm.size})"
            }
            return parent.withReadLock { alive ->
                synchronized(sessionLock) {
                    check(alive && handle != 0L) { "Session is closed" }
                    nativeSessionPush(handle, pcm, count)?.decodeToString() ?: "[]"
                }
            }
        }

        override fun finish(): String = parent.withReadLock { alive ->
            synchronized(sessionLock) {
                val ptr = handle
                check(alive && ptr != 0L) { "Session is closed" }
                handle = 0L
                parent.unregister(this)
                try {
                    nativeSessionFinish(ptr)?.decodeToString() ?: "[]"
                } finally {
                    nativeSessionFree(ptr)
                }
            }
        }

        internal fun closeWhileParentLocked() {
            synchronized(sessionLock) {
                val ptr = handle
                if (ptr != 0L) {
                    handle = 0L
                    nativeSessionFree(ptr)
                }
            }
        }

        override fun close() {
            parent.withReadLock { alive ->
                synchronized(sessionLock) {
                    val ptr = handle
                    if (ptr != 0L) {
                        handle = 0L
                        parent.unregister(this)
                        if (alive) nativeSessionFree(ptr)
                    }
                }
            }
        }
    }

    private class NativeLidModel(initialHandle: Long) : LidModelHandle {
        private val lock = ReentrantReadWriteLock()
        private var handle: Long = initialHandle

        override val languages: List<String> = lock.read {
            check(handle != 0L) { "Language ID handle is closed" }
            nativeLidLangs(handle)?.decodeToString()
                ?.split(",")
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                ?: emptyList()
        }

        override fun predict(pcm: ShortArray, count: Int, allowed: String?, exact: Boolean): FloatArray? {
            require(count in 1..MAX_LID_SAMPLES && count <= pcm.size) {
                "Invalid LID sample count: $count (array=${pcm.size})"
            }
            val allowedBytes = encodeUtf8Arg(allowed)
            return lock.read {
                check(handle != 0L) { "Language ID handle is closed" }
                nativeLidPredict(handle, pcm, count, allowedBytes, exact)
            }
        }

        override fun close() {
            lock.write {
                val ptr = handle
                if (ptr != 0L) {
                    handle = 0L
                    nativeFreeLid(ptr)
                }
            }
        }
    }

    @JvmStatic private external fun nativePinFast()
    @JvmStatic private external fun nativeVersion(): Int
    @JvmStatic private external fun nativeLoadAsr(asrFd: Int, vadFd: Int): Long
    @JvmStatic private external fun nativeFreeAsr(handle: Long)
    @JvmStatic private external fun nativeAsrLangs(handle: Long): ByteArray?
    @JvmStatic private external fun nativeSessionNew(
        modelsHandle: Long,
        langsUtf8: ByteArray?,
        startLangUtf8: ByteArray?,
        beam: Int,
        lowCpu: Boolean,
    ): Long
    @JvmStatic private external fun nativeSessionSetContext(
        sessionHandle: Long,
        wordsUtf8: ByteArray?,
        score: Float,
    )
    @JvmStatic private external fun nativeSessionPush(sessionHandle: Long, pcm: ShortArray, count: Int): ByteArray?
    @JvmStatic private external fun nativeSessionFinish(sessionHandle: Long): ByteArray?
    @JvmStatic private external fun nativeSessionFree(sessionHandle: Long)
    @JvmStatic private external fun nativeTranscribeFile(
        modelsHandle: Long,
        pcm: ShortArray,
        count: Int,
        langsUtf8: ByteArray?,
        wordsUtf8: ByteArray?,
        beam: Int,
    ): ByteArray?
    @JvmStatic private external fun nativeLoadLid(lidFd: Int): Long
    @JvmStatic private external fun nativeFreeLid(handle: Long)
    @JvmStatic private external fun nativeLidLangs(handle: Long): ByteArray?
    @JvmStatic private external fun nativeLidPredict(
        handle: Long,
        pcm: ShortArray,
        count: Int,
        allowedUtf8: ByteArray?,
        exact: Boolean,
    ): FloatArray?
}
