package com.sonara.legacy.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The SQLCipher passphrase consists of 32 random bytes encrypted
 * with an AES key held in Android Keystore. Background processing
 * does not require a PIN. After a reboot the key may be unavailable
 * until the first unlock. Db handles this case.
 */
object KeyVault {
    private const val ALIAS = "sonara_legacy_db_key"
    private const val PREFS = "sonara_legacy_vault"
    private const val PASS_KEY = "db_pass"
    private const val GCM_TAG_BITS = 128
    private const val IV_LEN = 12

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /** Reset the passphrase and key if the encrypted database is unreadable. */
    fun reset(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(PASS_KEY).apply()
        }
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        }
    }

    /** Load or create the passphrase. Throws if Keystore is unavailable. */
    fun dbPassphrase(context: Context): ByteArray {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        sp.getString(PASS_KEY, null)?.let { stored ->
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, masterKey(),
                GCMParameterSpec(GCM_TAG_BITS, raw, 0, IV_LEN)
            )
            return cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN)
        }
        val pass = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val blob = cipher.iv + cipher.doFinal(pass)
        sp.edit().putString(PASS_KEY, Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
        return pass
    }
}
