package com.aiguitarcoach

import com.aiguitarcoach.ai.ChatOnceResult
import com.aiguitarcoach.ai.ExerciseGenerateResult
import com.aiguitarcoach.ai.ExerciseGenerator
import com.aiguitarcoach.ai.ExerciseRequest
import com.aiguitarcoach.ai.FallbackExerciseBuilder
import com.aiguitarcoach.ai.LlmMessage
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.ExerciseCategory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseGeneratorTest {

    private val request = ExerciseRequest(
        wish = "hurtige skift mellem E5, G5 og A5",
        focus = ExerciseCategory.POWER,
        difficulty = 2,
        bars = 4,
        startBpm = 80
    )

    private val validText =
        """{"title":"Power Skift","category":"POWER","difficulty":2,"tuning":"STANDARD",""" +
            """"startBpm":80,"targetBpm":110,"description":"d","coachNote":"tip",""" +
            """"notes":[{"beat":0,"string":6,"fret":2,"finger":1,"durationBeats":2},""" +
            """{"beat":0,"string":5,"fret":2,"finger":3,"durationBeats":2},""" +
            """{"beat":2,"string":6,"fret":3,"finger":1,"durationBeats":2},""" +
            """{"beat":2,"string":5,"fret":3,"finger":3,"durationBeats":2}]}"""

    private val invalidText =
        """{"title":"Power Skift","category":"POWER","difficulty":2,"tuning":"STANDARD",""" +
            """"startBpm":80,"targetBpm":110,"description":"d","coachNote":"tip",""" +
            """"notes":[{"beat":0,"string":9,"fret":2,"finger":1,"durationBeats":2},""" +
            """{"beat":2,"string":6,"fret":3,"finger":1,"durationBeats":2},""" +
            """{"beat":4,"string":6,"fret":5,"finger":1,"durationBeats":2},""" +
            """{"beat":6,"string":6,"fret":3,"finger":1,"durationBeats":2}]}"""

    private class Harness(script: List<ChatOnceResult>) {
        val remaining = script.toMutableList()
        val formats = mutableListOf<String?>()
        val calls = mutableListOf<List<LlmMessage>>()
        val generator = ExerciseGenerator { messages, format ->
            calls += messages
            formats += format?.optString("type")
            if (remaining.isEmpty()) {
                ChatOnceResult.NetworkFailure("script opbrugt")
            } else {
                remaining.removeAt(0)
            }
        }
    }

    @Test
    fun schemaBuiltWithoutMinMaxConstraints() {
        val format = ExerciseGenerator.buildSchemaResponseFormat()
        assertEquals("json_schema", format.optString("type"))
        val schemaText = format.toString()
        assertTrue(!schemaText.contains("minimum"))
        assertTrue(!schemaText.contains("maximum"))
        assertTrue(!schemaText.contains("minLength"))
        assertTrue(!schemaText.contains("maxLength"))
        assertTrue(schemaText.contains("additionalProperties"))
        assertEquals("json_object", ExerciseGenerator.buildJsonObjectResponseFormat().optString("type"))
    }

    @Test
    fun systemPromptContainsJsonAndExample() {
        val prompt = ExerciseGenerator.buildSystemPrompt(CoachLanguage.DANSK, request)
        assertTrue(prompt.contains("json"))
        assertTrue(prompt.contains("\"notes\""))
        assertTrue(prompt.contains("\"string\""))
    }

    @Test
    fun schema400FallsBackToJsonObject() = runBlocking {
        val harness = Harness(
            listOf(
                ChatOnceResult.HttpFailure(400, null),
                ChatOnceResult.Success(validText, "stop")
            )
        )
        val result = harness.generator.generate(request, CoachLanguage.DANSK)
        assertTrue(result is ExerciseGenerateResult.Success)
        assertEquals(listOf("json_schema", "json_object"), harness.formats)
    }

    @Test
    fun schemaAndJsonObjectRejectedFallsBackToPlainWithFences() = runBlocking {
        val harness = Harness(
            listOf(
                ChatOnceResult.HttpFailure(422, null),
                ChatOnceResult.HttpFailure(400, null),
                ChatOnceResult.Success("```json\n$validText\n```", "stop")
            )
        )
        val result = harness.generator.generate(request, CoachLanguage.DANSK)
        assertTrue(result is ExerciseGenerateResult.Success)
        assertEquals(listOf("json_schema", "json_object", null), harness.formats)
    }

    @Test
    fun lengthFinishReasonRetriesOnceThenFails() = runBlocking {
        val harness = Harness(
            listOf(
                ChatOnceResult.Success(validText, "length"),
                ChatOnceResult.Success(validText, "length")
            )
        )
        val result = harness.generator.generate(request, CoachLanguage.DANSK)
        assertTrue(result is ExerciseGenerateResult.Failed)
        val failed = result as ExerciseGenerateResult.Failed
        assertTrue(failed.errors.joinToString().contains("length"))
        assertEquals(2, harness.formats.size)
    }

    @Test
    fun validationErrorRetriedWithFeedback() = runBlocking {
        val harness = Harness(
            listOf(
                ChatOnceResult.Success(invalidText, "stop"),
                ChatOnceResult.Success(validText, "stop")
            )
        )
        val result = harness.generator.generate(request, CoachLanguage.DANSK)
        assertTrue(result is ExerciseGenerateResult.Success)
        // Andet kald skal indeholde assistent-svaret + fejl-feedback til brugeren.
        val retryMessages = harness.calls[1]
        assertTrue(retryMessages.any { it.role == "assistant" })
        val feedback = retryMessages.lastOrNull { it.role == "user" }?.content.orEmpty()
        assertTrue(feedback.contains("string"))
        assertTrue(feedback.contains("ugyldig"))
    }

    @Test
    fun notConfiguredShortCircuits() = runBlocking {
        val harness = Harness(listOf(ChatOnceResult.NotConfigured))
        val result = harness.generator.generate(request, CoachLanguage.DANSK)
        assertTrue(result is ExerciseGenerateResult.NotConfigured)
        assertEquals(1, harness.formats.size)
    }

    @Test
    fun http500FailsWithoutFormatFallback() = runBlocking {
        val harness = Harness(listOf(ChatOnceResult.HttpFailure(500, null)))
        val result = harness.generator.generate(request, CoachLanguage.DANSK)
        assertTrue(result is ExerciseGenerateResult.Failed)
        assertTrue((result as ExerciseGenerateResult.Failed).message.contains("500"))
        assertEquals(listOf("json_schema"), harness.formats)
    }

    @Test
    fun offlineFallbackChromatic() {
        val exercise = FallbackExerciseBuilder.build(
            request.copy(focus = ExerciseCategory.SINGLE, wish = "opvarmning"),
            CoachLanguage.DANSK
        )
        assertTrue(exercise.id.startsWith("offline_"))
        assertTrue(exercise.notes.size >= 4)
        assertTrue(exercise.notes.all { it.string in 1..6 && it.fret in 0..24 })
        val beats = exercise.notes.map { it.beat }
        assertEquals(beats.sorted(), beats)
    }

    @Test
    fun offlineFallbackPowerChords() {
        val exercise = FallbackExerciseBuilder.build(request, CoachLanguage.DANSK)
        assertEquals(ExerciseCategory.POWER, exercise.category)
        // Par af samtidige toner på streng 6+5 med samme bånd (spænd 0).
        val firstBeat = exercise.notes.filter { it.beat == 0f }
        assertEquals(2, firstBeat.size)
        assertEquals(firstBeat[0].fret, firstBeat[1].fret)
        assertTrue(exercise.notes.size >= 4)
    }
}
