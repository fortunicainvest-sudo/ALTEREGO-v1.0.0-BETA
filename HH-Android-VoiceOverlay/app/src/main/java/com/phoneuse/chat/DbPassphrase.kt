package com.phoneuse.chat

import android.content.Context
import com.phoneuse.security.KeystoreSecretBox
import java.security.SecureRandom
import java.util.Base64

/**
 * The passphrase SQLCipher opens chat.db with. Same convention as [com.phoneuse.ui.LaunchTargets.LaunchToken]:
 * a random value, sealed via Keystore-backed [KeystoreSecretBox], kept in its own private preferences file —
 * never in plain text, never hard-coded. Generated once per install; the same string every time after that,
 * so the same encrypted file can be reopened.
 *
 * Returned as a String (the Base64 encoding of 32 random bytes), not a raw byte array: SQLCipher's Android
 * `SQLiteOpenHelper.getWritableDatabase(password: String)` / `getReadableDatabase(password: String)` is its
 * most consistently documented entry point across versions; it derives the actual encryption key from this
 * string via PBKDF2 internally.
 */
object DbPassphrase {
    private const val PREFS = "phoneuse_db_prefs"
    private const val KEY = "db_passphrase"
    private const val KEYSTORE_ALIAS = "phoneuse_db_passphrase"
    private const val KEY_BYTES = 32

    fun of(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val box = KeystoreSecretBox(KEYSTORE_ALIAS)

        val stored = prefs.getString(KEY, null)
        val opened = stored?.let { box.open(it) }
        if (opened != null) return opened

        val generated = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        val passphrase = Base64.getEncoder().encodeToString(generated)
        prefs.edit().putString(KEY, box.seal(passphrase)).apply()
        return passphrase
    }
}
