package com.afshinjalili.harf.model

import java.io.File

/** One downloadable, gzipped file that makes up a Speech model, pinned by SHA-256. */
data class SpeechModelArtifact(
    val fileName: String,
    val remoteName: String,
    val compressedSizeBytes: Long,
    val compressedSha256: String,
    val mirrored: Boolean = false,
)

/**
 * Complete specification of a downloadable on-device Speech model from Harf's verified catalog.
 * Every artifact's gzipped bytes are checked against [SpeechModelArtifact.compressedSha256]
 * before decompression or atomic activation.
 */
data class SpeechModelManifest(
    val id: String,
    val versionTag: String,
    val languages: List<String>,
    val asrFileName: String,
    val primaryBaseUrl: String,
    val mirrorBaseUrl: String?,
    val artifacts: List<SpeechModelArtifact>,
    val recommended: Boolean = false,
) {
    val totalCompressedBytes: Long get() = artifacts.sumOf { it.compressedSizeBytes }
    val requiresLid: Boolean get() = artifacts.any { it.fileName == SpeechModelCatalog.LID_FILE_NAME }

    fun fingerprint(): String = buildString {
        append(id).append('@').append(versionTag).append('\n')
        artifacts.forEach { append(it.fileName).append('=').append(it.compressedSha256).append('\n') }
    }
}

/** Verified, uncompressed Speech model files ready for the Local engine. */
data class InstalledSpeechModel(
    val modelId: String,
    val baseDir: File,
    val asrFile: File,
    val vadFile: File,
    val lidFile: File?,
    val totalBytes: Long,
    val fingerprint: String = "",
)

/**
 * Curated mobile-friendly Speech models synced with Harf's verified catalog (`catalog.rs`,
 * tinyasr commit `27a9038d...`). Every model fits comfortably in mobile RAM (~30-38 MB download)
 * and runs in real time on phone CPUs.
 */
object SpeechModelCatalog {
    const val DEFAULT_MODEL_ID = "en-fa"
    const val VAD_FILE_NAME = "silero_vad.onnx"
    const val LID_FILE_NAME = "tinylid.bin"
    const val VERSION_TAG = "harf-models-v2"

    const val PRIMARY_BASE_URL =
        "https://raw.githubusercontent.com/dkaraush/tinyasr/27a9038d667b49350b529dfcadb45c210f98be75/models/"
    const val MIRROR_BASE_URL =
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/444b8ff30da9237f4b0e9532bf483d158dde40cb/models/"

    private val VAD_ARTIFACT = SpeechModelArtifact(
        fileName = VAD_FILE_NAME,
        remoteName = "silero_vad.onnx.gz",
        compressedSizeBytes = 1_936_861L,
        compressedSha256 = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
        mirrored = true,
    )

    private val LID_ARTIFACT = SpeechModelArtifact(
        fileName = LID_FILE_NAME,
        remoteName = "tinylid.bin.gz",
        compressedSizeBytes = 3_878_012L,
        compressedSha256 = "3c5a84e8ef21c8245f07a9fe1f3ea2c0bf1366b2a2db7ecc26668d491ecf8e79",
        mirrored = false,
    )

    private fun manifest(
        id: String,
        languages: List<String>,
        asrSize: Long,
        asrSha256: String,
        mirrored: Boolean,
        recommended: Boolean = false,
    ): SpeechModelManifest {
        val asrFile = "$id.tzf"
        val asrArtifact = SpeechModelArtifact(
            fileName = asrFile,
            remoteName = "$asrFile.gz",
            compressedSizeBytes = asrSize,
            compressedSha256 = asrSha256,
            mirrored = mirrored,
        )
        val artifacts = buildList {
            add(asrArtifact)
            add(VAD_ARTIFACT)
            if (languages.size > 1) add(LID_ARTIFACT)
        }
        return SpeechModelManifest(
            id = id,
            versionTag = VERSION_TAG,
            languages = languages,
            asrFileName = asrFile,
            primaryBaseUrl = PRIMARY_BASE_URL,
            mirrorBaseUrl = MIRROR_BASE_URL,
            artifacts = artifacts,
            recommended = recommended,
        )
    }

    /** Bilingual Persian + English with on-device language identification. Recommended default. */
    val EN_FA = manifest(
        id = "en-fa",
        languages = listOf("en", "fa"),
        asrSize = 30_111_631L,
        asrSha256 = "026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411",
        mirrored = true,
        recommended = true,
    )

    /** Dedicated Persian model with higher single-language accuracy. */
    val FA = manifest(
        id = "fa",
        languages = listOf("fa"),
        asrSize = 35_815_700L,
        asrSha256 = "aaec798b1752cac92070a21f76ade1eb5773d118990345006f92891978a81514",
        mirrored = false,
    )

    /** English + Western European pack. */
    val EN_ES_IT_PT = manifest(
        id = "en-es-it-pt",
        languages = listOf("en", "es", "it", "pt"),
        asrSize = 32_201_841L,
        asrSha256 = "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20",
        mirrored = true,
    )

    /** Dedicated Arabic model. */
    val AR = manifest(
        id = "ar",
        languages = listOf("ar"),
        asrSize = 31_288_207L,
        asrSha256 = "5fe1ead077de58c3ad899b9ca8f25bf64797872ca8f8a380d41a8ed927e8cbb4",
        mirrored = false,
    )

    /** Turkish and Azerbaijani bilingual model. */
    val TR_AZ = manifest(
        id = "tr-az",
        languages = listOf("tr", "az"),
        asrSize = 31_313_514L,
        asrSha256 = "84120b4649fa4d0d44888ef149d03cac9e4cdfd895d3dd17739f07cc63c85f67",
        mirrored = false,
    )

    /** French and German bilingual model. */
    val FR_DE = manifest(
        id = "fr-de",
        languages = listOf("fr", "de"),
        asrSize = 32_274_593L,
        asrSha256 = "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226",
        mirrored = true,
    )

    val ALL: List<SpeechModelManifest> = listOf(EN_FA, FA, EN_ES_IT_PT, AR, TR_AZ, FR_DE)

    fun find(id: String): SpeechModelManifest? = ALL.firstOrNull { it.id == id }

    /**
     * Picks the best installed on-device model for [selectedLanguageCode] (null = Auto) given the
     * user's [preferredModelId] and [spokenLanguageCodes]. Prefers a dedicated single-language
     * model when locked to one language, or the broadest matching installed model in Auto mode.
     */
    fun resolveBestInstalledModelId(
        preferredModelId: String,
        installedIds: Set<String>,
        selectedLanguageCode: String?,
        spokenLanguageCodes: List<String>,
    ): String {
        if (installedIds.isEmpty()) return preferredModelId
        val installedManifests = installedIds.mapNotNull(::find)
        if (installedManifests.isEmpty()) return preferredModelId

        if (selectedLanguageCode != null) {
            installedManifests.firstOrNull { it.languages.size == 1 && it.languages.first() == selectedLanguageCode }
                ?.let { return it.id }
            find(preferredModelId)?.takeIf { it.id in installedIds && selectedLanguageCode in it.languages }
                ?.let { return it.id }
            installedManifests.firstOrNull { selectedLanguageCode in it.languages }
                ?.let { return it.id }
            return preferredModelId
        }

        val wanted = spokenLanguageCodes.toSet()
        val preferredCoverage = find(preferredModelId)
            ?.takeIf { it.id in installedIds }
            ?.languages?.count { it in wanted } ?: -1
        val best = installedManifests.maxByOrNull { manifest ->
            manifest.languages.count { it in wanted }
        }
        val bestCoverage = best?.languages?.count { it in wanted } ?: -1
        return if (best != null && bestCoverage > preferredCoverage) best.id else preferredModelId
    }
}
