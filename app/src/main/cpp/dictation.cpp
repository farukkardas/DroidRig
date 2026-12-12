#include <jni.h>
#include <whisper.h>
#include <algorithm>
#include <atomic>
#include <new>
#include <string>
#include <thread>
#include <vector>

namespace {
struct Decoder {
    whisper_context *ctx;
    std::atomic<bool> cancelled{false};
    explicit Decoder(whisper_context *context) : ctx(context) {}
    ~Decoder() { whisper_free(ctx); }
};
bool cancelled(void *data) {
    return static_cast<Decoder *>(data)->cancelled.load();
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_droidrig_app_speech_WhisperNative_available(JNIEnv *, jobject) {
    return whisper_lang_max_id() > 0;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_droidrig_app_speech_WhisperNative_open(JNIEnv *env, jobject, jstring path) {
    const char *name = env->GetStringUTFChars(path, nullptr);
    if (!name) return 0;
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *ctx = nullptr;
    try {
        ctx = whisper_init_from_file_with_params(name, params);
    } catch (const std::exception &) {
        env->ReleaseStringUTFChars(path, name);
        return 0;
    }
    env->ReleaseStringUTFChars(path, name);
    if (!ctx) return 0;
    auto *decoder = new(std::nothrow) Decoder(ctx);
    if (!decoder) whisper_free(ctx);
    return reinterpret_cast<jlong>(decoder);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_droidrig_app_speech_WhisperNative_decode(
        JNIEnv *env, jobject, jlong handle, jshortArray pcm, jstring language, jboolean draft) {
    auto *decoder = reinterpret_cast<Decoder *>(handle);
    if (!decoder || cancelled(decoder)) return nullptr;
    const char *code = env->GetStringUTFChars(language, nullptr);
    if (!code) return nullptr;
    int lang = whisper_lang_id(code);
    env->ReleaseStringUTFChars(language, code);
    try {
        const int n = env->GetArrayLength(pcm);
        std::vector<jshort> input(n);
        env->GetShortArrayRegion(pcm, 0, n, input.data());
        if (env->ExceptionCheck()) return nullptr;
        std::vector<float> audio(n);
        std::transform(input.begin(), input.end(), audio.begin(), [](jshort s) { return s / 32768.f; });
        auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        params.language = lang >= 0 ? whisper_lang_str(lang) : "auto";
        params.translate = false;
        params.no_context = true;
        params.no_timestamps = true;
        params.print_progress = params.print_realtime = params.print_timestamps = params.print_special = false;
        params.n_threads = std::clamp(std::thread::hardware_concurrency(), 1u, 4u);
        params.temperature_inc = 0;
        params.greedy.best_of = 1;
        if (draft) {
            // 50 encoder frames per second. Limit preview work to audio captured so far
            // and a little padding. Final decoding always uses the full model context.
            const int frames = (n + 319) / 320 + 50;
            params.audio_ctx = std::min(whisper_n_audio_ctx(decoder->ctx), std::max(256, (frames + 127) / 128 * 128));
            params.single_segment = true;
        }
        params.suppress_nst = true;
        params.abort_callback = cancelled;
        params.abort_callback_user_data = decoder;
        if (whisper_full(decoder->ctx, params, audio.data(), n) != 0 || cancelled(decoder)) return nullptr;
        std::string text;
        for (int i = 0; i < whisper_full_n_segments(decoder->ctx); ++i) {
            text += whisper_full_get_segment_text(decoder->ctx, i);
        }
        auto result = env->NewByteArray(static_cast<jsize>(text.size()));
        if (result && !text.empty()) {
            env->SetByteArrayRegion(result, 0, static_cast<jsize>(text.size()),
                                    reinterpret_cast<const jbyte *>(text.data()));
        }
        return result;
    } catch (const std::exception &) {
        return nullptr;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_droidrig_app_speech_WhisperNative_cancel(JNIEnv *, jobject, jlong handle) {
    reinterpret_cast<Decoder *>(handle)->cancelled.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_com_droidrig_app_speech_WhisperNative_close(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Decoder *>(handle);
}
