// JNI bridge to llama.cpp for Tratto's sentence correction. Runs only inside the isolated LlmService process.
// Greedy decoding (deterministic), memory cleared before every request, no network, no file access other than the
// model descriptor handed over by the app.
#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include "llama.h"
#include "ggml-backend.h"

#define TAG "TrattoLlm"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    llama_sampler *sampler = nullptr;
};

void quietLog(ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) __android_log_print(ANDROID_LOG_WARN, TAG, "%s", text);
}

std::string toString(JNIEnv *env, jstring value) {
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void freeSession(Session *s) {
    if (s->sampler) llama_sampler_free(s->sampler);
    if (s->ctx) llama_free(s->ctx);
    if (s->model) llama_model_free(s->model);
    delete s;
}

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_it_tratto_notes_core_ai_LlamaNative_init(JNIEnv *env, jobject, jstring backendDir) {
    llama_log_set(quietLog, nullptr);
    // Picks the fastest CPU variant this processor supports (ARMv8.0 … ARMv9.2).
    ggml_backend_load_all_from_path(toString(env, backendDir).c_str());
    llama_backend_init();
}

extern "C" JNIEXPORT jlong JNICALL
Java_it_tratto_notes_core_ai_LlamaNative_load(JNIEnv *env, jobject, jstring path, jint threads, jint contextSize) {
    auto *s = new Session();
    llama_model_params modelParams = llama_model_default_params();
    modelParams.n_gpu_layers = 0;
    s->model = llama_model_load_from_file(toString(env, path).c_str(), modelParams);
    if (!s->model) {
        LOGE("model load failed");
        freeSession(s);
        return 0;
    }
    llama_context_params ctxParams = llama_context_default_params();
    ctxParams.n_ctx = contextSize;
    ctxParams.n_batch = contextSize;
    ctxParams.n_threads = threads;
    ctxParams.n_threads_batch = threads;
    s->ctx = llama_init_from_model(s->model, ctxParams);
    if (!s->ctx) {
        LOGE("context init failed");
        freeSession(s);
        return 0;
    }
    s->sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(s->sampler, llama_sampler_init_greedy());
    LOGI("model loaded, %d threads, context %d", threads, contextSize);
    return reinterpret_cast<jlong>(s);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_it_tratto_notes_core_ai_LlamaNative_complete(JNIEnv *env, jobject, jlong handle, jstring prompt, jint maxTokens) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return nullptr;
    const llama_vocab *vocab = llama_model_get_vocab(s->model);
    std::string text = toString(env, prompt);

    int needed = -llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), nullptr, 0, true, true);
    std::vector<llama_token> tokens(needed);
    if (llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), tokens.data(), needed, true, true) < 0) return nullptr;
    if ((int) tokens.size() + maxTokens > (int) llama_n_ctx(s->ctx)) {
        LOGE("prompt too long: %zu tokens", tokens.size());
        return nullptr;
    }

    llama_memory_clear(llama_get_memory(s->ctx), true);
    llama_sampler_reset(s->sampler);
    if (llama_decode(s->ctx, llama_batch_get_one(tokens.data(), (int32_t) tokens.size())) != 0) return nullptr;

    std::string output;
    char piece[256];
    for (int i = 0; i < maxTokens; i++) {
        llama_token token = llama_sampler_sample(s->sampler, s->ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        int n = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) output.append(piece, n);
        if (llama_decode(s->ctx, llama_batch_get_one(&token, 1)) != 0) break;
    }
    // Raw UTF-8 bytes: NewStringUTF expects modified UTF-8 and may abort on emoji or split characters.
    jbyteArray bytes = env->NewByteArray((jsize) output.size());
    env->SetByteArrayRegion(bytes, 0, (jsize) output.size(), reinterpret_cast<const jbyte *>(output.data()));
    return bytes;
}

extern "C" JNIEXPORT void JNICALL
Java_it_tratto_notes_core_ai_LlamaNative_free(JNIEnv *, jobject, jlong handle) {
    if (handle) freeSession(reinterpret_cast<Session *>(handle));
}
