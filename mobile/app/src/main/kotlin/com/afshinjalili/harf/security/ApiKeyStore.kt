package com.afshinjalili.harf.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Public summary of whether a Gemini API key is saved, safe for UI without exposing the secret. */
data class ApiKeySummary(val hasKey: Boolean = false, val masked: String? = null)

/**
 * Owns the user's Gemini API key: stored encrypted with an Android Keystore AES-256-GCM key,
 * never in plain preferences or logs.
 */
interface ApiKeyStore {
    val summary: StateFlow<ApiKeySummary>
    fun get(): String?
    fun set(key: String)
    fun clear()
    fun hasKey(): Boolean = summary.value.hasKey
    fun masked(): String? = summary.value.masked
}

class AndroidApiKeyStore(
    context: Context,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : ApiKeyStore {
    private val secretsDir = File(context.applicationContext.filesDir, "secrets")
    private val secretFile = File(secretsDir, "gemini_key.enc")
    private val lock = Any()
    private var summaryInitialized = false
    private val mutableSummary = MutableStateFlow(ApiKeySummary())
    override val summary: StateFlow<ApiKeySummary> = mutableSummary.asStateFlow()

    init {
        scope.launch {
            synchronized(lock) {
                if (!summaryInitialized) {
                    mutableSummary.value = summarize(getLocked())
                    summaryInitialized = true
                }
            }
        }
    }

    override fun get(): String? = synchronized(lock) { getLocked() }

    private fun getLocked(): String? {
        if (!secretFile.isFile) return null
        val payload = try {
            secretFile.readBytes()
        } catch (_: IOException) {
            return null
        }
        if (payload.size < 2) return null
        val ivLen = payload[0].toInt() and 0xFF
        if (ivLen <= 0 || payload.size <= 1 + ivLen) return null
        val iv = payload.copyOfRange(1, 1 + ivLen)
        val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)
        val plaintext = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        } catch (_: GeneralSecurityException) {
            return null
        } catch (_: ProviderException) {
            return null
        } catch (_: IOException) {
            return null
        }
        try {
            return plaintext.decodeToString().trim().ifEmpty { null }
        } finally {
            plaintext.fill(0)
        }
    }

    override fun set(key: String) {
        synchronized(lock) {
            val trimmed = key.trim()
            if (trimmed.isEmpty()) {
                clear()
                return
            }
            val plaintext = trimmed.encodeToByteArray()
            try {
                val cipher = initEncryptCipher()
                val iv = cipher.iv
                val ciphertext = cipher.doFinal(plaintext)
                val packed = ByteArray(1 + iv.size + ciphertext.size)
                packed[0] = iv.size.toByte()
                iv.copyInto(packed, destinationOffset = 1)
                ciphertext.copyInto(packed, destinationOffset = 1 + iv.size)

                if (!secretsDir.exists()) {
                    secretsDir.mkdirs()
                }
                secretsDir.setReadable(false, false)
                secretsDir.setReadable(true, true)
                secretsDir.setWritable(false, false)
                secretsDir.setWritable(true, true)
                secretsDir.setExecutable(false, false)
                secretsDir.setExecutable(true, true)

                val tmp = File(secretsDir, "${secretFile.name}.tmp")
                tmp.createNewFile()
                tmp.setReadable(false, false)
                tmp.setReadable(true, true)
                tmp.setWritable(false, false)
                tmp.setWritable(true, true)
                tmp.writeBytes(packed)

                if (!tmp.renameTo(secretFile)) {
                    tmp.copyTo(secretFile, overwrite = true)
                    secretFile.setReadable(false, false)
                    secretFile.setReadable(true, true)
                    secretFile.setWritable(false, false)
                    secretFile.setWritable(true, true)
                    tmp.delete()
                }
                summaryInitialized = true
                mutableSummary.value = summarize(trimmed)
            } finally {
                plaintext.fill(0)
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            if (secretFile.exists()) {
                secretFile.delete()
            }
            summaryInitialized = true
            mutableSummary.value = ApiKeySummary()
        }
    }

    private fun initEncryptCipher(): Cipher {
        return try {
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            }
        } catch (e: Exception) {
            if (e !is GeneralSecurityException && e !is ProviderException && e !is IOException) throw e
            deleteKeyAlias()
            Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            }
        }
    }

    private fun deleteKeyAlias() {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        }
    }

    private fun summarize(raw: String?): ApiKeySummary {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return ApiKeySummary()
        val mask = if (clean.length >= 4) "•••• ${clean.takeLast(4)}" else "••••"
        return ApiKeySummary(hasKey = true, masked = mask)
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "harf_gemini_api_key_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
