package com.aiguitarcoach.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lokal SQLite (schema v4). Indeholder:
 * - sessions        : gennemførte øvepas
 * - exercise_records: maxCleanBpm pr. øvelse
 * - chat_messages   : coach-historik
 * - custom_exercises: importerede øvelser (JSON-tekst)
 * - gear_profile/pedals/tone_presets: Amp & Tone (gear-profil + presets)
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
        createGearTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Bevar øvelsesdata ved opgraderinger; sessions kan genbygges.
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS custom_exercises (id TEXT PRIMARY KEY, json TEXT NOT NULL)")
        }
        // v3: Amp & Tone-tabeller tilføjes uden at røre eksisterende data.
        if (oldVersion < 3) {
            createGearTables(db)
        }
        // v4: sections_json på tone_presets (gamle presets får tom liste = én samlet indstilling).
        if (oldVersion < 4) {
            runCatching {
                db.execSQL("ALTER TABLE tone_presets ADD COLUMN sections_json TEXT NOT NULL DEFAULT '[]'")
            }
        }
        // v5: guitar-knopper — gear får standard-labels (Volume/Tone), presets får tom liste.
        if (oldVersion < 5) {
            runCatching {
                db.execSQL(
                    "ALTER TABLE gear_profile ADD COLUMN guitar_knobs_json TEXT NOT NULL DEFAULT '[\"Volume\",\"Tone\"]'"
                )
                db.execSQL("ALTER TABLE tone_presets ADD COLUMN guitar_knobs_json TEXT NOT NULL DEFAULT '[]'")
            }
        }
    }

    /** Amp & Tone-tabeller (v3): gear-profil (singleton), pedaler, tone-presets. */
    private fun createGearTables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS gear_profile (
                id INTEGER PRIMARY KEY,
                guitar_name TEXT NOT NULL DEFAULT '',
                pickups TEXT NOT NULL DEFAULT '',
                amp_name TEXT NOT NULL DEFAULT '',
                amp_channels TEXT NOT NULL DEFAULT 'Clean, Crunch, Lead',
                amp_knobs_json TEXT NOT NULL DEFAULT '[]',
                guitar_knobs_json TEXT NOT NULL DEFAULT '["Volume","Tone"]'
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS pedals (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                type TEXT NOT NULL DEFAULT '',
                knobs_json TEXT NOT NULL DEFAULT '[]',
                sort_order INTEGER NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS tone_presets (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                song_name TEXT NOT NULL DEFAULT '',
                artist TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                guitar_pickup TEXT NOT NULL DEFAULT '',
                amp_channel TEXT NOT NULL DEFAULT 'Clean',
                amp_knobs_json TEXT NOT NULL DEFAULT '[]',
                pedal_settings_json TEXT NOT NULL DEFAULT '[]',
                sections_json TEXT NOT NULL DEFAULT '[]',
                guitar_knobs_json TEXT NOT NULL DEFAULT '[]',
                vibe TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )"""
        )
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

    // ---------- Gear profile (Amp & Tone) ----------

    fun loadGearProfile(): GearProfile {
        val pedals = loadPedals()
        var gear = GearProfile(pedals = pedals)
        readableDatabase.query(
            "gear_profile", null, "id = ?", arrayOf("1"), null, null, null
        ).use { c ->
            if (c.moveToFirst()) {
                val knobs = decodeKnobs(c.str("amp_knobs_json"))
                val guitarKnobLabels = decodeStringList(c.str("guitar_knobs_json"))
                gear = GearProfile(
                    guitarName = c.str("guitar_name"),
                    pickups = c.str("pickups"),
                    ampName = c.str("amp_name"),
                    ampChannels = c.str("amp_channels").ifBlank { "Clean, Crunch, Lead" },
                    ampKnobs = knobs.ifEmpty { defaultAmpKnobs() },
                    guitarKnobs = guitarKnobLabels.ifEmpty { defaultGuitarKnobLabels() },
                    pedals = pedals
                )
            }
        }
        return gear
    }

    fun saveGearProfile(profile: GearProfile) {
        val values = ContentValues().apply {
            put("id", 1)
            put("guitar_name", profile.guitarName)
            put("pickups", profile.pickups)
            put("amp_name", profile.ampName)
            put("amp_channels", profile.ampChannels)
            put("amp_knobs_json", encodeKnobs(profile.ampKnobs))
            put("guitar_knobs_json", encodeStringList(profile.guitarKnobs))
        }
        writableDatabase.insertWithOnConflict("gear_profile", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadPedals(): List<PedalItem> {
        val out = mutableListOf<PedalItem>()
        readableDatabase.query(
            "pedals", null, null, null, null, null, "sort_order ASC, id ASC"
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    PedalItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        name = c.str("name"),
                        type = c.str("type"),
                        knobs = decodeStringList(c.str("knobs_json")),
                        sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order"))
                    )
                )
            }
        }
        return out
    }

    fun insertPedal(pedal: PedalItem): Long {
        val values = ContentValues().apply {
            put("name", pedal.name)
            put("type", pedal.type)
            put("knobs_json", encodeStringList(pedal.knobs))
            put("sort_order", pedal.sortOrder)
        }
        return writableDatabase.insert("pedals", null, values)
    }

    fun updatePedal(pedal: PedalItem) {
        val values = ContentValues().apply {
            put("name", pedal.name)
            put("type", pedal.type)
            put("knobs_json", encodeStringList(pedal.knobs))
            put("sort_order", pedal.sortOrder)
        }
        writableDatabase.update("pedals", values, "id = ?", arrayOf(pedal.id.toString()))
    }

    fun deletePedal(id: Long) {
        writableDatabase.delete("pedals", "id = ?", arrayOf(id.toString()))
    }

    // ---------- Tone presets ----------

    fun loadTonePresets(): List<TonePreset> {
        val out = mutableListOf<TonePreset>()
        readableDatabase.query(
            "tone_presets", null, null, null, null, null, "created_at DESC, id DESC"
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    TonePreset(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        title = c.str("title"),
                        songName = c.str("song_name"),
                        artist = c.str("artist"),
                        notes = c.str("notes"),
                        guitarPickup = c.str("guitar_pickup"),
                        ampChannel = c.str("amp_channel").ifBlank { "Clean" },
                        ampKnobs = decodeKnobs(c.str("amp_knobs_json")),
                        guitarKnobs = decodeKnobs(c.str("guitar_knobs_json")),
                        pedalSettings = decodePedalSettings(c.str("pedal_settings_json")),
                        sections = decodeToneSectionsJson(c.str("sections_json")),
                        vibe = c.str("vibe"),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    fun insertTonePreset(preset: TonePreset): Long {
        val values = presetToValues(preset)
        return writableDatabase.insert("tone_presets", null, values)
    }

    fun updateTonePreset(preset: TonePreset) {
        writableDatabase.update(
            "tone_presets", presetToValues(preset), "id = ?", arrayOf(preset.id.toString())
        )
    }

    fun deleteTonePreset(id: Long) {
        writableDatabase.delete("tone_presets", "id = ?", arrayOf(id.toString()))
    }

    private fun presetToValues(preset: TonePreset): ContentValues = ContentValues().apply {
        put("title", preset.title)
        put("song_name", preset.songName)
        put("artist", preset.artist)
        put("notes", preset.notes)
        put("guitar_pickup", preset.guitarPickup)
        put("amp_channel", preset.ampChannel)
        put("amp_knobs_json", encodeKnobs(preset.ampKnobs))
        put("guitar_knobs_json", encodeKnobs(preset.guitarKnobs))
        put("pedal_settings_json", encodePedalSettings(preset.pedalSettings))
        put("sections_json", encodeToneSectionsJson(preset.sections))
        put("vibe", preset.vibe)
        put("created_at", preset.createdAt)
    }

    // ---------- JSON-kodning for Amp & Tone ----------

    private fun encodeKnobs(knobs: List<AmpKnobSetting>): String =
        encodeAmpKnobsJson(knobs)

    private fun decodeKnobs(json: String): List<AmpKnobSetting> =
        decodeAmpKnobsJson(json)

    private fun encodeStringList(items: List<String>): String = encodeStringListJson(items)

    private fun decodeStringList(json: String): List<String> = decodeStringListJson(json)

    private fun encodePedalSettings(settings: List<PedalSetting>): String {
        val arr = JSONArray()
        for (setting in settings) {
            arr.put(
                JSONObject()
                    .put("pedalName", setting.pedalName)
                    .put("enabled", setting.enabled)
                    .put("settings", setting.settings)
            )
        }
        return arr.toString()
    }

    private fun decodePedalSettings(json: String): List<PedalSetting> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            PedalSetting(
                pedalName = obj.optString("pedalName").trim(),
                enabled = obj.optBoolean("enabled", false),
                settings = obj.optString("settings")
            )
        }.filter { it.pedalName.isNotBlank() }
    }.getOrDefault(emptyList())

    private fun android.database.Cursor.str(column: String): String =
        getString(getColumnIndexOrThrow(column)) ?: ""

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
        const val DB_VERSION = 5
    }
}
