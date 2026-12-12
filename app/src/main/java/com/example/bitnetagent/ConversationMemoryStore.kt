package com.example.bitnetagent

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class StoredConversationMessage(
    val role: String,
    val content: String,
    val createdAt: Long,
)

/** Small app-private SQLite conversation store; no network sync or analytics. */
class ConversationMemoryStore(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX messages_created_at_idx ON messages(created_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the initial schema. Future migrations must preserve user history.
    }

    fun add(role: String, content: String) {
        if (content.isBlank()) return
        val values = ContentValues().apply {
            put("role", role)
            put("content", content)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("messages", null, values)
        prune(MAX_MESSAGES)
    }

    fun recent(limit: Int = 80): List<StoredConversationMessage> {
        val safeLimit = limit.coerceIn(1, MAX_MESSAGES)
        val result = ArrayList<StoredConversationMessage>()
        readableDatabase.query(
            "messages",
            arrayOf("role", "content", "created_at"),
            null,
            null,
            null,
            null,
            "id DESC",
            safeLimit.toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += StoredConversationMessage(
                    role = cursor.getString(0),
                    content = cursor.getString(1),
                    createdAt = cursor.getLong(2),
                )
            }
        }
        return result.asReversed()
    }

    fun clear() {
        writableDatabase.delete("messages", null, null)
    }

    private fun prune(maxMessages: Int) {
        writableDatabase.execSQL(
            "DELETE FROM messages WHERE id NOT IN (SELECT id FROM messages ORDER BY id DESC LIMIT ?)",
            arrayOf(maxMessages),
        )
    }

    companion object {
        private const val DATABASE_NAME = "assistant_memory.db"
        private const val DATABASE_VERSION = 1
        private const val MAX_MESSAGES = 500
    }
}
