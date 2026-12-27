package com.afshinjalili.harf.model

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Snapshot of all installed models and any active download/verification job. */
data class SpeechModelsState(
    val installed: Map<String, InstalledSpeechModel> = emptyMap(),
    val activeTransfer: ModelTransferState = ModelTransferState.Idle,
) {
    fun isInstalled(modelId: String): Boolean = modelId in installed
    fun installedBytes(modelId: String): Long? = installed[modelId]?.totalBytes
}

sealed interface ModelTransferState {
    data object Idle : ModelTransferState
    data class WaitingForWifi(val modelId: String) : ModelTransferState
    data class Downloading(val modelId: String, val downloadedBytes: Long, val totalBytes: Long) : ModelTransferState {
        val fraction: Float
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }

        val percent: Int
            get() = (fraction * 100f).toInt().coerceIn(0, 100)
    }
    data class Verifying(val modelId: String) : ModelTransferState
    data class Failed(val modelId: String, val reason: DownloadFailure) : ModelTransferState
}

enum class DownloadFailure {
    Offline,
    ChecksumMismatch,
    NetworkError,
    StorageError,
}

class HttpStatusException(val statusCode: Int, message: String) : IOException(message)

/** Pure seam for streaming a remote URL so the downloader can be tested without real sockets. */
fun interface ArtifactFetcher {
    suspend fun fetch(url: String, consume: suspend (body: InputStream, contentLength: Long) -> Unit)
}

/** Pure seam for connectivity checks (online + unmetered Wi-Fi). */
interface NetworkAvailability {
    fun isOnline(): Boolean
    fun isUnmetered(): Boolean
}

/**
 * Downloads, SHA-256 verifies, decompresses, and atomically installs any Speech model from
 * [catalog] into [store]. Automatically retries transient failures and falls back to the mirror
 * URL on any network or HTTP error for mirrored artifacts. Single-flight guarded by a [Mutex] and
 * backed by an app-scoped coroutine so rotation never aborts an active download.
 */
class SpeechModelDownloader(
    private val store: SpeechModelStore,
    private val fetcher: ArtifactFetcher,
    private val network: NetworkAvailability,
    private val catalog: List<SpeechModelManifest> = SpeechModelCatalog.ALL,
    private val ioContext: CoroutineContext = Dispatchers.IO,
    private val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + ioContext),
    private val retryDelayMs: Long = 350L,
    private val onInstalled: (modelId: String) -> Unit = {},
    private val onDeleted: (modelId: String) -> Unit = {},
) {
    private val downloadMutex = Mutex()
    private val jobLock = Any()
    private val mutableState = MutableStateFlow(SpeechModelsState(installed = store.installedAll()))
    val state: StateFlow<SpeechModelsState> = mutableState.asStateFlow()

    private var activeDownloadJob: Job? = null
    private var activeDownloadModelId: String? = null
    private var activeDeleteJob: Job? = null

    /** Refreshes installed models from disk without clobbering an active transfer. */
    fun refresh() {
        val current = mutableState.value
        val busy = current.activeTransfer is ModelTransferState.Downloading ||
            current.activeTransfer is ModelTransferState.Verifying
        if (busy) return
        val fresh = store.installedAll()
        mutableState.update { latest ->
            val nowBusy = latest.activeTransfer is ModelTransferState.Downloading ||
                latest.activeTransfer is ModelTransferState.Verifying
            if (nowBusy) latest else latest.copy(installed = fresh)
        }
    }

    /** Starts downloading [modelId] in the app-scoped coroutine (survives rotation). */
    fun startDownload(modelId: String, wifiOnly: Boolean) {
        synchronized(jobLock) {
            if (activeDownloadJob?.isActive == true) return
            val pendingDelete = activeDeleteJob
            activeDownloadModelId = modelId
            val job = appScope.launch {
                try {
                    pendingDelete?.join()
                    download(modelId, wifiOnly)
                } finally {
                    synchronized(jobLock) {
                        if (activeDownloadModelId == modelId) {
                            activeDownloadModelId = null
                        }
                    }
                }
            }
            activeDownloadJob = job
        }
    }

    fun cancelDownload() {
        synchronized(jobLock) {
            activeDownloadJob?.cancel()
            activeDownloadJob = null
            activeDownloadModelId = null
        }
    }

    suspend fun download(
        modelId: String = SpeechModelCatalog.DEFAULT_MODEL_ID,
        wifiOnly: Boolean = false,
    ): Boolean = downloadMutex.withLock {
        withContext(ioContext) {
            val manifest = catalog.firstOrNull { it.id == modelId } ?: return@withContext false
            if (!network.isOnline()) {
                setTransfer(ModelTransferState.Failed(modelId, DownloadFailure.Offline))
                return@withContext false
            }
            if (wifiOnly && !network.isUnmetered()) {
                setTransfer(ModelTransferState.WaitingForWifi(modelId))
                return@withContext false
            }

            val totalExpected = manifest.totalCompressedBytes
            var downloadedBeforeCurrent = 0L
            setTransfer(ModelTransferState.Downloading(modelId, 0L, totalExpected))

            val stagingDir = try {
                store.prepareStagingDir(modelId)
            } catch (_: IOException) {
                setTransfer(ModelTransferState.Failed(modelId, DownloadFailure.StorageError))
                return@withContext false
            }

            try {
                val verifiedGzFiles = LinkedHashMap<SpeechModelArtifact, File>()
                for (artifact in manifest.artifacts) {
                    currentCoroutineContext().ensureActive()
                    val gzFile = File(stagingDir, "${artifact.fileName}.gz.part")
                    val actualSha = fetchArtifactWithFallback(manifest, artifact, gzFile) { bytesSoFar ->
                        setTransfer(
                            ModelTransferState.Downloading(
                                modelId = modelId,
                                downloadedBytes = (downloadedBeforeCurrent + bytesSoFar).coerceAtMost(totalExpected),
                                totalBytes = totalExpected,
                            ),
                        )
                    }
                    if (!actualSha.equals(artifact.compressedSha256, ignoreCase = true)) {
                        store.clearStaging(modelId)
                        setTransfer(ModelTransferState.Failed(modelId, DownloadFailure.ChecksumMismatch))
                        return@withContext false
                    }
                    downloadedBeforeCurrent += artifact.compressedSizeBytes
                    verifiedGzFiles[artifact] = gzFile
                }

                setTransfer(ModelTransferState.Verifying(modelId))
                val unpacked = LinkedHashMap<String, File>()
                for ((artifact, gzFile) in verifiedGzFiles) {
                    currentCoroutineContext().ensureActive()
                    val dest = File(stagingDir, artifact.fileName)
                    gunzip(gzFile, dest)
                    gzFile.delete()
                    unpacked[artifact.fileName] = dest
                }

                try {
                    store.commitStaged(unpacked, modelId)
                } catch (e: IOException) {
                    throw StorageIoException("Failed to activate Speech model", e)
                }
                val installed = store.installed(modelId)
                if (installed == null) {
                    setTransfer(ModelTransferState.Failed(modelId, DownloadFailure.StorageError))
                    return@withContext false
                }
                mutableState.value = SpeechModelsState(
                    installed = store.installedAll(),
                    activeTransfer = ModelTransferState.Idle,
                )
                onInstalled(modelId)
                true
            } catch (ce: CancellationException) {
                store.clearStaging(modelId)
                mutableState.value = SpeechModelsState(
                    installed = store.installedAll(),
                    activeTransfer = ModelTransferState.Idle,
                )
                throw ce
            } catch (_: ChecksumSizeExceededException) {
                store.clearStaging(modelId)
                setTransfer(ModelTransferState.Failed(modelId, DownloadFailure.ChecksumMismatch))
                false
            } catch (e: IOException) {
                store.clearStaging(modelId)
                val failure = if (e is StorageIoException) DownloadFailure.StorageError else DownloadFailure.NetworkError
                setTransfer(ModelTransferState.Failed(modelId, failure))
                false
            }
        }
    }

    /**
     * Cancels any in-flight transfer for [modelId], deletes its files off the calling thread, and
     * notifies [onDeleted] so cached native handles are released cleanly.
     */
    fun deleteInstalled(modelId: String) {
        synchronized(jobLock) {
            val isTargetActive = activeDownloadModelId == modelId || activeTransferModelId() == modelId
            val jobToCancel = if (isTargetActive) {
                activeDownloadModelId = null
                activeDownloadJob.also { activeDownloadJob = null }
            } else {
                null
            }
            val previousDelete = activeDeleteJob
            activeDeleteJob = appScope.launch(ioContext) {
                jobToCancel?.cancelAndJoin()
                previousDelete?.join()
                downloadMutex.withLock {
                    store.delete(modelId)
                    onDeleted(modelId)
                    val fresh = store.installedAll()
                    mutableState.update { latest ->
                        SpeechModelsState(
                            installed = fresh,
                            activeTransfer = if (transferModelId(latest.activeTransfer) == modelId) {
                                ModelTransferState.Idle
                            } else {
                                latest.activeTransfer
                            },
                        )
                    }
                }
            }
        }
    }

    private fun activeTransferModelId(): String? = transferModelId(mutableState.value.activeTransfer)

    private fun transferModelId(transfer: ModelTransferState): String? = when (transfer) {
        is ModelTransferState.Downloading -> transfer.modelId
        is ModelTransferState.Verifying -> transfer.modelId
        is ModelTransferState.WaitingForWifi -> transfer.modelId
        is ModelTransferState.Failed -> transfer.modelId
        ModelTransferState.Idle -> null
    }

    private fun setTransfer(transfer: ModelTransferState) {
        mutableState.update { it.copy(activeTransfer = transfer) }
    }

    private suspend fun fetchArtifactWithFallback(
        manifest: SpeechModelManifest,
        artifact: SpeechModelArtifact,
        destFile: File,
        onBytes: (Long) -> Unit,
    ): String {
        val urls = buildList {
            add(manifest.primaryBaseUrl.trimEnd('/') + "/" + artifact.remoteName)
            val mirror = manifest.mirrorBaseUrl
            if (artifact.mirrored && !mirror.isNullOrBlank()) {
                add(mirror.trimEnd('/') + "/" + artifact.remoteName)
            }
        }
        var lastError: IOException? = null
        val maxAttempts = if (urls.size > 1) 4 else 2
        for (attempt in 0 until maxAttempts) {
            currentCoroutineContext().ensureActive()
            if (attempt > 0 && retryDelayMs > 0L) {
                delay(retryDelayMs * attempt)
            }
            val url = urls[attempt % urls.size]
            try {
                destFile.delete()
                return downloadAndHash(url, artifact.compressedSizeBytes, destFile, onBytes)
            } catch (ce: CancellationException) {
                throw ce
            } catch (sizeEx: ChecksumSizeExceededException) {
                throw sizeEx
            } catch (io: IOException) {
                lastError = io
            }
        }
        throw lastError ?: IOException("Failed to fetch ${artifact.remoteName}")
    }

    private suspend fun downloadAndHash(
        url: String,
        maxBytes: Long,
        destFile: File,
        onBytes: (Long) -> Unit,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fetcher.fetch(url) { body, _ ->
            val buffer = ByteArray(IO_BUFFER_BYTES)
            var total = 0L
            var lastReportedBytes = 0L
            var lastReportedNs = 0L
            FileOutputStream(destFile).use { out ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = body.read(buffer)
                    if (read < 0) break
                    if (read > 0) {
                        total += read
                        if (total > maxBytes) {
                            throw ChecksumSizeExceededException()
                        }
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        val nowNs = System.nanoTime()
                        if (total - lastReportedBytes >= PROGRESS_STEP_BYTES ||
                            nowNs - lastReportedNs >= PROGRESS_INTERVAL_NS
                        ) {
                            lastReportedBytes = total
                            lastReportedNs = nowNs
                            onBytes(total)
                        }
                    }
                }
                out.flush()
            }
            if (total != lastReportedBytes) {
                onBytes(total)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun gunzip(source: File, dest: File) {
        try {
            val buffer = ByteArray(IO_BUFFER_BYTES)
            GZIPInputStream(FileInputStream(source)).use { input ->
                FileOutputStream(dest).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read > 0) output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
        } catch (e: IOException) {
            throw StorageIoException("Failed to unpack ${source.name}", e)
        }
    }

    private class StorageIoException(message: String, cause: Throwable) : IOException(message, cause)
    private class ChecksumSizeExceededException : IOException("Artifact exceeded expected compressed size")

    private companion object {
        const val IO_BUFFER_BYTES = 32 * 1024
        const val PROGRESS_STEP_BYTES = 128 * 1024L
        const val PROGRESS_INTERVAL_NS = 60_000_000L // 60 ms
    }
}
