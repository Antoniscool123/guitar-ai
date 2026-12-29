package com.aiguitarcoach.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Indlæser starter-pack fra assets + brugerdefinerede øvelser fra DB. */
class ExerciseRepository(
    private val context: Context,
    private val database: LocalDatabase
) {
    @Volatile
    private var starterCache: List<Exercise>? = null

    private val _customExercises = MutableStateFlow<List<Exercise>>(emptyList())

    /** Reaktiv liste af brugerens egne øvelser (custom_exercises) — opdateres ved tilføj/slet. */
    val customExercisesFlow: StateFlow<List<Exercise>> = _customExercises.asStateFlow()

    suspend fun loadStarterPack(): List<Exercise> = withContext(Dispatchers.IO) {
        starterCache?.let { return@withContext it }
        val parsed = try {
            val text = context.assets.open("exercises/starter_pack.json")
                .bufferedReader().use { it.readText() }
            parsePack(text)
        } catch (_: Exception) {
            emptyList()
        }
        starterCache = parsed
        parsed
    }

    suspend fun loadCustomExercises(): List<Exercise> = withContext(Dispatchers.IO) {
        database.customExerciseJsons().mapNotNull { runCatching { parseExercise(JSONObject(it)) }.getOrNull() }
    }

    suspend fun allExercises(): List<Exercise> =
        (loadStarterPack() + loadCustomExercises()).distinctBy { it.id }

    suspend fun refreshCustomExercises() {
        _customExercises.value = loadCustomExercises()
    }

    suspend fun addCustomExercise(exercise: Exercise) = withContext(Dispatchers.IO) {
        database.putCustomExerciseJson(exercise.id, exerciseToJson(exercise).toString())
        _customExercises.value = loadCustomExercises()
    }

    suspend fun deleteCustomExercise(id: String) = withContext(Dispatchers.IO) {
        database.deleteCustomExercise(id)
        _customExercises.value = loadCustomExercises()
    }

    fun isCustomExercise(id: String): Boolean = _customExercises.value.any { it.id == id }

    fun recordFor(exerciseId: String): ExerciseRecord? = database.recordFor(exerciseId)

    fun saveRecordIfHigher(exerciseId: String, bpm: Int): Boolean =
        database.saveRecordIfHigher(exerciseId, bpm)

    // ---------- JSON ----------

    fun parsePack(json: String): List<Exercise> {
        val root = JSONObject(json)
        val arr: JSONArray = root.optJSONArray("exercises") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            runCatching { parseExercise(arr.getJSONObject(i)) }.getOrNull()
        }
    }

    fun parseExercise(obj: JSONObject): Exercise {
        val notesArr = obj.optJSONArray("notes") ?: JSONArray()
        val notes = (0 until notesArr.length()).map { i ->
            val n = notesArr.getJSONObject(i)
            NoteEvent(
                beat = n.optDouble("beat", 0.0).toFloat(),
                string = n.optInt("string", 6),
                fret = n.optInt("fret", 0),
                finger = n.optInt("finger", 0),
                durationBeats = n.optDouble("durationBeats", 1.0).toFloat()
            )
        }
        return Exercise(
            id = obj.getString("id"),
            title = obj.optString("title", obj.getString("id")),
            category = ExerciseCategory.fromJson(obj.optString("category", "SINGLE")),
            difficulty = obj.optInt("difficulty", 2).coerceIn(1, 5),
            tuning = runCatching { Tuning.valueOf(obj.optString("tuning", "STANDARD")) }
                .getOrDefault(Tuning.STANDARD),
            startBpm = obj.optInt("startBpm", 70),
            targetBpm = obj.optInt("targetBpm", 110),
            description = obj.optString("description", ""),
            notes = notes.sortedBy { it.beat },
            coachNote = obj.optString("coachNote", "")
        )
    }

    fun exerciseToJson(exercise: Exercise): JSONObject {
        val notes = JSONArray()
        exercise.notes.forEach { n ->
            notes.put(
                JSONObject()
                    .put("beat", n.beat.toDouble())
                    .put("string", n.string)
                    .put("fret", n.fret)
                    .put("finger", n.finger)
                    .put("durationBeats", n.durationBeats.toDouble())
            )
        }
        return JSONObject()
            .put("id", exercise.id)
            .put("title", exercise.title)
            .put("category", exercise.category.name)
            .put("difficulty", exercise.difficulty)
            .put("tuning", exercise.tuning.name)
            .put("startBpm", exercise.startBpm)
            .put("targetBpm", exercise.targetBpm)
            .put("description", exercise.description)
            .put("coachNote", exercise.coachNote)
            .put("notes", notes)
    }

    fun exportAllJson(exercises: List<Exercise>): String {
        val arr = JSONArray()
        exercises.forEach { arr.put(exerciseToJson(it)) }
        return JSONObject().put("exercises", arr).toString(2)
    }
}
