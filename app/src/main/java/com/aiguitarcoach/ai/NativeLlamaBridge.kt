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

    /** Indlæs .gguf-model. Returnerer fejlkode (0 = OK) eller -1 hvis ikke tilgængelig. */
    fun loadModel(path: String, nCtx: Int, nThreads: Int): Int =
        if (!available) -1 else nativeLoadModel(path, nCtx, nThreads)

    fun unloadModel() {
        if (available) nativeUnloadModel()
    }

    /**
     * Generér svar. [onToken] kaldes pr. token på kaldende tråd.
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
