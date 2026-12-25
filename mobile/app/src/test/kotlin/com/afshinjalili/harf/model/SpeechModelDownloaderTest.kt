package com.afshinjalili.harf.model

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpeechModelDownloaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `catalog manifests have valid sha256 hashes and positive sizes`() {
        assertTrue(SpeechModelCatalog.ALL.size >= 4)
        for (manifest in SpeechModelCatalog.ALL) {
            assertTrue(manifest.languages.isNotEmpty())
            assertTrue(manifest.artifacts.any { it.fileName == manifest.asrFileName })
            assertTrue(manifest.artifacts.any { it.fileName == SpeechModelCatalog.VAD_FILE_NAME })
            assertEquals(manifest.languages.size > 1, manifest.requiresLid)
            for (artifact in manifest.artifacts) {
                assertEquals("sha256 length for ${artifact.fileName}", 64, artifact.compressedSha256.length)
                assertTrue(artifact.compressedSizeBytes > 100_000L)
            }
        }
    }

    @Test
    fun `downloads, verifies sha256, gunzips and installs multiple models side by side`() = runTest {
        val enFaAsr = gzip("en-fa-asr".encodeToByteArray())
        val faAsr = gzip("fa-asr".encodeToByteArray())
        val vadGz = gzip("vad-bytes".encodeToByteArray())
        val lidGz = gzip("lid-bytes".encodeToByteArray())

        val enFa = testManifest("en-fa", listOf("en", "fa"), enFaAsr, vadGz, lidGz)
        val fa = testManifest("fa", listOf("fa"), faAsr, vadGz, null)
        val catalog = listOf(enFa, fa)
        val store = SpeechModelStore(tempFolder.newFolder("models"), catalog)
        val responses = mapOf(
            "https://primary.test/en-fa.tzf.gz" to enFaAsr,
            "https://primary.test/fa.tzf.gz" to faAsr,
            "https://primary.test/silero_vad.onnx.gz" to vadGz,
            "https://primary.test/tinylid.bin.gz" to lidGz,
        )
        val downloader = SpeechModelDownloader(
            store = store,
            fetcher = mapFetcher(responses),
            network = alwaysWifi,
            catalog = catalog,
            retryDelayMs = 0L,
        )

        assertTrue(downloader.download("en-fa", wifiOnly = true))
        assertTrue(downloader.download("fa", wifiOnly = true))

        val installedEnFa = store.installed("en-fa")
        val installedFa = store.installed("fa")
        assertNotNull(installedEnFa)
        assertNotNull(installedFa)
        assertEquals("en-fa-asr", installedEnFa!!.asrFile.readText())
        assertEquals("lid-bytes", installedEnFa.lidFile!!.readText())
        assertEquals("fa-asr", installedFa!!.asrFile.readText())
        assertNull(installedFa.lidFile)
        assertEquals(setOf("en-fa", "fa"), downloader.state.value.installed.keys)
        assertEquals(ModelTransferState.Idle, downloader.state.value.activeTransfer)
    }

    @Test
    fun `rejects checksum mismatch and preserves existing installed model`() = runTest {
        val goodAsr = gzip("good-asr".encodeToByteArray())
        val goodVad = gzip("good-vad".encodeToByteArray())
        val goodLid = gzip("good-lid".encodeToByteArray())
        val manifest = testManifest("en-fa", listOf("en", "fa"), goodAsr, goodVad, goodLid)
        val store = SpeechModelStore(tempFolder.newFolder("models"), listOf(manifest))

        val goodDownloader = SpeechModelDownloader(
            store = store,
            fetcher = mapFetcher(
                mapOf(
                    "https://primary.test/en-fa.tzf.gz" to goodAsr,
                    "https://primary.test/silero_vad.onnx.gz" to goodVad,
                    "https://primary.test/tinylid.bin.gz" to goodLid,
                ),
            ),
            network = alwaysWifi,
            catalog = listOf(manifest),
            retryDelayMs = 0L,
        )
        assertTrue(goodDownloader.download("en-fa", wifiOnly = false))

        val badDownloader = SpeechModelDownloader(
            store = store,
            fetcher = mapFetcher(
                mapOf(
                    "https://primary.test/en-fa.tzf.gz" to gzip("tampered-asr".encodeToByteArray()),
                    "https://primary.test/silero_vad.onnx.gz" to goodVad,
                    "https://primary.test/tinylid.bin.gz" to goodLid,
                ),
            ),
            network = alwaysWifi,
            catalog = listOf(manifest),
            retryDelayMs = 0L,
        )
        assertFalse(badDownloader.download("en-fa", wifiOnly = false))
        assertEquals(
            ModelTransferState.Failed("en-fa", DownloadFailure.ChecksumMismatch),
            badDownloader.state.value.activeTransfer,
        )
        assertEquals("good-asr", store.installed("en-fa")?.asrFile?.readText())
    }

    @Test
    fun `falls back to pinned mirror on both HTTP 404 and network IOException`() = runTest {
        val asrGz = gzip("mirror-asr".encodeToByteArray())
        val vadGz = gzip("mirror-vad".encodeToByteArray())
        val lidGz = gzip("mirror-lid".encodeToByteArray())
        val manifest = testManifest("en-fa", listOf("en", "fa"), asrGz, vadGz, lidGz, mirrored = true)
        val store = SpeechModelStore(tempFolder.newFolder("models"), listOf(manifest))
        val downloader = SpeechModelDownloader(
            store = store,
            fetcher = ArtifactFetcher { url, consume ->
                when (url) {
                    "https://primary.test/en-fa.tzf.gz" -> throw IOException("connection reset")
                    "https://primary.test/silero_vad.onnx.gz" -> throw HttpStatusException(503, "unavailable")
                    "https://mirror.test/en-fa.tzf.gz" -> consume(ByteArrayInputStream(asrGz), asrGz.size.toLong())
                    "https://mirror.test/silero_vad.onnx.gz" -> consume(ByteArrayInputStream(vadGz), vadGz.size.toLong())
                    "https://mirror.test/tinylid.bin.gz" -> consume(ByteArrayInputStream(lidGz), lidGz.size.toLong())
                    else -> throw HttpStatusException(404, "Not found: $url")
                }
            },
            network = alwaysWifi,
            catalog = listOf(manifest),
            retryDelayMs = 0L,
        )

        assertTrue(downloader.download("en-fa", wifiOnly = false))
        assertEquals("mirror-asr", store.installed("en-fa")?.asrFile?.readText())
    }

    @Test
    fun `waits for wifi when wifiOnly is enabled on metered connection`() = runTest {
        val manifest = testManifest("en-fa", listOf("en", "fa"), gzip(byteArrayOf(1)), gzip(byteArrayOf(2)), gzip(byteArrayOf(3)))
        val store = SpeechModelStore(tempFolder.newFolder("models"), listOf(manifest))
        val downloader = SpeechModelDownloader(
            store = store,
            fetcher = ArtifactFetcher { _, _ -> error("should not fetch on metered network") },
            network = object : NetworkAvailability {
                override fun isOnline() = true
                override fun isUnmetered() = false
            },
            catalog = listOf(manifest),
            retryDelayMs = 0L,
        )

        assertFalse(downloader.download("en-fa", wifiOnly = true))
        assertEquals(ModelTransferState.WaitingForWifi("en-fa"), downloader.state.value.activeTransfer)
        assertNull(store.installed("en-fa"))
    }

    @Test
    fun `fails cleanly when offline`() = runTest {
        val manifest = testManifest("en-fa", listOf("en", "fa"), gzip(byteArrayOf(1)), gzip(byteArrayOf(2)), gzip(byteArrayOf(3)))
        val store = SpeechModelStore(tempFolder.newFolder("models"), listOf(manifest))
        val downloader = SpeechModelDownloader(
            store = store,
            fetcher = ArtifactFetcher { _, _ -> error("should not fetch when offline") },
            network = object : NetworkAvailability {
                override fun isOnline() = false
                override fun isUnmetered() = false
            },
            catalog = listOf(manifest),
            retryDelayMs = 0L,
        )

        assertFalse(downloader.download("en-fa", wifiOnly = false))
        assertEquals(ModelTransferState.Failed("en-fa", DownloadFailure.Offline), downloader.state.value.activeTransfer)
    }

    @Test
    fun `recovers backup model directory if process died mid-swap`() = runTest {
        val asrGz = gzip("recovered-asr".encodeToByteArray())
        val vadGz = gzip("recovered-vad".encodeToByteArray())
        val lidGz = gzip("recovered-lid".encodeToByteArray())
        val manifest = testManifest("en-fa", listOf("en", "fa"), asrGz, vadGz, lidGz)
        val root = tempFolder.newFolder("models-recovery")
        val store = SpeechModelStore(root, listOf(manifest))
        val downloader = SpeechModelDownloader(
            store = store,
            fetcher = mapFetcher(
                mapOf(
                    "https://primary.test/en-fa.tzf.gz" to asrGz,
                    "https://primary.test/silero_vad.onnx.gz" to vadGz,
                    "https://primary.test/tinylid.bin.gz" to lidGz,
                ),
            ),
            network = alwaysWifi,
            catalog = listOf(manifest),
            retryDelayMs = 0L,
        )
        assertTrue(downloader.download("en-fa", wifiOnly = false))

        val active = File(root, "en-fa")
        val backup = File(root, "en-fa.prev")
        assertTrue(active.renameTo(backup))

        val recovered = store.installed("en-fa")
        assertNotNull(recovered)
        assertEquals("recovered-asr", recovered!!.asrFile.readText())
    }

    private fun testManifest(
        id: String,
        langs: List<String>,
        asrGz: ByteArray,
        vadGz: ByteArray,
        lidGz: ByteArray?,
        mirrored: Boolean = true,
    ): SpeechModelManifest {
        val asrFile = "$id.tzf"
        val artifacts = buildList {
            add(SpeechModelArtifact(asrFile, "$asrFile.gz", asrGz.size.toLong(), sha256(asrGz), mirrored = mirrored))
            add(SpeechModelArtifact(SpeechModelCatalog.VAD_FILE_NAME, "silero_vad.onnx.gz", vadGz.size.toLong(), sha256(vadGz), mirrored = mirrored))
            if (lidGz != null) {
                add(SpeechModelArtifact(SpeechModelCatalog.LID_FILE_NAME, "tinylid.bin.gz", lidGz.size.toLong(), sha256(lidGz), mirrored = mirrored))
            }
        }
        return SpeechModelManifest(
            id = id,
            versionTag = "test-v1",
            languages = langs,
            asrFileName = asrFile,
            primaryBaseUrl = "https://primary.test/",
            mirrorBaseUrl = "https://mirror.test/",
            artifacts = artifacts,
        )
    }

    private fun mapFetcher(responses: Map<String, ByteArray>) = ArtifactFetcher { url, consume ->
        val bytes = responses[url] ?: throw IOException("Missing URL: $url")
        consume(ByteArrayInputStream(bytes), bytes.size.toLong())
    }

    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().use { out ->
        GZIPOutputStream(out).use { it.write(bytes) }
        out.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val alwaysWifi = object : NetworkAvailability {
        override fun isOnline() = true
        override fun isUnmetered() = true
    }
}
