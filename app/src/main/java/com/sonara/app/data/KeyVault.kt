package com.sonara.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The SQLCipher key consists of 32 random bytes encrypted
 * with an AES key held in Android Keystore. It is passed as a raw key: random bytes
 * gain nothing from key stretching, which costs half a second per connection. Background processing
 * does not require a PIN. After a reboot the key may be unavailable
 * until the first unlock. Db handles this case.
 */
class KeyVault(context: Context, name: String = "sonara") {
    private val alias = "${name}_db_key"
    private val sp = context.getSharedPreferences("${name}_vault", Context.MODE_PRIVATE)

    /** SQLCipher uses 64 hexadecimal digits in this notation as the key itself. */
    private fun rawKey(bytes: ByteArray) = bytes.joinToString("", "x'", "'") { "%02x".format(it) }.toByteArray()

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun createKey(alias: String): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun existingKey() = (keyStore().getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey

    /** Load the passphrase of an existing database. Throws if Keystore is unavailable or the key is gone. */
    fun load(): ByteArray {
        val raw = Base64.decode(checkNotNull(sp.getString(PASS_KEY, null)), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, checkNotNull(existingKey()), GCMParameterSpec(GCM_TAG_BITS, raw, 0, IV_LEN))
        return rawKey(cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN))
    }

    /** Replace the key and passphrase. Call only when no database depends on the old ones. */
    fun create(): ByteArray {
        keyStore().run { if (containsAlias(alias)) deleteEntry(alias) }
        val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, createKey(alias))
        val blob = cipher.iv + cipher.doFinal(pass)
        // A database must never exist without its saved passphrase.
        check(sp.edit().putString(PASS_KEY, Base64.encodeToString(blob, Base64.NO_WRAP)).commit())
        return rawKey(pass)
    }

    /**
     * True only if the passphrase can never be read again.
     * A Keystore that is temporarily out of service must not count as a lost key.
     */
    fun isLost(): Boolean {
        try {
            load()
            return false
        } catch (_: AEADBadTagException) {
            return true
        } catch (_: Exception) {
        }
        if (!sp.contains(PASS_KEY)) return true
        return try {
            // Some Android versions report a missing key when Keystore fails. Prove that it works first.
            val probe = "${alias}_probe"
            createKey(probe)
            val store = keyStore()
            val works = store.containsAlias(probe)
            store.deleteEntry(probe)
            works && !store.containsAlias(alias)
        } catch (_: Exception) {
            false
        }
    }

    private companion object {
        const val PASS_KEY = "db_pass"
        const val GCM_TAG_BITS = 128
        const val IV_LEN = 12
    }
}
