package com.aiguitarcoach.ai

import com.aiguitarcoach.data.AmpKnobSetting
import com.aiguitarcoach.data.CoachLanguage
import org.json.JSONArray
import org.json.JSONObject

/** Én genkendt pedal fra et foto af brugerens gear. */
data class ScannedPedal(
    val name: String,
    val type: String = "",
    val knobs: List<String> = emptyList()
)

/** Gear genkendt fra et foto (alle felter er bedste gæt fra billedet — brugeren bekræfter i preview). */
data class ScannedGear(
    val guitarName: String = "",
    val pickupConfig: String = "",
    val ampName: String = "",
    /** Synlige knopper på guitaren (fx Volume, Tone, Neck Tone) — labels uden værdier. */
    val guitarKnobs: List<String> = emptyList(),
    val ampChannels: List<String> = emptyList(),
    val ampKnobs: List<AmpKnobSetting> = emptyList(),
    val pedals: List<ScannedPedal> = emptyList()
) {
    val isEmpty: Boolean
        get() = guitarName.isBlank() && pickupConfig.isBlank() && ampName.isBlank() &&
            guitarKnobs.isEmpty() &&
            ampChannels.isEmpty() && ampKnobs.isEmpty() && pedals.isEmpty()
}

sealed interface GearScanResult {
    data class Success(val gear: ScannedGear) : GearScanResult

    /** Brugervenlig fejltekst (fx manglende API-nøgle eller netværksfejl). */
    data class Failure(val message: String) : GearScanResult

    data object Cancelled : GearScanResult
}

/**
 * "Scan mit gear": sender et foto (nedskaleret JPEG, base64 data-URI) til
 * vision-modellen via OpenAI-kompatibelt content-array (tekst + image_url),
 * stream=false, 2048 tokens. Gemini får ingen temperature/top_p/top_k (det
 * håndterer CloudLlmEngine's request-builder).
 * Svaret parses tolerant (også fra markdown-fences) til [ScannedGear];
 * UI-confirmen — intet overskrives uden brugerens godkendelse.
 */
class GearVisionScanner(
    private val chatOnceVision: suspend (List<LlmMessage>) -> ChatOnceResult
) {
    constructor(engine: CloudLlmEngine) : this({ messages ->
        engine.chatOnce(messages, TEMPERATURE, MAX_TOKENS, null)
    })

    suspend fun scan(imageDataUri: String, language: CoachLanguage): GearScanResult {
        val da = language == CoachLanguage.DANSK
        val messages = listOf(
            LlmMessage("system", buildSystemPrompt(language)),
            LlmMessage(
                role = "user",
                content = if (da) {
                    "Genkend guitarudstyret på billedet og svar med struktureret json."
                } else {
                    "Identify the guitar gear in the image and reply with structured json."
                },
                imageDataUri = imageDataUri
            )
        )
        return when (val result = chatOnceVision(messages)) {
            ChatOnceResult.NotConfigured -> GearScanResult.Failure(
                if (da) {
                    "Vision kræver en API-nøgle — indsæt en nøgle under Indstillinger og prøv igen."
                } else {
                    "Vision requires an API key — add one in Settings and try again."
                }
            )
            ChatOnceResult.Cancelled -> GearScanResult.Cancelled
            is ChatOnceResult.HttpFailure -> GearScanResult.Failure(
                if (da) {
                    "Billedet blev afvist af udbyderen (HTTP ${result.code}). Prøv et andet foto."
                } else {
                    "The provider rejected the image (HTTP ${result.code}). Try a different photo."
                }
            )
            is ChatOnceResult.NetworkFailure -> GearScanResult.Failure(
                if (da) {
                    "Ingen forbindelse — tjek netværket og prøv igen."
                } else {
                    "No connection — check your network and try again."
                }
            )
            is ChatOnceResult.Success -> {
                val gear = parseScannedGear(result.text)
                if (gear == null || gear.isEmpty) {
                    GearScanResult.Failure(
                        if (da) {
                            "Kunne ikke genkende gear på billedet — prøv et tydeligere foto tættere på udstyret."
                        } else {
                            "Couldn't recognize gear in the image — try a clearer photo closer to the equipment."
                        }
                    )
                } else {
                    GearScanResult.Success(gear)
                }
            }
        }
    }

    companion object {
        const val MAX_TOKENS = 2048
        const val TEMPERATURE = 0.4f

        fun buildSystemPrompt(language: CoachLanguage): String =
            if (language == CoachLanguage.DANSK) {
                "Du er ekspert i guitarudstyr. Se billedet og identificer guitar, forstærker og pedaler. " +
                    "Svar KUN med json (ingen markdown-fences, ingen forklaring). " +
                    "Struktur: {\"guitarName\":\"Fender Player Stratocaster\",\"pickupConfig\":\"HSS\",\"ampName\":\"Boss Katana 50\"," +
                    "\"ampChannels\":[\"Clean\",\"Crunch\",\"Lead\"],\"ampKnobs\":[{\"label\":\"Gain\",\"value\":7}]," +
                    "\"guitarKnobs\":[\"Volume\",\"Tone\"],\"pedals\":[{\"name\":\"Ibanez Tube Screamer\",\"type\":\"Overdrive\",\"knobs\":[\"Drive\",\"Tone\",\"Level\"]}]}. " +
                    "Udelad felter, du ikke kan se sikkert. guitarKnobs: kun synlige drejeknapper på guitaren (fx \"Volume\", \"Tone\", \"Neck Tone\"). ampKnobs: kun drejeknapper på amp'en, med bedste estimat af positionen (0-10)."
            } else {
                "You are an expert on guitar gear. Look at the image and identify the guitar, amplifier and pedals. " +
                    "Reply ONLY with json (no markdown fences, no explanation). " +
                    "Structure: {\"guitarName\":\"Fender Player Stratocaster\",\"pickupConfig\":\"HSS\",\"ampName\":\"Boss Katana 50\"," +
                    "\"ampChannels\":[\"Clean\",\"Crunch\",\"Lead\"],\"ampKnobs\":[{\"label\":\"Gain\",\"value\":7}]," +
                    "\"guitarKnobs\":[\"Volume\",\"Tone\"],\"pedals\":[{\"name\":\"Ibanez Tube Screamer\",\"type\":\"Overdrive\",\"knobs\":[\"Drive\",\"Tone\",\"Level\"]}]}. " +
                    "Omit fields you cannot see confidently. guitarKnobs: only visible knobs on the guitar (e.g. \"Volume\", \"Tone\", \"Neck Tone\"). ampKnobs: only knobs on the amp, with your best estimate of the position (0-10)."
            }

        /**
         * Parse vision-svar til [ScannedGear]: tolerant mod markdown-fences og
         * manglende felter. Værdier clampes 0..10, lister begrænses i længde.
         * Returnerer null ved ugyldig JSON.
         */
        fun parseScannedGear(text: String): ScannedGear? {
            val jsonText = ToneGenerator.extractJsonObject(text) ?: return null
            val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
            return ScannedGear(
                guitarName = obj.optString("guitarName").trim().take(80),
                pickupConfig = obj.optString("pickupConfig").trim().take(80),
                ampName = obj.optString("ampName").trim().take(80),
                guitarKnobs = parseStringList(obj.optJSONArray("guitarKnobs"), maxItems = 6, maxLength = 24),
                ampChannels = parseStringList(obj.optJSONArray("ampChannels"), maxItems = 6, maxLength = 24),
                ampKnobs = parseKnobs(obj.optJSONArray("ampKnobs")),
                pedals = parsePedals(obj.optJSONArray("pedals"))
            )
        }

        private fun parseStringList(arr: JSONArray?, maxItems: Int, maxLength: Int): List<String> {
            if (arr == null) return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                if (out.size >= maxItems) break
                val value = arr.optString(i).trim()
                if (value.isNotBlank()) out.add(value.take(maxLength))
            }
            return out
        }

        private fun parseKnobs(arr: JSONArray?): List<AmpKnobSetting> {
            if (arr == null) return emptyList()
            val out = mutableListOf<AmpKnobSetting>()
            for (i in 0 until arr.length()) {
                if (out.size >= 12) break
                val item = arr.optJSONObject(i) ?: continue
                val label = item.optString("label").trim().take(30)
                if (label.isBlank()) continue
                val raw = item.optDouble("value", Double.NaN)
                if (raw.isNaN()) continue
                out.add(AmpKnobSetting(label, raw.toFloat().coerceIn(0f, 10f)))
            }
            return out
        }

        private fun parsePedals(arr: JSONArray?): List<ScannedPedal> {
            if (arr == null) return emptyList()
            val out = mutableListOf<ScannedPedal>()
            for (i in 0 until arr.length()) {
                if (out.size >= 12) break
                val item = arr.optJSONObject(i) ?: continue
                val name = item.optString("name").trim().take(60)
                if (name.isBlank()) continue
                out.add(
                    ScannedPedal(
                        name = name,
                        type = item.optString("type").trim().take(30),
                        knobs = parseStringList(item.optJSONArray("knobs"), maxItems = 8, maxLength = 30)
                    )
                )
            }
            return out
        }
    }
}
