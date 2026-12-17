package com.healthplus.app.data.session

import android.content.Context
import android.os.Build
import android.security.KeyPairGeneratorSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import javax.security.auth.x500.X500Principal

/** Seals the sign-in tokens before they are written to disk. */
interface TokenCipher {
    /** The stored form of [plain]. */
    fun seal(plain: String): String

    /** The original of a [seal]ed value; null when it cannot be opened (key lost or value damaged). */
    fun open(stored: String): String?

    companion object {
        /** Values written before tokens were sealed carry no prefix. */
        fun isSealed(stored: String) = stored.startsWith(KeystoreTokenCipher.GCM) || stored.startsWith(KeystoreTokenCipher.LEGACY)
    }
}

/**
 * Android Keystore: the key never leaves the device's key store, so a copy of the app's files does not reveal the
 * tokens. API 23+: an AES-GCM key in the key store. API 19–22 (no AES in the key store yet): an RSA key pair in the
 * key store wraps a random AES-CBC + HMAC-SHA256 key pair ([SealedBox]) kept in private preferences.
 */
@Singleton
class KeystoreTokenCipher @Inject constructor(@ApplicationContext private val context: Context) : TokenCipher {

    private val keyStore: KeyStore by lazy { KeyStore.getInstance(STORE).apply { load(null) } }
    private val legacyKeys: ByteArray by lazy { loadLegacyKeys() }

    override fun seal(plain: String): String = synchronized(this) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aesKey()) }
            val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            GCM + b64(cipher.iv) + ":" + b64(sealed)
        } else {
            LEGACY + SealedBox(legacyKeys).seal(plain.toByteArray(Charsets.UTF_8))
        }
    }

    override fun open(stored: String): String? = synchronized(this) {
        try {
            when {
                stored.startsWith(GCM) -> {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
                    val (iv, sealed) = stored.removePrefix(GCM).split(':').takeIf { it.size == 2 } ?: return null
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, aesKey(), GCMParameterSpec(128, unb64(iv)))
                    String(cipher.doFinal(unb64(sealed)), Charsets.UTF_8)
                }
                stored.startsWith(LEGACY) -> SealedBox(legacyKeys).open(stored.removePrefix(LEGACY))?.toString(Charsets.UTF_8)
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Stored session cannot be opened; signing out", e)
            null
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.M)
    private fun aesKey(): SecretKey {
        (keyStore.getEntry(AES_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
        generator.init(
            KeyGenParameterSpec.Builder(AES_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    /** API 19–22: the AES + HMAC keys, unwrapped with the key-store RSA key (made on first use). */
    @Suppress("DEPRECATION")
    private fun loadLegacyKeys(): ByteArray {
        if (!keyStore.containsAlias(RSA_ALIAS)) {
            val start = Calendar.getInstance()
            val end = Calendar.getInstance().apply { add(Calendar.YEAR, 30) }
            KeyPairGenerator.getInstance("RSA", STORE).apply {
                initialize(
                    KeyPairGeneratorSpec.Builder(context).setAlias(RSA_ALIAS).setSubject(X500Principal("CN=$RSA_ALIAS"))
                        .setSerialNumber(BigInteger.ONE).setStartDate(start.time).setEndDate(end.time).build(),
                )
            }.generateKeyPair()
        }
        val entry = keyStore.getEntry(RSA_ALIAS, null) as KeyStore.PrivateKeyEntry
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(WRAPPED, null)?.let { wrapped ->
            val rsa = Cipher.getInstance(RSA_MODE, RSA_PROVIDER).apply { init(Cipher.DECRYPT_MODE, entry.privateKey) }
            return rsa.doFinal(unb64(wrapped))
        }
        val keys = ByteArray(SealedBox.KEYS_SIZE).also { SecureRandom().nextBytes(it) }
        val rsa = Cipher.getInstance(RSA_MODE, RSA_PROVIDER).apply { init(Cipher.ENCRYPT_MODE, entry.certificate.publicKey) }
        prefs.edit().putString(WRAPPED, b64(rsa.doFinal(keys))).commit()
        return keys
    }

    companion object {
        const val GCM = "k1:"
        const val LEGACY = "k0:"
        private const val TAG = "TokenCipher"
        private const val STORE = "AndroidKeyStore"
        private const val AES_ALIAS = "hp_session_aes"
        private const val RSA_ALIAS = "hp_session_rsa"
        private const val RSA_MODE = "RSA/ECB/PKCS1Padding"
        private const val RSA_PROVIDER = "AndroidOpenSSL"
        private const val PREFS = "session_key"
        private const val WRAPPED = "wrapped"
        private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
        private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)
    }
}

/**
 * Encrypt-then-MAC with AES-256-CBC and HMAC-SHA256 (available on every supported Android version).
 * [keys]: 32 bytes of AES key, then 32 bytes of HMAC key. Output: hex iv : ciphertext : mac (no android.util.Base64,
 * so it also runs in JVM unit tests).
 */
class SealedBox(keys: ByteArray, private val random: SecureRandom = SecureRandom()) {
    init { require(keys.size == KEYS_SIZE) }
    private val aes = SecretKeySpec(keys.copyOfRange(0, 32), "AES")
    private val mac = SecretKeySpec(keys.copyOfRange(32, 64), "HmacSHA256")

    fun seal(plain: ByteArray): String {
        val iv = ByteArray(16).also(random::nextBytes)
        val sealed = Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.ENCRYPT_MODE, aes, IvParameterSpec(iv)) }.doFinal(plain)
        return listOf(iv, sealed, tag(iv, sealed)).joinToString(":") { Hex.of(it) }
    }

    /** null when the value was changed or sealed with other keys. */
    fun open(stored: String): ByteArray? {
        val parts = stored.split(':').takeIf { it.size == 3 } ?: return null
        val (iv, sealed, tag) = parts.map { Hex.parse(it) ?: return null }
        if (!MessageDigest.isEqual(tag, tag(iv, sealed))) return null
        return Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, aes, IvParameterSpec(iv)) }.doFinal(sealed)
    }

    private fun tag(iv: ByteArray, sealed: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(mac); update(iv); doFinal(sealed)
    }

    companion object { const val KEYS_SIZE = 64 }
}

private object Hex {
    fun of(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
    fun parse(s: String): ByteArray? =
        if (s.length % 2 != 0 || s.any { it !in "0123456789abcdef" }) null else ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
