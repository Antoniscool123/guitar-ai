package com.aiguitarcoach.ai

import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.CoachLanguage
import com.aiguitarcoach.data.GearProfile
import com.aiguitarcoach.data.PedalSetting
import com.aiguitarcoach.data.ToneSection
import com.aiguitarcoach.data.TonePreset
import com.aiguitarcoach.data.defaultAmpKnobs
import com.aiguitarcoach.data.defaultGuitarKnobValue
import org.json.JSONArray
import org.json.JSONObject

/** Brugerens ønsker til et tone-preset (fra Amp & Tone-skærmen). */
data class ToneRequest(
    val songName: String = "",
    val artist: String = "",
    val vibe: String = "",
    val gear: GearProfile = GearProfile()
)

sealed interface ToneGenerateResult {
    /**
     * @param offline sandt, når presetet kom fra den lokale fallback
     *   (ingen nøgle/netværk/fejl) — så viser UI'en en forklarende note.
     */
    data class Success(
        val preset: TonePreset,
        val offline: Boolean = false,
        val warning: String? = null
    ) : ToneGenerateResult

    data object Cancelled : ToneGenerateResult
}

/**
 * Genererer tone-presets via cloud-motoren (ikke-streamet, stream=false inde
 * i [CloudLlmEngine.chatOnce], 2048 tokens) med samme strukturerede
 * JSON-strategi som [ExerciseGenerator]:
 * 1) response_format json_schema (hvor understøttet, fx Gemini)
 * 2) ved HTTP 400/422: response_format json_object
 * 3) ved fortsat afvisning: uden response_format (JSON udtrækkes evt. fra fences)
 * Svaret afstemmes altid mod brugerens reelle gear: kun brugerens egne
 * amp-knapper og pedaler bruges, og knob-værdier clampes til 0..10.
 * Ved manglende nøgle/netværk/fejl bruges et deterministisk offline-preset
 * efter vibe (Clean/Blues/Classic Rock/Metal/Indie).
 */
class ToneGenerator(
    private val chatOnce: suspend (List<LlmMessage>, JSONObject?) -> ChatOnceResult
) {
    constructor(engine: CloudLlmEngine) : this({ messages, responseFormat ->
        engine.chatOnce(messages, TEMPERATURE, MAX_TOKENS, responseFormat)
    })

    suspend fun generate(request: ToneRequest, language: CoachLanguage): ToneGenerateResult {
        val da = language == CoachLanguage.DANSK
        var messages = listOf(
            LlmMessage("system", buildSystemPrompt(language, request)),
            LlmMessage("user", buildUserPrompt(language, request))
        )
        var lastErrors: List<String> = emptyList()

        // Ét automatisk retry ved valideringsfejl/afskåret svar.
        for (attempt in 0..1) {
            when (val result = callWithFormatFallback(messages)) {
                ChatOnceResult.NotConfigured -> return offlineSuccess(
                    request, language, notConfiguredWarning(da)
                )
                ChatOnceResult.Cancelled -> return ToneGenerateResult.Cancelled
                is ChatOnceResult.HttpFailure -> return offlineSuccess(
                    request, language, httpWarning(result.code, da)
                )
                is ChatOnceResult.NetworkFailure -> return offlineSuccess(
                    request, language,
                    if (da) {
                        "Ingen forbindelse — offline-preset baseret på din vibe."
                    } else {
                        "No connection — offline preset based on your vibe."
                    }
                )
                is ChatOnceResult.Success -> {
                    if (result.finishReason == "length") {
                        lastErrors = listOf(
                            if (da) {
                                "Svaret blev afskåret (finish_reason=length) — svar kortere og mere kompakt."
                            } else {
                                "The response was cut off (finish_reason=length) — reply shorter and more compact."
                            }
                        )
                    } else {
                        val preset = parseTonePreset(result.text, request)
                        if (preset != null) {
                            return ToneGenerateResult.Success(preset)
                        }
                        lastErrors = listOf(
                            if (da) {
                                "Svaret var ikke gyldig JSON med de krævede felter (title, ampKnobs, pedalSettings)."
                            } else {
                                "The reply was not valid JSON with the required fields (title, ampKnobs, pedalSettings)."
                            }
                        )
                    }
                    if (attempt < 1) {
                        messages = messages + listOf(
                            LlmMessage("assistant", result.text),
                            LlmMessage("user", buildRetryPrompt(language, request, lastErrors))
                        )
                    }
                }
            }
        }

        return offlineSuccess(request, language, invalidWarning(da, lastErrors))
    }

    private fun offlineSuccess(
        request: ToneRequest,
        language: CoachLanguage,
        warning: String
    ): ToneGenerateResult.Success =
        ToneGenerateResult.Success(
            preset = fallbackPreset(request, language),
            offline = true,
            warning = warning
        )

    /** json_schema → json_object → uden format (springer videre ved HTTP 400/422). */
    private suspend fun callWithFormatFallback(messages: List<LlmMessage>): ChatOnceResult {
        var result = chatOnce(messages, buildSchemaResponseFormat())
        if (result.isFormatRejection()) {
            result = chatOnce(messages, buildJsonObjectResponseFormat())
        }
        if (result.isFormatRejection()) {
            result = chatOnce(messages, null)
        }
        return result
    }

    private fun ChatOnceResult.isFormatRejection(): Boolean =
        this is ChatOnceResult.HttpFailure && (code == 400 || code == 422)

    private fun notConfiguredWarning(da: Boolean): String =
        if (da) {
            "Ingen API-nøgle gemt — her er et offline-preset efter din vibe. " +
                "Indsæt en nøgle under Indstillinger for at generere indstillinger tilpasset en konkret sang."
        } else {
            "No API key saved — here is an offline preset based on your vibe. " +
                "Add a key in Settings to generate settings tailored to a specific song."
        }

    private fun httpWarning(code: Int, da: Boolean): String = when (code) {
        401, 403 -> if (da) {
            "API-nøglen blev afvist (HTTP $code) — offline-preset i stedet. Tjek nøglen i Indstillinger."
        } else {
            "The API key was rejected (HTTP $code) — offline preset instead. Check the key in Settings."
        }
        429 -> if (da) {
            "For mange kald (429) — offline-preset i stedet. Prøv igen om et øjeblik."
        } else {
            "Rate limited (429) — offline preset instead. Try again in a moment."
        }
        else -> if (da) {
            "Udbyderen fejlede (HTTP $code) — offline-preset i stedet."
        } else {
            "The provider failed (HTTP $code) — offline preset instead."
        }
    }

    private fun invalidWarning(da: Boolean, errors: List<String>): String {
        val detail = errors.firstOrNull().orEmpty()
        return if (da) {
            "AI-svaret kunne ikke læses — offline-preset i stedet." +
                if (detail.isNotBlank()) " ($detail)" else ""
        } else {
            "The AI reply could not be parsed — offline preset instead." +
                if (detail.isNotBlank()) " ($detail)" else ""
        }
    }

    companion object {
        /** 2048 tokens til preset-JSON (stream=false inde i chatOnce). */
        const val MAX_TOKENS = 2048
        const val TEMPERATURE = 0.4f

        /** response_format med json_schema (strict, flad struktur). */
        fun buildSchemaResponseFormat(): JSONObject {
            val knobSchema = JSONObject()
                .put("type", "object")
                .put("additionalProperties", false)
                .put("required", JSONArray().put("label").put("value").put("reason"))
                .put(
                    "properties",
                    JSONObject()
                        .put("label", JSONObject().put("type", "string"))
                        .put("value", JSONObject().put("type", "number"))
                        .put("reason", JSONObject().put("type", "string"))
                )
            val pedalSchema = JSONObject()
                .put("type", "object")
                .put("additionalProperties", false)
                .put("required", JSONArray().put("pedalName").put("enabled").put("settings"))
                .put(
                    "properties",
                    JSONObject()
                        .put("pedalName", JSONObject().put("type", "string"))
                        .put("enabled", JSONObject().put("type", "boolean"))
                        .put("settings", JSONObject().put("type", "string"))
                )
            val sectionSchema = JSONObject()
                .put("type", "object")
                .put("additionalProperties", false)
                .put(
                    "required",
                    JSONArray()
                        .put("label").put("ampChannel").put("knobOverrides")
                        .put("guitarKnobOverrides").put("activePedals").put("tip")
                )
                .put(
                    "properties",
                    JSONObject()
                        .put("label", JSONObject().put("type", "string"))
                        .put("ampChannel", JSONObject().put("type", "string"))
                        .put(
                            "knobOverrides",
                            JSONObject().put("type", "array").put("items", knobSchema)
                        )
                        .put(
                            "guitarKnobOverrides",
                            JSONObject().put("type", "array").put("items", knobSchema)
                        )
                        .put(
                            "activePedals",
                            JSONObject()
                                .put("type", "array")
                                .put(
                                    "items",
                                    JSONObject()
                                        .put("type", "object")
                                        .put("additionalProperties", false)
                                        .put("required", JSONArray().put("pedalName").put("enabled"))
                                        .put(
                                            "properties",
                                            JSONObject()
                                                .put("pedalName", JSONObject().put("type", "string"))
                                                .put("enabled", JSONObject().put("type", "boolean"))
                                        )
                                )
                        )
                        .put("tip", JSONObject().put("type", "string"))
                )
            val schema = JSONObject()
                .put("type", "object")
                .put("additionalProperties", false)
                .put(
                    "required",
                    JSONArray()
                        .put("title").put("songName").put("artist").put("notes")
                        .put("guitarPickup").put("ampChannel").put("ampKnobs")
                        .put("pedalSettings").put("vibe").put("sections").put("guitarKnobs")
                )
                .put(
                    "properties",
                    JSONObject()
                        .put("title", JSONObject().put("type", "string"))
                        .put("songName", JSONObject().put("type", "string"))
                        .put("artist", JSONObject().put("type", "string"))
                        .put("notes", JSONObject().put("type", "string"))
                        .put("guitarPickup", JSONObject().put("type", "string"))
                        .put("ampChannel", JSONObject().put("type", "string"))
                        .put(
                            "ampKnobs",
                            JSONObject().put("type", "array").put("items", knobSchema)
                        )
                        .put(
                            "pedalSettings",
                            JSONObject().put("type", "array").put("items", pedalSchema)
                        )
                        .put(
                            "guitarKnobs",
                            JSONObject().put("type", "array").put("items", knobSchema)
                        )
                        .put("vibe", JSONObject().put("type", "string"))
                        .put(
                            "sections",
                            JSONObject().put("type", "array").put("items", sectionSchema)
                        )
                )
            return JSONObject()
                .put("type", "json_schema")
                .put(
                    "json_schema",
                    JSONObject()
                        .put("name", "guitar_tone_preset")
                        .put("strict", true)
                        .put("schema", schema)
                )
        }

        fun buildJsonObjectResponseFormat(): JSONObject =
            JSONObject().put("type", "json_object")

        /** Gear-sammendrag til prompterne: guitar, pickupper, amp, knapper, pedaler. */
        fun gearSummary(gear: GearProfile): String {
            val pedals = gear.pedals.joinToString("; ") { pedal ->
                "${pedal.name} (${pedal.type.ifBlank { "pedal" }}; knobs: " +
                    pedal.knobs.joinToString(", ").ifBlank { "-" } + ")"
            }
            return "Guitar: ${gear.guitarName.ifBlank { "(unknown)" }} | " +
                "Pickups: ${gear.pickups.ifBlank { "(unknown)" }}\n" +
                "Guitar knobs (ONLY these labels, values 0-10): " +
                gear.guitarKnobs.joinToString(", ").ifBlank { "(none)" } + "\n" +
                "Amp: ${gear.ampName.ifBlank { "(unknown)" }} | " +
                "Channels: ${gear.channels.joinToString(", ").ifBlank { "Clean, Crunch, Lead" }}\n" +
                "Amp knobs (ONLY these labels, values 0-10): " +
                gear.ampKnobs.joinToString(", ") { it.label }.ifBlank { "(none)" } + "\n" +
                "Pedals owned (ONLY these, exact names): " +
                pedals.ifBlank { "(none — pedalSettings must be an empty array)" }
        }

        fun buildSystemPrompt(language: CoachLanguage, request: ToneRequest): String {
            val gear = gearSummary(request.gear)
            return if (language == CoachLanguage.DANSK) {
                "Du er en erfaren guitar-tonemester. Svar KUN med json (ingen markdown-fences, ingen forklaring).\n" +
                    "Præcis struktur: {\"title\":\"...\",\"songName\":\"...\",\"artist\":\"...\",\"notes\":\"kort forklaring\",\"guitarPickup\":\"Bridge Humbucker\",\"ampChannel\":\"Lead\",\"ampKnobs\":[{\"label\":\"Gain\",\"value\":7.5,\"reason\":\"Hmm...\"}],\"pedalSettings\":[{\"pedalName\":\"Tube Screamer\",\"enabled\":true,\"settings\":\"Drive 7, Tone 5\"}],\"sections\":[{\"label\":\"Intro\",\"ampChannel\":\"Clean\",\"knobOverrides\":[{\"label\":\"Gain\",\"value\":3,\"reason\":\"...\"}],\"guitarKnobOverrides\":[{\"label\":\"Volume\",\"value\":6,\"reason\":\"...\"}],\"activePedals\":[{\"pedalName\":\"Tube Screamer\",\"enabled\":false}],\"tip\":\"Kort tip\"}],\"guitarKnobs\":[{\"label\":\"Volume\",\"value\":8.5,\"reason\":\"...\"}],\"vibe\":\"Metal\"}\n" +
                    "Brugerens gear:\n$gear\n" +
                    "Regler: Brug KUN amp-knapperne på listen ovenfor (præcis samme labels) med talværdier 0-10. " +
                    "Brug KUN pedaler, brugeren ejer (præcis samme navne); pedalSettings må kun indeholde dem, og settings skal beskrive knap-positioner (fx \"Drive 6, Tone 5, Level 4\"). " +
                    "ampChannel skal være én af kanalerne. guitarPickup beskriver pickup-positionen (fx \"Bridge Humbucker\", \"Neck Single-Coil\", \"Bridge + Middle (Position 2)\") ud fra brugerens pickup-konfiguration. " +
                    "notes: 1-2 korte sætninger på dansk om, hvordan lyden rammes (pickup-valg + kanals karakter). " +
                    "Hver ampKnob skal have et reason-felt: 1 kort sætning på dansk om, hvorfor netop denne værdi passer (fx \"Mid ned på 3 for den tøre 80'er-metal-lyd\"). " +
                    "guitarKnobs: indstil KUN guitarens egne knopper fra listen (præcis samme labels, fx Volume: 8.5, Tone: 6.5) med reason pr. knap — tom liste, hvis guitaren ingen knopper har. " +
                    "guitarKnobOverrides i sektioner: hæv/sænk guitar-knopper pr. sektion (fx Volume 6 i intro/vers og 10 i solo), kun ved behov. " +
                    "sections: Hvis sangen har tydelige dele (fx intro/vers/omkvæd/solo), returnér 2-4 sektioner med label, ampChannel, knobOverrides (KUN de knapper der ændres i sektionen, med reason), activePedals (hvilke af brugerens pedaler der er ON/OFF i sektionen) og tip (1 kort praktisk tip). Ellers tom liste []."
            } else {
                "You are an experienced guitar tone expert. Reply ONLY with json (no markdown fences, no explanation).\n" +
                    "Exact structure: {\"title\":\"...\",\"songName\":\"...\",\"artist\":\"...\",\"notes\":\"short explanation\",\"guitarPickup\":\"Bridge Humbucker\",\"ampChannel\":\"Lead\",\"ampKnobs\":[{\"label\":\"Gain\",\"value\":7.5,\"reason\":\"Hmm...\"}],\"pedalSettings\":[{\"pedalName\":\"Tube Screamer\",\"enabled\":true,\"settings\":\"Drive 7, Tone 5\"}],\"sections\":[{\"label\":\"Intro\",\"ampChannel\":\"Clean\",\"knobOverrides\":[{\"label\":\"Gain\",\"value\":3,\"reason\":\"...\"}],\"guitarKnobOverrides\":[{\"label\":\"Volume\",\"value\":6,\"reason\":\"...\"}],\"activePedals\":[{\"pedalName\":\"Tube Screamer\",\"enabled\":false}],\"tip\":\"Kort tip\"}],\"guitarKnobs\":[{\"label\":\"Volume\",\"value\":8.5,\"reason\":\"...\"}],\"vibe\":\"Metal\"}\n" +
                    "The user's gear:\n$gear\n" +
                    "Rules: Use ONLY the amp knobs listed above (exact same labels) with numeric values 0-10. " +
                    "Use ONLY pedals the user owns (exact same names); pedalSettings may contain only those, and settings must describe knob positions (e.g. \"Drive 6, Tone 5, Level 4\"). " +
                    "ampChannel must be one of the channels. guitarPickup describes the pickup position (e.g. \"Bridge Humbucker\", \"Neck Single-Coil\", \"Bridge + Middle (Position 2)\") based on the user's pickup configuration. " +
                    "notes: 1-2 short sentences in English on how to dial in the sound (pickup choice + channel character). " +
                    "Every ampKnob must have a reason field: 1 short sentence in English on why exactly this value fits (e.g. \"Mid down to 3 for that dry 80s metal sound\"). " +
                    "guitarKnobs: set ONLY the guitar's own knobs from the list (exact same labels, e.g. Volume: 8.5, Tone: 6.5) with a reason per knob — empty array if the guitar has no knobs. " +
                    "guitarKnobOverrides in sections: raise/lower guitar knobs per section (e.g. Volume 6 in intro/verse and 10 in the solo), only when it matters. " +
                    "sections: If the song has distinct parts (e.g. intro/verse/chorus/solo), return 2-4 sections with label, ampChannel, knobOverrides (ONLY the knobs that change in that section, with reason), activePedals (which of the user's pedals are ON/OFF in the section) and tip (1 short practical tip). Otherwise an empty array []."
            }
        }

        fun buildUserPrompt(language: CoachLanguage, request: ToneRequest): String {
            val da = language == CoachLanguage.DANSK
            val song = request.songName.trim().ifBlank { if (da) "(valgfri)" else "(optional)" }
            val artist = request.artist.trim().ifBlank { "-" }
            val vibe = request.vibe.trim().ifBlank { if (da) "(vælg ud fra sangen)" else "(choose from the song)" }
            return if (da) {
                "Lav et tone-preset til denne sang.\nSang: $song\nArtist: $artist\nVibe: $vibe"
            } else {
                "Create a tone preset for this song.\nSong: $song\nArtist: $artist\nVibe: $vibe"
            }
        }

        fun buildRetryPrompt(
            language: CoachLanguage,
            request: ToneRequest,
            errors: List<String>
        ): String {
            val errorText = errors.joinToString("\n") { "- $it" }
            return if (language == CoachLanguage.DANSK) {
                "Dit sidste svar var ugyldigt:\n$errorText\n" +
                    "Ret fejlene og svar igen KUN med gyldig json i præcis samme struktur. " +
                    "Husk kun at bruge brugerens egne amp-knapper (0-10) og pedaler fra gear-listen."
            } else {
                "Your last reply was invalid:\n$errorText\n" +
                    "Fix the errors and reply again ONLY with valid json in exactly the same structure. " +
                    "Remember to use only the user's own amp knobs (0-10) and pedals from the gear list."
            }
        }

        // ---------- Parsing/validering (ren og testbar) ----------

        /** Udtræk JSON-objektet fra svaret: håndterer markdown-fences og omgivende tekst. */
        fun extractJsonObject(text: String): String? {
            val trimmed = text.trim()
            val fenceStart = trimmed.indexOf("```")
            val candidate = if (fenceStart >= 0) {
                val afterFence = trimmed.substring(fenceStart + 3)
                val firstNewline = afterFence.indexOf('\n')
                val body = if (firstNewline >= 0) afterFence.substring(firstNewline + 1) else afterFence
                val fenceEnd = body.indexOf("```")
                (if (fenceEnd >= 0) body.substring(0, fenceEnd) else body).trim()
            } else {
                trimmed
            }
            if (candidate.startsWith("{")) return candidate
            val start = candidate.indexOf('{')
            val end = candidate.lastIndexOf('}')
            return if (start >= 0 && end > start) candidate.substring(start, end + 1) else null
        }

        /**
         * Parse AI-svar til [TonePreset] afstemt mod brugerens gear:
         * knob-værdier clampes til 0..10, kun brugerens knapper/pedaler
         * beholdes (manglende egne pedaler indsættes som OFF), kanal
         * valideres mod brugerens kanaler. Returnerer null ved ugyldig JSON.
         */
        fun parseTonePreset(text: String, request: ToneRequest): TonePreset? {
            val jsonText = extractJsonObject(text) ?: return null
            val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
            val gear = request.gear

            val songName = obj.optString("songName").trim().ifBlank { request.songName.trim() }
            val artist = obj.optString("artist").trim().ifBlank { request.artist.trim() }
            val vibe = obj.optString("vibe").trim().ifBlank { request.vibe.trim() }
            val title = obj.optString("title").trim().ifBlank {
                listOf(songName, vibe).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { "Tone" }
            }

            val mainPedals = reconcilePedals(obj.optJSONArray("pedalSettings"), gear)
            val mainChannel = normalizeChannel(obj.optString("ampChannel"), gear)

            return TonePreset(
                title = title,
                songName = songName,
                artist = artist,
                notes = obj.optString("notes").trim(),
                guitarPickup = obj.optString("guitarPickup").trim()
                    .ifBlank { gear.pickups.trim() },
                ampChannel = mainChannel,
                ampKnobs = reconcileKnobs(obj.optJSONArray("ampKnobs"), gear),
                guitarKnobs = reconcileGuitarKnobs(obj.optJSONArray("guitarKnobs"), gear),
                pedalSettings = mainPedals,
                vibe = vibe,
                sections = reconcileSections(obj.optJSONArray("sections"), gear, mainChannel, mainPedals)
            )
        }

        /** Kanonisk kanalnavn fra brugerens kanaler (fallback: første kanal eller "Clean"). */
        fun normalizeChannel(raw: String, gear: GearProfile): String {
            val allowed = gear.channels.ifEmpty { listOf("Clean", "Crunch", "Lead") }
            val wanted = raw.trim()
            return allowed.firstOrNull { it.equals(wanted, ignoreCase = true) }
                ?: allowed.firstOrNull { it.equals("Clean", ignoreCase = true) }
                ?: allowed.firstOrNull() ?: "Clean"
        }

        /**
         * Afstem AI-knapper mod gear: brugerens knapper beholdes altid (AI-værdi
         * overvinder standard, manglende knap får gear-standarden); ukendte
         * labels droppes, medmindre gear ikke definerer nogen knapper.
         */
        fun reconcileKnobs(aiKnobs: JSONArray?, gear: GearProfile): List<AmpKnobSetting> {
            val byLowerLabel = linkedMapOf<String, Triple<String, Float, String>>()
            if (aiKnobs != null) {
                for (i in 0 until aiKnobs.length()) {
                    val item = aiKnobs.optJSONObject(i) ?: continue
                    val label = item.optString("label").trim()
                    if (label.isBlank()) continue
                    val raw = item.optDouble("value", Double.NaN)
                    if (raw.isNaN()) continue
                    byLowerLabel[label.lowercase()] = Triple(
                        label,
                        raw.toFloat().coerceIn(0f, 10f),
                        item.optString("reason").trim()
                    )
                }
            }
            val owned = gear.ampKnobs
            return if (owned.isNotEmpty()) {
                owned.map { knob ->
                    val ai = byLowerLabel[knob.label.lowercase()]
                    AmpKnobSetting(
                        label = knob.label,
                        value = ai?.second ?: knob.value,
                        reason = ai?.third.orEmpty()
                    )
                }
            } else {
                byLowerLabel.values.map { (label, value, reason) -> AmpKnobSetting(label, value, reason) }
            }
        }

        /** Parsing af sektion-knob-overrides: kun AI-listede knapper, der matcher gear (værdier clampet 0..10). */
        fun parseKnobOverrides(aiKnobs: JSONArray?, gear: GearProfile): List<AmpKnobSetting> {
            if (aiKnobs == null) return emptyList()
            val ownedByLower = gear.ampKnobs.associateBy { it.label.lowercase() }
            val out = linkedMapOf<String, AmpKnobSetting>()
            for (i in 0 until aiKnobs.length()) {
                val item = aiKnobs.optJSONObject(i) ?: continue
                val label = item.optString("label").trim()
                if (label.isBlank()) continue
                val raw = item.optDouble("value", Double.NaN)
                if (raw.isNaN()) continue
                val owned = ownedByLower[label.lowercase()]
                val canonical = owned?.label ?: if (gear.ampKnobs.isEmpty()) label else continue
                out[canonical.lowercase()] = AmpKnobSetting(
                    canonical,
                    raw.toFloat().coerceIn(0f, 10f),
                    item.optString("reason").trim()
                )
            }
            return out.values.toList()
        }

        /**
         * Afstem AI-guitar-knopper mod gear: kun brugerens egne guitar-knopper
         * (labels) indstilles; manglende knop får standardværdien pr. label.
         * Guitaren uden knopper (tom liste) giver altid tomt preset-felt.
         */
        fun reconcileGuitarKnobs(aiKnobs: JSONArray?, gear: GearProfile): List<AmpKnobSetting> {
            if (gear.guitarKnobs.isEmpty()) return emptyList()
            val byLowerLabel = linkedMapOf<String, Triple<String, Float, String>>()
            if (aiKnobs != null) {
                for (i in 0 until aiKnobs.length()) {
                    val item = aiKnobs.optJSONObject(i) ?: continue
                    val label = item.optString("label").trim()
                    if (label.isBlank()) continue
                    val raw = item.optDouble("value", Double.NaN)
                    if (raw.isNaN()) continue
                    byLowerLabel[label.lowercase()] = Triple(
                        label,
                        raw.toFloat().coerceIn(0f, 10f),
                        item.optString("reason").trim()
                    )
                }
            }
            return gear.guitarKnobs.map { label ->
                val ai = byLowerLabel[label.lowercase()]
                AmpKnobSetting(
                    label = label,
                    value = ai?.second ?: defaultGuitarKnobValue(label),
                    reason = ai?.third.orEmpty()
                )
            }
        }

        /** Parsing af sektion-guitar-overrides: kun brugerens egne guitar-knopper (clampet 0..10). */
        fun parseGuitarKnobOverrides(aiKnobs: JSONArray?, gear: GearProfile): List<AmpKnobSetting> {
            if (aiKnobs == null) return emptyList()
            val ownedByLower = gear.guitarKnobs.associateBy { it.lowercase() }
            val out = linkedMapOf<String, AmpKnobSetting>()
            for (i in 0 until aiKnobs.length()) {
                val item = aiKnobs.optJSONObject(i) ?: continue
                val label = item.optString("label").trim()
                if (label.isBlank()) continue
                val raw = item.optDouble("value", Double.NaN)
                if (raw.isNaN()) continue
                val canonical = ownedByLower[label.lowercase()] ?: continue
                out[canonical.lowercase()] = AmpKnobSetting(
                    canonical,
                    raw.toFloat().coerceIn(0f, 10f),
                    item.optString("reason").trim()
                )
            }
            return out.values.toList()
        }

        /**
         * Afstem sektioner mod gear: kanal normaliseres (tom = hoved-kanalen),
         * overrides begrænses til brugerens knapper, pedal-tilstande flettes ind
         * over hoved-presettet (ukendte pedaler droppes). Maks 6 sektioner.
         */
        fun reconcileSections(
            aiSections: JSONArray?,
            gear: GearProfile,
            mainChannel: String,
            mainPedals: List<PedalSetting>
        ): List<ToneSection> {
            if (aiSections == null) return emptyList()
            val out = mutableListOf<ToneSection>()
            for (i in 0 until aiSections.length()) {
                if (out.size >= 6) break
                val item = aiSections.optJSONObject(i) ?: continue
                val label = item.optString("label").trim()
                if (label.isBlank()) continue
                val pedalsByLower = mainPedals.associateBy { it.pedalName.lowercase() }.toMutableMap()
                val aiPedals = item.optJSONArray("activePedals")
                if (aiPedals != null) {
                    for (j in 0 until aiPedals.length()) {
                        val pedalObj = aiPedals.optJSONObject(j) ?: continue
                        val name = pedalObj.optString("pedalName").trim()
                        if (name.isBlank()) continue
                        val existing = pedalsByLower[name.lowercase()] ?: continue
                        pedalsByLower[name.lowercase()] = existing.copy(
                            enabled = pedalObj.optBoolean("enabled", existing.enabled)
                        )
                    }
                }
                val rawChannel = item.optString("ampChannel").trim()
                out.add(
                    ToneSection(
                        label = label.take(30),
                        ampChannel = if (rawChannel.isBlank()) mainChannel else normalizeChannel(rawChannel, gear),
                        knobOverrides = parseKnobOverrides(item.optJSONArray("knobOverrides"), gear),
                        guitarKnobOverrides = parseGuitarKnobOverrides(item.optJSONArray("guitarKnobOverrides"), gear),
                        activePedals = mainPedals.map { pedalsByLower[it.pedalName.lowercase()] ?: it },
                        tip = item.optString("tip").trim().take(160)
                    )
                )
            }
            return out
        }

        /**
         * Afstem AI-pedalindstillinger mod gear: kun brugerens egne pedaler
         * beholdes (med gear-pedalens navneføring); egne pedaler uden AI-forslag
         * indsættes som OFF. Ukendte AI-pedaler droppes.
         */
        fun reconcilePedals(aiPedals: JSONArray?, gear: GearProfile): List<PedalSetting> {
            val byLowerName = mutableMapOf<String, PedalSetting>()
            if (aiPedals != null) {
                for (i in 0 until aiPedals.length()) {
                    val item = aiPedals.optJSONObject(i) ?: continue
                    val name = item.optString("pedalName").trim()
                    if (name.isBlank()) continue
                    byLowerName[name.lowercase()] = PedalSetting(
                        pedalName = name,
                        enabled = item.optBoolean("enabled", false),
                        settings = item.optString("settings").trim()
                    )
                }
            }
            return gear.pedals.map { pedal ->
                val ai = byLowerName[pedal.name.lowercase()]
                if (ai != null) {
                    PedalSetting(pedal.name, ai.enabled, ai.settings)
                } else {
                    PedalSetting(pedal.name, enabled = false, settings = "")
                }
            }
        }

        // ---------- Offline fallback ----------

        /** Kanonisk vibe-label ud fra fritekst (fx chips eller sangtitel). */
        fun normalizeVibe(raw: String): String {
            val text = raw.lowercase()
            return when {
                text.contains("metal") -> "Metal"
                text.contains("blues") -> "Blues"
                text.contains("indie") -> "Indie"
                text.contains("clean") -> "Clean"
                else -> "Classic Rock"
            }
        }

        private data class FallbackTemplate(
            val channel: String,
            val gain: Float,
            val bass: Float,
            val mid: Float,
            val treble: Float,
            val presence: Float,
            val reverb: Float,
            val master: Float
        )

        private fun fallbackTemplate(vibe: String): FallbackTemplate = when (vibe) {
            "Clean" -> FallbackTemplate("Clean", 2f, 5f, 5f, 6f, 5f, 4f, 6f)
            "Blues" -> FallbackTemplate("Crunch", 5.5f, 4f, 6.5f, 7f, 5f, 3f, 6f)
            "Metal" -> FallbackTemplate("Lead", 8.5f, 7f, 4f, 7.5f, 6f, 2f, 7f)
            "Indie" -> FallbackTemplate("Clean", 3.5f, 5f, 5f, 6.5f, 4.5f, 5f, 6f)
            else -> FallbackTemplate("Crunch", 6.5f, 5.5f, 5f, 7f, 5.5f, 3f, 6.5f)
        }

        /** Deterministisk offline-preset for vibe'en, afstemt mod brugerens gear. */
        fun fallbackPreset(request: ToneRequest, language: CoachLanguage): TonePreset {
            val gear = request.gear
            val vibe = normalizeVibe(request.vibe.ifBlank { request.songName })
            val template = fallbackTemplate(vibe)
            val da = language == CoachLanguage.DANSK

            val knobs = gear.ampKnobs.ifEmpty { defaultAmpKnobs() }.map { knob ->
                val label = knob.label.lowercase()
                val value = when {
                    label.contains("gain") || label.contains("drive") -> template.gain
                    label.contains("bass") -> template.bass
                    label.contains("mid") -> template.mid
                    label.contains("treb") -> template.treble
                    label.contains("pres") -> template.presence
                    label.contains("rev") -> template.reverb
                    label.contains("mast") || label.contains("vol") -> template.master
                    else -> 5f
                }
                AmpKnobSetting(knob.label, value)
            }

            val pedalSettings = gear.pedals.map { pedal ->
                val type = pedal.type.lowercase()
                val name = pedal.name.lowercase()
                val isDrive = type.contains("overdrive") || type.contains("distortion") ||
                    type.contains("fuzz") || name.contains("screamer")
                val enabled = when (vibe) {
                    "Metal" -> isDrive
                    "Blues" -> type.contains("overdrive") || name.contains("screamer")
                    "Indie" -> type.contains("chorus") || type.contains("delay") ||
                        type.contains("reverb")
                    "Clean" -> type.contains("reverb") || type.contains("chorus")
                    else -> isDrive
                }
                PedalSetting(
                    pedalName = pedal.name,
                    enabled = enabled,
                    settings = if (enabled) fallbackPedalSettings(pedal.knobs, vibe) else ""
                )
            }

            val guitarKnobs = gear.guitarKnobs.map { label ->
                val value = when {
                    label.lowercase().contains("vol") -> if (vibe == "Clean") 7f else 8.5f
                    label.lowercase().contains("gain") || label.lowercase().contains("drive") ||
                        label.lowercase().contains("preamp") -> template.gain
                    else -> defaultGuitarKnobValue(label)
                }
                AmpKnobSetting(label, value)
            }

            val guitarPickup = when {
                gear.pickups.isBlank() -> "Bridge"
                vibe == "Clean" -> "Neck"
                vibe == "Metal" -> "Bridge"
                else -> gear.pickups.substringBefore(",").trim().ifBlank { "Bridge" }
            }

            val title = listOf(request.songName.trim(), vibe)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { vibe }

            return TonePreset(
                title = title,
                songName = request.songName.trim(),
                artist = request.artist.trim(),
                notes = fallbackNotes(vibe, da),
                guitarPickup = guitarPickup,
                ampChannel = normalizeChannel(template.channel, gear),
                ampKnobs = knobs,
                guitarKnobs = guitarKnobs,
                pedalSettings = pedalSettings,
                vibe = vibe
            )
        }

        private fun fallbackPedalSettings(knobs: List<String>, vibe: String): String {
            if (knobs.isEmpty()) return ""
            val base = when (vibe) {
                "Metal" -> 7
                "Blues", "Classic Rock" -> 6
                else -> 5
            }
            return knobs.joinToString(", ") { knob ->
                val lower = knob.lowercase()
                val value = if (lower.contains("level") || lower.contains("mix")) 5 else base
                "$knob $value"
            }
        }

        private fun fallbackNotes(vibe: String, da: Boolean): String = when (vibe) {
            "Clean" -> if (da) {
                "Ren clean-kanal med naturlig klang. Prøv hals-pickuppen for en blødere, rundere tone."
            } else {
                "Clean channel with a natural sound. Try the neck pickup for a softer, rounder tone."
            }
            "Blues" -> if (da) {
                "Crunch-kanal med fede mellemtoner. Hals-pickup + lidt overdrive giver den varme blues-lyd."
            } else {
                "Crunch channel with fat mids. Neck pickup plus a touch of overdrive gives that warm blues sound."
            }
            "Metal" -> if (da) {
                "Lead-kanal med masser af gain og stram bas. Bro-pickup (humbucker) forbidder og bid."
            } else {
                "Lead channel with plenty of gain and tight low end. Bridge pickup (humbucker) for definition and bite."
            }
            "Indie" -> if (da) {
                "Blød clean-kanal med rigeligt rumklang. Hals/mellem-pickup for den luftige indie-klang."
            } else {
                "Soft clean channel with plenty of reverb. Neck/middle pickup for that airy indie sound."
            }
            else -> if (da) {
                "Crunch-kanal med klassisk rock-gain. Bro-pickup giver bid; skru ned for volume-knappen på guitaren for clean."
            } else {
                "Crunch channel with classic rock gain. Bridge pickup for bite; roll the guitar volume down for clean."
            }
        }
    }
}
