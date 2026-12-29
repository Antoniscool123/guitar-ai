package com.aiguitarcoach.domain

import com.aiguitarcoach.data.Exercise
import com.aiguitarcoach.data.ExerciseCategory
import com.aiguitarcoach.data.NoteEvent
import com.aiguitarcoach.data.Tuning

/**
 * Parser simpel ASCII-tab (6 linjer markeret e B G D A E) til NoteEvents.
 * Hver "|...|" blok er én takt à 4 slag; noter placeres lineært efter
 * deres kolonneposition i blokken. "x" ignoreres, tal = båndnummer.
 */
object TabParser {
    private val STRING_ORDER = listOf(1, 2, 3, 4, 5, 6) // e B G D A E

    fun parse(text: String, startBeatsPerMeasure: Float = 4f): List<NoteEvent> {
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.contains('|') && it.contains('-') }
            .toList()
        if (lines.isEmpty()) return emptyList()

        // Korteste fælles blok-struktur: splitter hver linje i måleblokke.
        val blocksPerLine: List<List<String>> = lines.map { line ->
            line.split('|').map { it }.filter { it.isNotBlank() || it.isNotEmpty() }
                .drop(if (line.startsWith("|")) 0 else 0)
        }
        val measureCount = blocksPerLine.maxOfOrNull { it.size } ?: 0
        if (measureCount == 0) return emptyList()

        val events = mutableListOf<NoteEvent>()
        for (measure in 0 until measureCount) {
            // Find maks antal token-positioner i denne takt på tværs af strenge.
            data class Raw(val string: Int, val fret: Int, val column: Float)
            val raws = mutableListOf<Raw>()
            var maxColumn = 1f
            for ((lineIndex, blocks) in blocksPerLine.withIndex()) {
                val string = STRING_ORDER.getOrElse(lineIndex) { 6 }
                val block = blocks.getOrNull(measure) ?: continue
                val tokenRegex = Regex("""\d+|x""")
                for (match in tokenRegex.findAll(block)) {
                    val token = match.value
                    if (token == "x") continue
                    val fret = token.toIntOrNull() ?: continue
                    val column = match.range.first.toFloat()
                    if (column + 1 > maxColumn) maxColumn = column + 1f
                    raws.add(Raw(string, fret, column))
                }
            }
            if (raws.isEmpty()) continue
            for (raw in raws) {
                val beat = measure * startBeatsPerMeasure +
                    (raw.column / maxColumn) * startBeatsPerMeasure
                events.add(
                    NoteEvent(
                        beat = beat,
                        string = raw.string,
                        fret = raw.fret,
                        finger = 0,
                        durationBeats = startBeatsPerMeasure / 4f
                    )
                )
            }
        }
        return events.sortedBy { it.beat }
    }

    /** Bygger en komplet Exercise fra importeret tab-tekst. */
    fun parseToExercise(
        text: String,
        title: String,
        id: String = "custom_${System.currentTimeMillis()}",
        startBpm: Int = 70,
        targetBpm: Int = 110
    ): Exercise? {
        val notes = parse(text)
        if (notes.isEmpty()) return null
        return Exercise(
            id = id,
            title = title.ifBlank { "Importeret tab" },
            category = ExerciseCategory.CUSTOM,
            difficulty = 3,
            tuning = Tuning.STANDARD,
            startBpm = startBpm,
            targetBpm = targetBpm,
            description = "Importeret fra ASCII-tab.",
            notes = notes
        )
    }
}
