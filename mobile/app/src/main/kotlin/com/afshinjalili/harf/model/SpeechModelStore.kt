package com.afshinjalili.harf.model

import com.afshinjalili.harf.io.writeTextAtomically
import java.io.File
import java.io.IOException

/**
 * Owns the on-disk layout of Speech model directories under [rootDir]. Supports multiple catalog
 * models side-by-side (`<rootDir>/<modelId>/`), with atomic directory swaps and crash rollback
 * recovery so a previously verified model remains usable across failed upgrades.
 */
class SpeechModelStore(
    private val rootDir: File,
    private val catalog: List<SpeechModelManifest> = SpeechModelCatalog.ALL,
) {
    private fun manifestFor(modelId: String): SpeechModelManifest =
        catalog.firstOrNull { it.id == modelId }
            ?: throw IllegalArgumentException("Unknown speech model id: $modelId")

    private fun activeDir(modelId: String): File = File(rootDir, modelId)
    private fun stagingDir(modelId: String): File = File(rootDir, "$modelId.staging")
    private fun backupDir(modelId: String): File = File(rootDir, "$modelId.prev")

    /** Returns the installed model for [modelId], or null if not verified on disk. */
    fun installed(modelId: String = SpeechModelCatalog.DEFAULT_MODEL_ID): InstalledSpeechModel? {
        val manifest = catalog.firstOrNull { it.id == modelId } ?: return null
        val active = activeDir(modelId)
        val backup = backupDir(modelId)
        // Recover from a process kill between moving active -> backup and staging -> active.
        if (!active.exists() && File(backup, MARKER_FILE).isFile) {
            backup.renameTo(active)
        }
        val markerFile = File(active, MARKER_FILE)
        if (!markerFile.isFile) return null
        val saved = runCatching { markerFile.readText().trim() }.getOrNull().orEmpty()
        if (!saved.startsWith("${manifest.id}@")) return null

        val asr = File(active, manifest.asrFileName)
        val vad = File(active, SpeechModelCatalog.VAD_FILE_NAME)
        val lid = File(active, SpeechModelCatalog.LID_FILE_NAME).takeIf { manifest.requiresLid }
        val requiredFiles = listOfNotNull(asr, vad, lid)
        if (requiredFiles.any { !it.isFile || it.length() <= 0L }) return null

        return InstalledSpeechModel(
            modelId = manifest.id,
            baseDir = rootDir,
            asrFile = asr,
            vadFile = vad,
            lidFile = lid,
            totalBytes = requiredFiles.sumOf(File::length),
            fingerprint = saved,
        )
    }

    /** Returns all currently installed catalog models keyed by model id. */
    fun installedAll(): Map<String, InstalledSpeechModel> =
        catalog.mapNotNull { manifest -> installed(manifest.id)?.let { manifest.id to it } }.toMap()

    /** Returns [preferredModelId] if installed, otherwise the first installed model in catalog order. */
    fun installedOrFirst(preferredModelId: String): InstalledSpeechModel? =
        installed(preferredModelId) ?: catalog.firstNotNullOfOrNull { installed(it.id) }

    fun prepareStagingDir(modelId: String = SpeechModelCatalog.DEFAULT_MODEL_ID): File {
        val dir = stagingDir(modelId)
        dir.deleteRecursively()
        if (!dir.mkdirs() && !dir.isDirectory) {
            throw IOException("Cannot create staging directory: ${dir.path}")
        }
        return dir
    }

    fun clearStaging(modelId: String = SpeechModelCatalog.DEFAULT_MODEL_ID) {
        stagingDir(modelId).deleteRecursively()
    }

    /**
     * Writes the verification marker inside staging and swaps it into active atomically via
     * directory rename, preserving any previous installation on rollback.
     */
    fun commitStaged(
        stagedByFileName: Map<String, File>,
        modelId: String = SpeechModelCatalog.DEFAULT_MODEL_ID,
    ) {
        val manifest = manifestFor(modelId)
        val expectedNames = manifest.artifacts.mapTo(mutableSetOf()) { it.fileName }
        require(stagedByFileName.keys == expectedNames) {
            "Missing staged artifacts: expected $expectedNames, got ${stagedByFileName.keys}"
        }
        val staging = stagingDir(modelId)
        val active = activeDir(modelId)
        val backup = backupDir(modelId)

        val marker = File(staging, MARKER_FILE)
        marker.writeTextAtomically(manifest.fingerprint())

        backup.deleteRecursively()
        val hadActive = active.exists()
        if (hadActive && !active.renameTo(backup)) {
            throw IOException("Cannot move previous Speech model aside")
        }
        if (!staging.renameTo(active)) {
            if (hadActive) backup.renameTo(active)
            throw IOException("Cannot activate staged Speech model")
        }
        backup.deleteRecursively()
    }

    fun delete(modelId: String = SpeechModelCatalog.DEFAULT_MODEL_ID) {
        clearStaging(modelId)
        backupDir(modelId).deleteRecursively()
        activeDir(modelId).deleteRecursively()
    }

    private companion object {
        const val MARKER_FILE = ".verified"
    }
}
