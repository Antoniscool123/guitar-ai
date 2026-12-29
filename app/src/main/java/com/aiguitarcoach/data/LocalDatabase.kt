package com.aiguitarcoach.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Lokal SQLite (schema v2). Indeholder:
 * - sessions        : gennemførte øvepas
 * - exercise_records: maxCleanBpm pr. øvelse
 * - chat_messages   : coach-historik
 * - custom_exercises: importerede øvelser (JSON-tekst)
 */
class LocalDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE sessions (
                id INTEGER PRIMARY KEY,
                exercise_id TEXT NOT NULL,
                exercise_title TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                target_bpm INTEGER NOT NULL,
                achieved_bpm INTEGER NOT NULL,
                accuracy_pct REAL NOT NULL,
                avg_timing_ms REAL NOT NULL,
                timing_bias TEXT NOT NULL,
                weak_transitions TEXT NOT NULL,
                pitch_note TEXT NOT NULL,
                is_new_record INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE exercise_records (
                exercise_id TEXT PRIMARY KEY,
                max_clean_bpm INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE chat_messages (
                id TEXT PRIMARY KEY,
                is_user INTEGER NOT NULL,
                content TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                debug TEXT
            )"""
        )
        db.execSQL(
            """CREATE TABLE custom_exercises (
                id TEXT PRIMARY KEY,
                json TEXT NOT NULL
            )"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Bevar øvelsesdata ved opgraderinger; sessions kan genbygges.
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS custom_exercises (id TEXT PRIMARY KEY, json TEXT NOT NULL)")
        }
    }

    // ---------- Sessions ----------

    fun insertSession(session: PracticeSession) {
        val values = ContentValues().apply {
            put("id", session.id)
            put("exercise_id", session.exerciseId)
            put("exercise_title", session.exerciseTitle)
            put("timestamp", session.timestamp)
            put("target_bpm", session.targetBpm)
            put("achieved_bpm", session.achievedBpm)
            put("accuracy_pct", session.accuracyPct)
            put("avg_timing_ms", session.avgTimingMs)
            put("timing_bias", session.timingBias.name)
            put("weak_transitions", encodeWeak(session.weakTransitions))
            put("pitch_note", session.pitchNote)
            put("is_new_record", if (session.isNewRecord) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("sessions", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recentSessions(limit: Int = 50): List<PracticeSession> {
        val out = mutableListOf<PracticeSession>()
        readableDatabase.query(
            "sessions", null, null, null, null, null, "timestamp DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) out.add(c.toSession())
        }
        return out
    }

    fun sessionsForExercise(exerciseId: String, limit: Int = 100): List<PracticeSession> {
        val out = mutableListOf<PracticeSession>()
        readableDatabase.query(
            "sessions", null, "exercise_id = ?", arrayOf(exerciseId), null, null,
            "timestamp DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) out.add(c.toSession())
        }
        return out
    }

    fun deleteAllSessions() {
        writableDatabase.delete("sessions", null, null)
        writableDatabase.delete("exercise_records", null, null)
    }

    // ---------- Records ----------

    fun recordFor(exerciseId: String): ExerciseRecord? {
        readableDatabase.query(
            "exercise_records", null, "exercise_id = ?", arrayOf(exerciseId), null, null, null
        ).use { c ->
            if (c.moveToFirst()) {
                return ExerciseRecord(
                    exerciseId = c.getString(c.getColumnIndexOrThrow("exercise_id")),
                    maxCleanBpm = c.getInt(c.getColumnIndexOrThrow("max_clean_bpm")),
                    updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
                )
            }
        }
        return null
    }

    /** Gemmer kun hvis ny BPM er højere. Returnerer true ved ny rekord. */
    fun saveRecordIfHigher(exerciseId: String, bpm: Int): Boolean {
        val existing = recordFor(exerciseId)
        if (existing != null && existing.maxCleanBpm >= bpm) return false
        val values = ContentValues().apply {
            put("exercise_id", exerciseId)
            put("max_clean_bpm", bpm)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("exercise_records", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        return true
    }

    // ---------- Chat ----------

    fun insertChatMessage(message: ChatMessage) {
        val values = ContentValues().apply {
            put("id", message.id)
            put("is_user", if (message.isUser) 1 else 0)
            put("content", message.content)
            put("timestamp", message.timestamp)
            put("debug", message.debug)
        }
        writableDatabase.insertWithOnConflict("chat_messages", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun recentChatMessages(limit: Int = 100): List<ChatMessage> {
        val out = mutableListOf<ChatMessage>()
        readableDatabase.query(
            "chat_messages", null, null, null, null, null, "timestamp ASC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ChatMessage(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        isUser = c.getInt(c.getColumnIndexOrThrow("is_user")) == 1,
                        content = c.getString(c.getColumnIndexOrThrow("content")) ?: "",
                        timestamp = c.getLong(c.getColumnIndexOrThrow("timestamp")),
                        debug = c.getString(c.getColumnIndexOrThrow("debug"))
                    )
                )
            }
        }
        return out
    }

    fun clearChat() = writableDatabase.delete("chat_messages", null, null)

    // ---------- Custom exercises ----------

    fun putCustomExerciseJson(id: String, json: String) {
        val values = ContentValues().apply {
            put("id", id)
            put("json", json)
        }
        writableDatabase.insertWithOnConflict("custom_exercises", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteCustomExercise(id: String) {
        writableDatabase.delete("custom_exercises", "id = ?", arrayOf(id))
    }

    fun customExerciseJsons(): List<String> {
        val out = mutableListOf<String>()
        readableDatabase.query("custom_exercises", arrayOf("json"), null, null, null, null, null).use { c ->
            while (c.moveToNext()) c.getString(0)?.let { out.add(it) }
        }
        return out
    }

    // ---------- Helpers ----------

    private fun encodeWeak(list: List<WeakTransition>): String =
        list.joinToString(";") { "${it.fromString}:${it.fromFret}>${it.toString}:${it.toFret}#${it.misses}" }

    private fun decodeWeak(text: String?): List<WeakTransition> {
        if (text.isNullOrBlank()) return emptyList()
        return text.split(";").mapNotNull { token ->
            try {
                val (move, misses) = token.split("#")
                val (from, to) = move.split(">")
                val (fs, ff) = from.split(":")
                val (ts, tf) = to.split(":")
                WeakTransition(ff.toInt(), tf.toInt(), fs.toInt(), ts.toInt(), misses.toInt())
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun android.database.Cursor.toSession(): PracticeSession = PracticeSession(
        id = getLong(getColumnIndexOrThrow("id")),
        exerciseId = getString(getColumnIndexOrThrow("exercise_id")) ?: "",
        exerciseTitle = getString(getColumnIndexOrThrow("exercise_title")) ?: "",
        timestamp = getLong(getColumnIndexOrThrow("timestamp")),
        targetBpm = getInt(getColumnIndexOrThrow("target_bpm")),
        achievedBpm = getInt(getColumnIndexOrThrow("achieved_bpm")),
        accuracyPct = getDouble(getColumnIndexOrThrow("accuracy_pct")),
        avgTimingMs = getDouble(getColumnIndexOrThrow("avg_timing_ms")),
        timingBias = runCatching {
            TimingBias.valueOf(getString(getColumnIndexOrThrow("timing_bias")))
        }.getOrDefault(TimingBias.PRECISE),
        weakTransitions = decodeWeak(getString(getColumnIndexOrThrow("weak_transitions"))),
        pitchNote = getString(getColumnIndexOrThrow("pitch_note")) ?: "—",
        isNewRecord = getInt(getColumnIndexOrThrow("is_new_record")) == 1
    )

    companion object {
        const val DB_NAME = "guitar_coach.db"
        const val DB_VERSION = 2
    }
}
