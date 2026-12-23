package com.phoneuse.chat

import android.content.Context
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SQLiteOpenHelper

/**
 * The one open helper for `chat.db`, shared by conversations, memories, app tips and search, so a single
 * connection pool serves the file and every table upgrades together ([ChatDbSchema]).
 *
 * Backed by SQLCipher rather than the framework's own SQLiteOpenHelper: this file can hold text read out of
 * other apps' screens (messages, notifications...), which deserves the same at-rest protection as the API
 * key. [passphrase] comes from [DbPassphrase] — generated once, kept sealed via Keystore, never hard-coded.
 */
class ChatDb private constructor(context: Context, private val passphrase: String) :
    SQLiteOpenHelper(context, NAME, null, ChatDbSchema.VERSION) {

    val readable: SQLiteDatabase get() = getReadableDatabase(passphrase)
    val writable: SQLiteDatabase get() = getWritableDatabase(passphrase)

    override fun onCreate(db: SQLiteDatabase) {
        ChatDbSchema.create.forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        ChatDbSchema.migrations(oldVersion, newVersion).forEach(db::execSQL)
    }

    companion object {
        const val NAME = "chat.db"

        @Volatile private var instance: ChatDb? = null

        fun get(context: Context): ChatDb =
            instance ?: synchronized(this) {
                instance ?: run {
                    SQLiteDatabase.loadLibs(context) // Required once before any SQLCipher access.
                    ChatDb(context.applicationContext, DbPassphrase.of(context)).also { instance = it }
                }
            }
    }
}
