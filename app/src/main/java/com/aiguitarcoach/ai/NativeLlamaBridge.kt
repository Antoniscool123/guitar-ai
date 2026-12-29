package com.aiguitarcoach.ai

/**
 * JNI-bro til libguitar_llm.so (llama.cpp via CMake).
 * Alle native kald er defensive: hvis .so mangler (lokal udvikling uden NDK),
 * rapporterer broen blot "ikke tilgængelig" og fallback-coachen tager over.
 */
object NativeLlamaBridge {
    private val available: Boolean by lazy {
        try {
            System.loadLibrary("guitar_llm")
            nativeIsAvailable()
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun isAvailable(): Boolean = available

    /**
     * Indlæs .gguf-model. Returnerer fejlkode (0 = OK) eller -1 hvis ikke tilgængelig.
     * [nThreads] <= 0 betyder auto: native bruger performance-kerner til decode
     * og alle kerner til prefill (big.LITTLE-sikker). Ellers bruges [nThreads]
     * til decode og op til +2 ekstra kerner til prefill.
     */
    fun loadModel(path: String, nCtx: Int, nThreads: Int): Int =
        if (!available) -1 else nativeLoadModel(path, nCtx, nThreads)

    fun unloadModel() {
        if (available) nativeUnloadModel()
    }

    /**
     * Generér svar. [onToken] kaldes med buffrede stykker (typisk flere tokens
     * ad gangen — ved linjeskift, ≥32 bytes eller ~30 ms intervaller) på kaldende tråd.
     * Returnerer antal genererede tokens eller -1 ved fejl.
     */
    fun generate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        onToken: (String) -> Unit
    ): Int {
        if (!available) return -1
        val callback = TokenCallbackHolder { piece -> onToken(piece) }
        return nativeGenerate(prompt, maxTokens, temperature, callback)
    }

    fun cancelGeneration() {
        if (available) nativeCancel()
    }

    fun runtimeInfo(): String =
        if (!available) "" else nativeRuntimeInfo()

    /** Parse [runtimeInfo]-JSON til strukturerede stats; null ved manglende data. */
    fun runtimeStats(): LlmRuntimeStats? {
        val raw = runtimeInfo()
        if (raw.isBlank()) return null
        return try {
            val o = org.json.JSONObject(raw)
            LlmRuntimeStats(
                loaded = o.optBoolean("loaded", false),
                ctx = o.optInt("ctx", 0),
                threads = o.optInt("threads", o.optInt("nThreads", 0)),
                nThreads = o.optInt("nThreads", 0),
                nThreadsBatch = o.optInt("nThreadsBatch", 0),
                totalCores = o.optInt("totalCores", 0),
                perfCores = o.optInt("perfCores", 0),
                nBatch = o.optInt("nBatch", 0),
                nUbatch = o.optInt("nUbatch", 0),
                modelGb = o.optDouble("modelGb", 0.0),
                tokensPerSec = o.optDouble("tokensPerSec", 0.0),
                prefillTokensPerSec = o.optDouble("prefillTokensPerSec", 0.0),
                ttftMs = o.optDouble("ttftMs", 0.0),
                flashAttn = o.optBoolean("flashAttn", false),
                kvCache = o.optString("kvCache", ""),
                buildFlags = o.optString("build", ""),
                modelDesc = o.optString("modelDesc", ""),
                modelPath = o.optString("modelPath", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun tokensPerSecond(): Double =
        if (!available) 0.0 else nativeTokensPerSecond()

    // Holder så JNI kan kalde tilbage uden at holde Activity-reference.
    private class TokenCallbackHolder(val callback: (String) -> Unit) {
        @Suppress("unused") // kaldt fra JNI
        fun onToken(piece: String) = callback(piece)
    }

    private external fun nativeIsAvailable(): Boolean
    private external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int): Int
    private external fun nativeUnloadModel()
    private external fun nativeGenerate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        callback: TokenCallbackHolder
    ): Int
    private external fun nativeCancel()
    private external fun nativeRuntimeInfo(): String
    private external fun nativeTokensPerSecond(): Double
}

/**
 * Strukturerede stats fra native runtimeInfo-JSON (llama_bridge.cpp).
 * Felterne loaded/ctx/threads/modelGb/tokensPerSec har eksisteret siden første
 * version; resten er tilføjet til hastighedsmåling (TTFT/prefill/tråde/build).
 */
data class LlmRuntimeStats(
    val loaded: Boolean,
    val ctx: Int,
    val threads: Int,
    val nThreads: Int,
    val nThreadsBatch: Int,
    val totalCores: Int,
    val perfCores: Int,
    val nBatch: Int,
    val nUbatch: Int,
    val modelGb: Double,
    val tokensPerSec: Double,
    val prefillTokensPerSec: Double,
    val ttftMs: Double,
    val flashAttn: Boolean,
    val kvCache: String,
    val buildFlags: String,
    val modelDesc: String,
    val modelPath: String
)
