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
#include <dirent.h>
#include <inttypes.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <unistd.h>
#include <vector>

#ifndef GUITAR_BUILD_FLAGS_STR
#define GUITAR_BUILD_FLAGS_STR "-O3 -DNDEBUG"
#endif

#include "llama.h"

namespace {

std::atomic<bool> g_cancel{false};
std::atomic<double> g_tokensPerSecond{0.0};
std::atomic<double> g_prefillTokensPerSecond{0.0};
std::atomic<double> g_ttftMs{0.0};

llama_model* g_model = nullptr;
llama_context* g_ctx = nullptr;
llama_sampler* g_sampler = nullptr;
float g_samplerTemperature = -9999.0f;  // sentinel: ingen sampler bygget endnu
llama_batch g_batch{};
bool g_batchReady = false;
std::string g_modelPath;
int32_t g_nCtx = 2048;
int32_t g_nThreads = 4;        // decode-tråde (perf-kerner ved auto)
int32_t g_nThreadsBatch = 4;   // prefill-tråde (alle kerner ved auto)
int32_t g_totalCores = 0;
int32_t g_perfCores = 0;
int32_t g_nBatch = 512;
int32_t g_nUbatch = 512;
bool g_flashAttn = false;
bool g_kvQuantized = false;

// Tokens der pt. ligger i KV-cachen (sekvens 0) i positionerne 0..n-1.
// Bruges til prefix-genbrug: kun afvigende hale fjernes + re-evalueres,
// så system-prompt/historik ikke gen-evalueres ved hvert chat-svar.
std::vector<llama_token> g_kvTokens;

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
        if (std::sscanf(line, "MemAvailable: %" PRId64 " kB", &availableKb) == 1) break;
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

bool ReadIntFile(const std::string& path, int& out) {
    FILE* f = std::fopen(path.c_str(), "r");
    if (!f) return false;
    int v = -1;
    const int got = std::fscanf(f, "%d", &v);
    std::fclose(f);
    if (got == 1 && v > 0) {
        out = v;
        return true;
    }
    return false;
}

// Tæl kerner og identificér performance-kerner via maksimal CPU-frekvens.
// /sys er på de fleste Android-enheder læsbart for apps; ved SELinux-blokering
// falder vi tilbage til sysconf og alle kerner som "perf" (som før optimeringen).
void DetectCores(int32_t& total, int32_t& perf) {
    total = 0;
    perf = 0;
    std::vector<int> freqs;
    int maxFreq = 0;
    DIR* dir = ::opendir("/sys/devices/system/cpu");
    if (dir) {
        while (const dirent* entry = ::readdir(dir)) {
            const std::string name = entry->d_name;
            // Kun "cpu<tal>" — springer cpufreq/cpuidle/hotplug over.
            if (name.size() <= 3 || name.compare(0, 3, "cpu") != 0) continue;
            bool digits = true;
            for (size_t i = 3; i < name.size(); ++i) {
                if (name[i] < '0' || name[i] > '9') { digits = false; break; }
            }
            if (!digits) continue;
            ++total;
            const std::string base = "/sys/devices/system/cpu/" + name + "/cpufreq/";
            int freq = -1;
            if (!ReadIntFile(base + "cpuinfo_max_freq", freq)) {
                ReadIntFile(base + "scaling_max_freq", freq);
            }
            if (freq > 0) {
                freqs.push_back(freq);
                if (freq > maxFreq) maxFreq = freq;
            }
        }
        ::closedir(dir);
    }
    if (total <= 0) {
        const long online = ::sysconf(_SC_NPROCESSORS_ONLN);
        total = online > 0 ? static_cast<int32_t>(online) : 4;
    }
    if (freqs.size() >= 2 && maxFreq > 0) {
        const int threshold = static_cast<int>(maxFreq * 0.8);
        int count = 0;
        for (int f : freqs) if (f >= threshold) ++count;
        perf = count > 0 ? count : 1;
        if (perf > total) perf = total;
    } else {
        perf = total;
    }
}

// Længste præfiks af s (<= maxLen) der ikke splitter en UTF-8-sekvens.
// Bruges før JNI/NewStringUTF så æøå aldrig klippes midt i tegnet.
size_t Utf8SafePrefixLen(const std::string& s, size_t maxLen) {
    const size_t len = std::min(maxLen, s.size());
    if (len == 0) return 0;
    size_t i = len;
    int continuations = 0;
    while (i > 0 && continuations < 3 && (static_cast<unsigned char>(s[i - 1]) & 0xC0) == 0x80) {
        --i;
        ++continuations;
    }
    if (i == 0) return len;  // kun fortsættelsesbytes — send som det er
    const unsigned char lead = static_cast<unsigned char>(s[i - 1]);
    const int expected = lead >= 0xF0 ? 4 : lead >= 0xE0 ? 3 : lead >= 0xC0 ? 2 : 1;
    const int present = static_cast<int>(len - (i - 1));
    return present < expected ? (i - 1) : len;
}

std::string JsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char b[8];
                    std::snprintf(b, sizeof(b), "\\u%04x", c);
                    out += b;
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

void ClearKvCache() {
    if (g_ctx) llama_kv_cache_clear(g_ctx);
    g_kvTokens.clear();
}

// Sampler genbruges mellem kald; genopbygges kun hvis temperaturen ændrer sig.
bool EnsureSampler(float temperature) {
    if (g_sampler && g_samplerTemperature == temperature) return true;
    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    llama_sampler_chain_params samplerParams = llama_sampler_chain_default_params();
    samplerParams.no_perf = true;
    g_sampler = llama_sampler_chain_init(samplerParams);
    if (!g_sampler) return false;
    if (temperature <= 0.0f) {
        llama_sampler_chain_add(g_sampler, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(g_sampler, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(g_sampler, llama_sampler_init_top_p(0.95f, 1));
        llama_sampler_chain_add(g_sampler, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(g_sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }
    g_samplerTemperature = temperature;
    return true;
}

// Formater [system,user] med modellens egen chat-skabelon hvis mulig,
// ellers en simpel, forudsigelig fallback.
std::string ApplyChatTemplate(llama_model* model, const std::string& prompt) {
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
    g_samplerTemperature = -9999.0f;
    if (g_batchReady) {
        llama_batch_free(g_batch);
        g_batchReady = false;
    }
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    g_kvTokens.clear();
    if (g_model) {
        llama_free_model(g_model);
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
    g_prefillTokensPerSecond.store(0.0);
    g_ttftMs.store(0.0);
    g_nCtx = nCtx > 0 ? nCtx : 2048;
    g_modelPath = modelPath;

    // ── Trådvalg ───────────────────────────────────────────────────────────
    // nThreads (fra Kotlin) er brugerens manuelle settings.cpuThreads; <= 0 = auto.
    // Auto: decode på performance-kerner (big.LITTLE: langsomme efficiency-kerner
    // må ikke bremse hele decode-trinet), prefill på alle kerner.
    // Manuel: brugeren indstilling respekteres til decode; prefill får op til +2.
    int32_t totalCores = 0;
    int32_t perfCores = 0;
    DetectCores(totalCores, perfCores);
    g_totalCores = totalCores;
    g_perfCores = perfCores;
    if (nThreads > 0) {
        g_nThreads = std::clamp(nThreads, 1, 16);
        int32_t batch = std::clamp(g_nThreads + 2, 1, 16);
        if (totalCores > 0) batch = std::min(batch, std::max(totalCores, g_nThreads));
        g_nThreadsBatch = std::max(batch, 1);
    } else {
        int32_t decode = std::max(perfCores, 1);
        if (decode <= 1 && totalCores >= 4) decode = 2;  // undgå 1-tråds decode
        g_nThreads = std::clamp(decode, 1, 16);
        g_nThreadsBatch = std::clamp(std::max(totalCores, g_nThreads), 1, 16);
    }

    // ── Batchstørrelser efter ledig RAM ────────────────────────────────────
    // Større n_batch/n_ubatch = færre prefill-runder = lavere TTFT.
    const double availableGb = availableRam > 0 ? static_cast<double>(availableRam) / 1e9 : 3.0;
    if (availableGb >= 3.5) {
        g_nBatch = 512;
        g_nUbatch = 512;
    } else if (availableGb >= 2.0) {
        g_nBatch = 512;
        g_nUbatch = 256;
    } else {
        g_nBatch = 256;
        g_nUbatch = 128;
    }
    g_nBatch = std::min(g_nBatch, g_nCtx);
    g_nUbatch = std::min(g_nUbatch, g_nBatch);

    llama_backend_init();

    llama_model_params modelParams = llama_model_default_params();
    modelParams.use_mmap = true;  // feltet findes i b3751 (fjernet i nyere llama.cpp)
    g_model = llama_load_model_from_file(modelPath.c_str(), modelParams);
    if (!g_model) return -14;

    llama_context_params ctxParams = llama_context_default_params();
    ctxParams.n_ctx = static_cast<uint32_t>(g_nCtx);
    ctxParams.n_threads = g_nThreads;
    ctxParams.n_threads_batch = g_nThreadsBatch;
    ctxParams.n_batch = static_cast<uint32_t>(g_nBatch);
    ctxParams.n_ubatch = static_cast<uint32_t>(g_nUbatch);
    ctxParams.embeddings = false;
    // Flash Attention + Q8_0 KV-cache: markant lavere hukommelsesbåndbredde pr.
    // token. Felterne flash_attn/type_k/type_v verificeret mod b3751's llama.h.
    ctxParams.flash_attn = true;
    ctxParams.type_k = GGML_TYPE_Q8_0;
    ctxParams.type_v = GGML_TYPE_Q8_0;

    g_ctx = llama_new_context_with_model(g_model, ctxParams);
    g_flashAttn = g_ctx != nullptr;
    g_kvQuantized = g_ctx != nullptr;
    if (!g_ctx) {
        // Konservativt fallback: F16 KV-cache uden flash attention.
        ctxParams.flash_attn = false;
        ctxParams.type_k = GGML_TYPE_F16;
        ctxParams.type_v = GGML_TYPE_F16;
        g_ctx = llama_new_context_with_model(g_model, ctxParams);
        g_flashAttn = false;
        g_kvQuantized = false;
    }
    if (!g_ctx) {
        FreeGlobals();
        return -15;
    }

    // Persistent batch: genbruges til både prefill og decode i stedet for
    // llama_batch_init/free ved hvert svar.
    g_batch = llama_batch_init(g_nBatch, 0, 1);
    g_batchReady = g_batch.token != nullptr;
    if (!g_batchReady) {
        FreeGlobals();
        return -16;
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
    if (!g_model || !g_ctx || !g_batchReady || !jPrompt) return -20;
    if (maxTokens <= 0) maxTokens = 256;

    const char* promptChars = env->GetStringUTFChars(jPrompt, nullptr);
    if (!promptChars) return -21;
    const std::string rawPrompt(promptChars);
    env->ReleaseStringUTFChars(jPrompt, promptChars);

    const std::string prompt = ApplyChatTemplate(g_model, rawPrompt);

    // Tokenisér (to-pass for at undgå gættede buffers).
    const bool addBos = true;
    int32_t needed = llama_tokenize(g_model, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                                    nullptr, 0, addBos, false);
    if (needed < 0) needed = -needed;
    std::vector<llama_token> tokens(static_cast<size_t>(needed) + 4);
    const int32_t nTokens = llama_tokenize(g_model, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                                           tokens.data(), static_cast<int32_t>(tokens.size()), addBos, false);
    if (nTokens < 0) return -22;
    tokens.resize(static_cast<size_t>(nTokens));

    const auto t0 = std::chrono::steady_clock::now();
    g_cancel.store(false);

    // Sampler genbruges mellem kald; genopbygges kun ved temperatur-skift.
    if (!EnsureSampler(temperature)) return -23;

    const int32_t totalPrompt = nTokens;
    if (totalPrompt > g_nCtx) {
        ClearKvCache();
        if (totalPrompt > g_nCtx) return -26;  // prompt alene fylder mere end konteksten
    }

    // ── KV-prefix-genbrug ───────────────────────────────────────────────────
    // Find længste fælles præfiks mellem nyt prompt og det der allerede ligger
    // i KV-cachen (fx system-prompt + kontekst). Kun afvigende hale fjernes
    // (llama_kv_cache_seq_rm) og re-evalueres → lav TTFT på opfølgende svar.
    size_t common = 0;
    const size_t comparable = std::min(tokens.size(), g_kvTokens.size());
    while (common < comparable && tokens[common] == g_kvTokens[common]) ++common;
    if (common < g_kvTokens.size()) {
        if (llama_kv_cache_seq_rm(g_ctx, 0, static_cast<llama_pos>(common), -1)) {
            g_kvTokens.resize(common);
        } else {
            ClearKvCache();
            common = 0;
        }
    }
    int32_t nPast = static_cast<int32_t>(common);
    if (nPast == totalPrompt && nPast > 0) {
        // Hele prompten ligger allerede i KV, men ctx'ens logits hører til det
        // sidst dekodede token (evt. et genereret svar-token). Dekod sidste
        // prompt-token igen for friske logits — 1 token, billigere end fuld prefill.
        if (llama_kv_cache_seq_rm(g_ctx, 0, static_cast<llama_pos>(nPast - 1), -1)) {
            g_kvTokens.resize(static_cast<size_t>(nPast - 1));
            nPast -= 1;
        } else {
            ClearKvCache();
            nPast = 0;
        }
    }

    // Prefill: kun nye tokens i chunk-batches; logits kun for sidste prompt-token.
    const auto prefillStart = std::chrono::steady_clock::now();
    int32_t prefilledNow = 0;
    while (nPast < totalPrompt) {
        if (g_cancel.load()) return -30;  // g_kvTokens afspejler stadig det korrekt dekodede
        const int32_t chunk = std::min(g_nBatch, totalPrompt - nPast);
        g_batch.n_tokens = chunk;
        for (int32_t i = 0; i < chunk; ++i) {
            g_batch.token[i] = tokens[static_cast<size_t>(nPast + i)];
            g_batch.pos[i] = nPast + i;
            g_batch.n_seq_id[i] = 1;
            if (g_batch.seq_id && g_batch.seq_id[i]) g_batch.seq_id[i][0] = 0;
            g_batch.logits[i] = (nPast + i == totalPrompt - 1) ? 1 : 0;
        }
        if (llama_decode(g_ctx, g_batch) != 0) return -25;
        for (int32_t i = 0; i < chunk; ++i) {
            g_kvTokens.push_back(tokens[static_cast<size_t>(nPast + i)]);
        }
        prefilledNow += chunk;
        nPast += chunk;
    }
    const auto prefillEnd = std::chrono::steady_clock::now();
    {
        const double prefillSec = std::chrono::duration<double>(prefillEnd - prefillStart).count();
        g_prefillTokensPerSecond.store(prefilledNow > 0 && prefillSec > 0.0
                                           ? prefilledNow / prefillSec
                                           : 0.0);
    }

    // Callback-lookup (TokenCallbackHolder.onToken(String)).
    jclass callbackClass = callback ? env->GetObjectClass(callback) : nullptr;
    jmethodID onTokenMethod = nullptr;
    if (callbackClass) {
        onTokenMethod = env->GetMethodID(callbackClass, "onToken", "(Ljava/lang/String;)V");
    }
    const bool canStream = callback != nullptr && onTokenMethod != nullptr;

    // JNI-batching: saml små token-stykker i C++ og kald kun tilbage ved
    // ≥32 bytes, linjeskift, ≥30 ms siden sidste flush, eller ved afslutning.
    // Utf8SafePrefixLen sikrer at multi-byte tegn (æøå) aldrig splittes på
    // tværs af to JNI-kald — NewStringUTF ville ellers producere �.
    std::string pending;
    pending.reserve(256);
    auto lastFlush = prefillEnd;
    auto flushPending = [&](bool forceAll) -> bool {
        if (!canStream || pending.empty()) {
            pending.clear();
            return true;
        }
        const size_t len = forceAll ? pending.size() : Utf8SafePrefixLen(pending, pending.size());
        if (len == 0) return true;  // kun et ufuldstændigt tegn pt. — vent på mere
        jstring piece = env->NewStringUTF(pending.substr(0, len).c_str());
        pending.erase(0, len);
        if (!piece) return false;
        env->CallVoidMethod(callback, onTokenMethod, piece);
        env->DeleteLocalRef(piece);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        return true;
    };

    int32_t generated = 0;
    char pieceBuffer[512];
    bool firstTokenSeen = false;
    auto firstTokenTime = prefillEnd;
    while (generated < maxTokens) {
        if (g_cancel.load()) break;
        const llama_token next = llama_sampler_sample(g_sampler, g_ctx, -1);
        if (llama_token_is_eog(g_model, next)) break;
        if (!firstTokenSeen) {
            firstTokenSeen = true;
            firstTokenTime = std::chrono::steady_clock::now();
            g_ttftMs.store(std::chrono::duration<double, std::milli>(firstTokenTime - t0).count());
        }
        const int32_t pieceLen = llama_token_to_piece(g_model, next, pieceBuffer,
                                                      static_cast<int32_t>(sizeof(pieceBuffer)), 0, false);
        if (pieceLen > 0 && canStream) pending.append(pieceBuffer, static_cast<size_t>(pieceLen));
        if (canStream && !pending.empty()) {
            const auto now = std::chrono::steady_clock::now();
            const bool timeUp =
                std::chrono::duration_cast<std::chrono::milliseconds>(now - lastFlush).count() >= 30;
            if (pending.size() >= 32 || pending.back() == '\n' || timeUp) {
                if (!flushPending(false)) break;
                lastFlush = std::chrono::steady_clock::now();
            }
        }
        generated++;

        // Dekodér det nye token som næste position.
        g_batch.n_tokens = 1;
        g_batch.token[0] = next;
        g_batch.pos[0] = nPast;
        g_batch.n_seq_id[0] = 1;
        if (g_batch.seq_id && g_batch.seq_id[0]) g_batch.seq_id[0][0] = 0;
        g_batch.logits[0] = 1;
        if (llama_decode(g_ctx, g_batch) != 0) break;
        g_kvTokens.push_back(next);
        nPast++;
    }

    // Send sidste rest til Kotlin — også ved cancel/fejl midt i genereringen.
    (void)flushPending(true);

    const auto endTime = std::chrono::steady_clock::now();
    if (generated > 0 && firstTokenSeen) {
        const double decodeSec = std::chrono::duration<double>(endTime - firstTokenTime).count();
        if (decodeSec > 0.0) g_tokensPerSecond.store(generated / decodeSec);
    }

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
    std::string modelDesc;
    if (g_model) {
        const int32_t len = llama_model_desc(g_model, desc, static_cast<int32_t>(sizeof(desc)) - 1);
        if (len > 0) modelDesc = desc;
    }
    const int64_t modelBytes = g_modelPath.empty() ? -1 : FileSizeBytes(g_modelPath.c_str());
    const double modelGb = modelBytes > 0 ? static_cast<double>(modelBytes) / 1e9 : 0.0;

    char num[64];
    auto fmt = [&](const char* pattern, double v) {
        std::snprintf(num, sizeof(num), pattern, v);
        return std::string(num);
    };
    std::string info = "{";
    info += "\"loaded\":";
    info += g_model ? "true" : "false";
    info += ",\"ctx\":" + std::to_string(g_nCtx);
    info += ",\"threads\":" + std::to_string(g_nThreads);
    info += ",\"nThreads\":" + std::to_string(g_nThreads);
    info += ",\"nThreadsBatch\":" + std::to_string(g_nThreadsBatch);
    info += ",\"totalCores\":" + std::to_string(g_totalCores);
    info += ",\"perfCores\":" + std::to_string(g_perfCores);
    info += ",\"nBatch\":" + std::to_string(g_nBatch);
    info += ",\"nUbatch\":" + std::to_string(g_nUbatch);
    info += ",\"modelGb\":" + fmt("%.3f", modelGb);
    info += ",\"tokensPerSec\":" + fmt("%.2f", g_tokensPerSecond.load());
    info += ",\"prefillTokensPerSec\":" + fmt("%.2f", g_prefillTokensPerSecond.load());
    info += ",\"ttftMs\":" + fmt("%.1f", g_ttftMs.load());
    info += ",\"flashAttn\":";
    info += g_flashAttn ? "true" : "false";
    info += ",\"kvCache\":\"";
    info += g_kvQuantized ? "q8_0" : "f16";
    info += "\"";
    info += ",\"build\":\"" + JsonEscape(GUITAR_BUILD_FLAGS_STR) + "\"";
    info += ",\"modelDesc\":\"" + JsonEscape(modelDesc) + "\"";
    info += ",\"modelPath\":\"" + JsonEscape(g_modelPath) + "\"";
    info += "}";
    return env->NewStringUTF(info.c_str());
}

JNIEXPORT jdouble JNICALL
Java_com_aiguitarcoach_ai_NativeLlamaBridge_nativeTokensPerSecond(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    return g_tokensPerSecond.load();
}

}  // extern "C"
