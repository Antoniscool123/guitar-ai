// JNI-bro mellem Kotlin (NativeLlamaBridge) og llama.cpp (CPU, arm64-v8a).
// Vigtige sikkerhedsregler:
//  - Valider GGUF-magic + tilgængelig RAM før modelindlæsning.
//  - Atomisk cancel-flag så UI kan stoppe generering deterministisk.
//  - Brug kun moderne C-API (sampler-kæde, llama_decode, llama_batch_*).
//    Ingen deprecated symboler (llama_eval osv. er fjernet).

#include <jni.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include "llama.h"

namespace {

std::atomic<bool> g_cancel{false};
std::atomic<double> g_tokensPerSecond{0.0};

llama_model* g_model = nullptr;
llama_context* g_ctx = nullptr;
llama_sampler* g_sampler = nullptr;
std::string g_modelPath;
int32_t g_nCtx = 2048;
int32_t g_nThreads = 4;

bool HasGgufMagic(const char* path) {
    FILE* f = std::fopen(path, "rb");
    if (!f) return false;
    char magic[4] = {0, 0, 0, 0};
    const size_t read = std::fread(magic, 1, 4, f);
    std::fclose(f);
    return read == 4 && magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F';
}

int64_t AvailableRamBytes() {
    FILE* f = std::fopen("/proc/meminfo", "r");
    if (!f) return -1;
    char line[256];
    int64_t availableKb = -1;
    while (std::fgets(line, sizeof(line), f)) {
        if (std::sscanf(line, "MemAvailable: %lld kB", &availableKb) == 1) break;
    }
    std::fclose(f);
    return availableKb > 0 ? availableKb * 1024 : -1;
}

int64_t FileSizeBytes(const char* path) {
    FILE* f = std::fopen(path, "rb");
    if (!f) return -1;
    std::fseek(f, 0, SEEK_END);
    const long size = std::ftell(f);
    std::fclose(f);
    return size;
}

// Formater [system,user] med modellens egen chat-skabelon hvis mulig,
// ellers en simpel, forudsigelig fallback.
std::string ApplyChatTemplate(llama_model* model, const std::string& prompt) {
    const llama_vocab* vocab = llama_model_get_vocab(model);
    (void)vocab;
    // PromptBuilder leverer allerede "[system]\n...\n\n[user]\n..."-tekst.
    // Vi pakker den ind som én user-besked, så skabelonen styrer specialtokens.
    llama_chat_message messages[1];
    messages[0].role = "user";
    messages[0].content = prompt.c_str();

    const int32_t needed = llama_chat_apply_template(model, nullptr, messages, 1, true, nullptr, 0);
    if (needed <= 0) {
        return prompt;
    }
    std::vector<char> buffer(static_cast<size_t>(needed) + 1);
    const int32_t written =
        llama_chat_apply_template(model, nullptr, messages, 1, true, buffer.data(), static_cast<int32_t>(buffer.size()));
    if (written < 0) return prompt;
    return std::string(buffer.data(), static_cast<size_t>(written));
}

void FreeGlobals() {
    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeIsAvailable(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeLoadModel(JNIEnv* env, jobject thiz,
                                                            jstring jPath, jint nCtx, jint nThreads) {
    (void)thiz;
    if (!jPath) return -10;
    const char* path = env->GetStringUTFChars(jPath, nullptr);
    if (!path) return -11;
    const std::string modelPath(path);
    env->ReleaseStringUTFChars(jPath, path);

    if (!HasGgufMagic(modelPath.c_str())) return -12;  // ikke en GGUF-fil

    const int64_t fileSize = FileSizeBytes(modelPath.c_str());
    const int64_t availableRam = AvailableRamBytes();
    if (fileSize > 0 && availableRam > 0 && availableRam < fileSize) {
        return -13;  // for lidt ledig RAM til modellen
    }

    FreeGlobals();
    g_cancel.store(false);
    g_tokensPerSecond.store(0.0);
    g_nCtx = nCtx > 0 ? nCtx : 2048;
    g_nThreads = nThreads > 0 ? nThreads : 4;
    g_modelPath = modelPath;

    llama_backend_init();

    llama_model_params modelParams = llama_model_default_params();
    modelParams.use_mmap = true;
    g_model = llama_load_model_from_file(modelPath.c_str(), modelParams);
    if (!g_model) return -14;

    llama_context_params ctxParams = llama_context_default_params();
    ctxParams.n_ctx = static_cast<uint32_t>(g_nCtx);
    ctxParams.n_threads = g_nThreads;
    ctxParams.n_threads_batch = g_nThreads;
    ctxParams.n_batch = 512;
    ctxParams.n_ubatch = 512;
    ctxParams.embeddings = false;

    g_ctx = llama_new_context_with_model(g_model, ctxParams);
    if (!g_ctx) {
        FreeGlobals();
        return -15;
    }
    return 0;
}

JNIEXPORT void JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeUnloadModel(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    g_cancel.store(true);
    FreeGlobals();
    g_modelPath.clear();
}

JNIEXPORT jint JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeGenerate(JNIEnv* env, jobject thiz,
                                                           jstring jPrompt, jint maxTokens,
                                                           jfloat temperature, jobject callback) {
    (void)thiz;
    if (!g_model || !g_ctx || !jPrompt) return -20;
    if (maxTokens <= 0) maxTokens = 256;

    const char* promptChars = env->GetStringUTFChars(jPrompt, nullptr);
    if (!promptChars) return -21;
    const std::string rawPrompt(promptChars);
    env->ReleaseStringUTFChars(jPrompt, promptChars);

    const std::string prompt = ApplyChatTemplate(g_model, rawPrompt);
    const llama_vocab* vocab = llama_model_get_vocab(g_model);

    // Tokenisér (to-pass for at undgå gættede buffers).
    const bool addBos = true;
    int32_t needed = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                                    nullptr, 0, addBos, false);
    if (needed < 0) needed = -needed;
    std::vector<llama_token> tokens(static_cast<size_t>(needed) + 4);
    const int32_t nTokens = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                                           tokens.data(), static_cast<int32_t>(tokens.size()), addBos, false);
    if (nTokens < 0) return -22;
    tokens.resize(static_cast<size_t>(nTokens));

    llama_kv_cache_clear(g_ctx);

    // Sampler-kæde genopbygges pr. generering så temperatur nemt kan varieres.
    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    llama_sampler_chain_params samplerParams = llama_sampler_chain_default_params();
    samplerParams.no_perf = true;
    g_sampler = llama_sampler_chain_init(samplerParams);
    if (!g_sampler) return -23;
    if (temperature <= 0.0f) {
        llama_sampler_chain_add(g_sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(g_sampler, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(g_sampler, llama_sampler_init_top_p(0.95f, 1));
        llama_sampler_chain_add(g_sampler, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(g_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    const int32_t batchCapacity = 512;
    llama_batch batch = llama_batch_init(batchCapacity, 0, 1);
    if (!batch.token) return -24;

    g_cancel.store(false);
    const auto startTime = std::chrono::steady_clock::now();

    int32_t nPast = 0;
    const int32_t totalPrompt = nTokens;
    // Prefill i chunk-batches, logits kun for sidste prompt-token.
    while (nPast < totalPrompt) {
        if (g_cancel.load()) {
            llama_batch_free(batch);
            return -30;
        }
        const int32_t chunk = std::min<int32_t>(batchCapacity, totalPrompt - nPast);
        batch.n_tokens = chunk;
        for (int32_t i = 0; i < chunk; ++i) {
            batch.token[i] = tokens[static_cast<size_t>(nPast + i)];
            batch.pos[i] = nPast + i;
            batch.n_seq_id[i] = 1;
            if (batch.seq_id && batch.seq_id[i]) batch.seq_id[i][0] = 0;
            batch.logits[i] = (nPast + i == totalPrompt - 1) ? 1 : 0;
        }
        if (llama_decode(g_ctx, batch) != 0) {
            llama_batch_free(batch);
            return -25;
        }
        nPast += chunk;
    }

    // Callback-lookup (TokenCallbackHolder.onToken(String)).
    jclass callbackClass = callback ? env->GetObjectClass(callback) : nullptr;
    jmethodID onTokenMethod = nullptr;
    if (callbackClass) {
        onTokenMethod = env->GetMethodID(callbackClass, "onToken", "(Ljava/lang/String;)V");
    }

    int32_t generated = 0;
    char pieceBuffer[512];
    while (generated < maxTokens) {
        if (g_cancel.load()) break;
        const llama_token next = llama_sampler_sample(g_sampler, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, next)) break;
        const int32_t pieceLen = llama_token_to_piece(vocab, next, pieceBuffer,
                                                      static_cast<int32_t>(sizeof(pieceBuffer)), 0, false);
        if (pieceLen > 0 && onTokenMethod && callback) {
            jstring piece = env->NewStringUTF(std::string(pieceBuffer, static_cast<size_t>(pieceLen)).c_str());
            if (piece) {
                env->CallVoidMethod(callback, onTokenMethod, piece);
                env->DeleteLocalRef(piece);
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    break;
                }
            }
        }
        generated++;

        // Dekodér det nye token som næste position.
        batch.n_tokens = 1;
        batch.token[0] = next;
        batch.pos[0] = nPast;
        batch.n_seq_id[0] = 1;
        if (batch.seq_id && batch.seq_id[0]) batch.seq_id[0][0] = 0;
        batch.logits[0] = 1;
        if (llama_decode(g_ctx, batch) != 0) break;
        nPast++;
    }

    const auto endTime = std::chrono::steady_clock::now();
    const double elapsedSec = std::chrono::duration<double>(endTime - startTime).count();
    if (generated > 0 && elapsedSec > 0.0) {
        g_tokensPerSecond.store(generated / elapsedSec);
    }

    llama_batch_free(batch);
    return generated;
}

JNIEXPORT void JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeCancel(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    g_cancel.store(true);
}

JNIEXPORT jstring JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeRuntimeInfo(JNIEnv* env, jobject thiz) {
    (void)thiz;
    char desc[1024] = {0};
    std::string info = "libguitar_llm (llama.cpp CPU)";
    if (g_model) {
        const int32_t len = llama_model_desc(g_model, desc, static_cast<int32_t>(sizeof(desc)) - 1);
        if (len > 0) info += std::string(" · ") + desc;
    }
    info += " · ctx " + std::to_string(g_nCtx) + " · tråde " + std::to_string(g_nThreads);
    if (!g_modelPath.empty()) info += " · " + g_modelPath;
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT jdouble JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeTokensPerSecond(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return g_tokensPerSecond.load();
}

}  // extern "C"
