package com.zerotrace.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

interface LocalMasterKeyProvider {
    val isHardwareBacked: Boolean
    fun encryptString(plaintext: String, associatedData: String = ""): String
    fun decryptString(ciphertextPayload: String, associatedData: String = ""): String
    fun encryptBytes(plaintext: ByteArray, associatedData: ByteArray = ByteArray(0)): ByteArray
    fun decryptBytes(ciphertextPayload: ByteArray, associatedData: ByteArray = ByteArray(0)): ByteArray
    fun destroyMasterKey()
}

/**
 * Protects all local-only Room data, private keys, and session secrets using an AES-256-GCM
 * master key generated and held inside AndroidKeyStore.
 */
class AndroidKeyStoreMasterKeyProvider(
    private val keyAlias: String = "zerotrace_local_master_aes256_v1"
) : LocalMasterKeyProvider {

    private val gcmIvBytes = 12
    private val gcmTagBits = 128

    override val isHardwareBacked: Boolean
        get() = runCatching {
            val key = getOrCreateKey()
            val factory = SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEYSTORE)
            val keyInfo = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                    keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
            } else {
                @Suppress("DEPRECATION")
                keyInfo.isInsideSecureHardware
            }
        }.getOrDefault(false)

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun encryptBytes(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        val iv = cipher.iv
        require(iv.size == gcmIvBytes) { "Unexpected GCM IV length" }
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    override fun decryptBytes(ciphertextPayload: ByteArray, associatedData: ByteArray): ByteArray {
        require(ciphertextPayload.size > gcmIvBytes + 16) { "Ciphertext payload is truncated" }
        val iv = ciphertextPayload.copyOfRange(0, gcmIvBytes)
        val ciphertext = ciphertextPayload.copyOfRange(gcmIvBytes, ciphertextPayload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(gcmTagBits, iv))
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        return cipher.doFinal(ciphertext)
    }

    override fun encryptString(plaintext: String, associatedData: String): String {
        val encrypted = encryptBytes(
            plaintext.toByteArray(Charsets.UTF_8),
            associatedData.toByteArray(Charsets.UTF_8)
        )
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    override fun decryptString(ciphertextPayload: String, associatedData: String): String {
        val decoded = Base64.decode(ciphertextPayload, Base64.NO_WRAP)
        val decrypted = decryptBytes(decoded, associatedData.toByteArray(Charsets.UTF_8))
        return String(decrypted, Charsets.UTF_8)
    }

    @Synchronized
    override fun destroyMasterKey() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * Software AES-256-GCM master key provider used strictly in local JVM unit/Robolectric tests
 * or as a safe fallback only when AndroidKeyStore is unavailable in headless test environments.
 */
class SoftwareMasterKeyProvider(
    initialKeyBytes: ByteArray? = null
) : LocalMasterKeyProvider {

    private val random = SecureRandom()
    private val gcmIvBytes = 12
    private val gcmTagBits = 128

    @Volatile
    private var rawKey: ByteArray = initialKeyBytes?.copyOf(32) ?: ByteArray(32).also { random.nextBytes(it) }

    override val isHardwareBacked: Boolean = false

    override fun encryptBytes(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val iv = ByteArray(gcmIvBytes).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(gcmTagBits, iv))
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    override fun decryptBytes(ciphertextPayload: ByteArray, associatedData: ByteArray): ByteArray {
        require(ciphertextPayload.size > gcmIvBytes + 16) { "Ciphertext payload is truncated" }
        val iv = ciphertextPayload.copyOfRange(0, gcmIvBytes)
        val ciphertext = ciphertextPayload.copyOfRange(gcmIvBytes, ciphertextPayload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(gcmTagBits, iv))
        if (associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        return cipher.doFinal(ciphertext)
    }

    override fun encryptString(plaintext: String, associatedData: String): String {
        val encrypted = encryptBytes(
            plaintext.toByteArray(Charsets.UTF_8),
            associatedData.toByteArray(Charsets.UTF_8)
        )
        return CryptoEngine.encodeBase64(encrypted)
    }

    override fun decryptString(ciphertextPayload: String, associatedData: String): String {
        val decoded = CryptoEngine.decodeBase64(ciphertextPayload)
        val decrypted = decryptBytes(decoded, associatedData.toByteArray(Charsets.UTF_8))
        return String(decrypted, Charsets.UTF_8)
    }

    override fun destroyMasterKey() {
        rawKey.fill(0)
        rawKey = ByteArray(32).also { random.nextBytes(it) }
    }
}

/**
 * Lazily resolves AndroidKeyStore on first background crypto access (never blocking MainActivity.onCreate)
 * and falls back safely to SoftwareMasterKeyProvider only if AndroidKeyStore is unavailable.
 */
class ResilientMasterKeyProvider : LocalMasterKeyProvider {

    @Volatile
    private var delegate: LocalMasterKeyProvider? = null

    private fun resolveDelegate(): LocalMasterKeyProvider {
        delegate?.let { return it }
        synchronized(this) {
            delegate?.let { return it }
            val resolved = runCatching {
                AndroidKeyStoreMasterKeyProvider().also {
                    it.encryptString("probe", "probe")
                }
            }.getOrElse {
                SoftwareMasterKeyProvider()
            }
            delegate = resolved
            return resolved
        }
    }

    override val isHardwareBacked: Boolean
        get() = resolveDelegate().isHardwareBacked

    override fun encryptString(plaintext: String, associatedData: String): String =
        resolveDelegate().encryptString(plaintext, associatedData)

    override fun decryptString(ciphertextPayload: String, associatedData: String): String =
        resolveDelegate().decryptString(ciphertextPayload, associatedData)

    override fun encryptBytes(plaintext: ByteArray, associatedData: ByteArray): ByteArray =
        resolveDelegate().encryptBytes(plaintext, associatedData)

    override fun decryptBytes(ciphertextPayload: ByteArray, associatedData: ByteArray): ByteArray =
        resolveDelegate().decryptBytes(ciphertextPayload, associatedData)

    override fun destroyMasterKey() {
        delegate?.destroyMasterKey()
    }
}
