// JNI 桥：把 llama.cpp 的 C API 包成 4 个 Java 方法给 Kotlin 调。
// 刻意保持薄——模板拼接、UTF-8 缓冲、指标统计都放 Kotlin 侧（好读好改），
// 这里只做"加载模型 / 逐 token 回调生成"两件 C++ 擅长的事。
#include <jni.h>
#include <android/log.h>
#include <chrono>
#include <string>
#include <vector>
#include "llama.h"

#define TAG "DeepChat"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static llama_model   *g_model = nullptr;
static llama_context *g_ctx   = nullptr;
static std::string    g_loaded_path;   // 记住已加载的路径：同款模型不重复加载

static void free_all() {
    if (g_ctx)   { llama_free(g_ctx);         g_ctx   = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_loaded_path.clear();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_deepchat_data_LlamaBridge_nativeLoadModel(
        JNIEnv *env, jobject, jstring jpath, jint n_ctx, jint n_threads) {
    const char *c = env->GetStringUTFChars(jpath, nullptr);
    std::string path(c);
    env->ReleaseStringUTFChars(jpath, c);

    if (g_model && g_loaded_path == path) return JNI_TRUE;  // 已加载同款，复用
    free_all();

    auto t0 = std::chrono::steady_clock::now();
    g_model = llama_model_load_from_file(path.c_str(), llama_model_default_params());
    if (!g_model) { LOGE("模型文件加载失败：%s", path.c_str()); return JNI_FALSE; }

    auto cp          = llama_context_default_params();
    cp.n_ctx         = n_ctx;
    cp.n_batch       = n_ctx;   // 默认 512：历史一长，整段 prompt 一批解码会超限
    cp.n_threads     = n_threads;
    cp.n_threads_batch = n_threads;
    g_ctx = llama_init_from_model(g_model, cp);
    if (!g_ctx) { free_all(); return JNI_FALSE; }

    g_loaded_path = path;
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                  std::chrono::steady_clock::now() - t0).count();
    LOGI("模型加载完成（%d 线程，ctx=%d）耗时 %lld ms", n_threads, n_ctx, (long long) ms);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_deepchat_data_LlamaBridge_nativeIsLoaded(JNIEnv *, jobject) {
    return g_model ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_deepchat_data_LlamaBridge_nativeFree(JNIEnv *, jobject) {
    free_all();
}

// 逐 token 生成，每片字节经 callback 回传 Kotlin；callback 返回 false 立刻停止
// （协程取消时 Kotlin 侧让它停）。字节可能是半个汉字，完整解码在 Kotlin 做。
extern "C" JNIEXPORT void JNICALL
Java_com_example_deepchat_data_LlamaBridge_nativeGenerate(
        JNIEnv *env, jobject, jstring jprompt, jobject callback) {
    if (!g_model || !g_ctx) { LOGE("模型未加载就要求生成"); return; }

    const char *c = env->GetStringUTFChars(jprompt, nullptr);
    std::string prompt(c);
    env->ReleaseStringUTFChars(jprompt, c);

    jclass    cb_cls   = env->GetObjectClass(callback);
    jmethodID on_token = env->GetMethodID(cb_cls, "onToken", "([B)Z");

    const llama_vocab *vocab = llama_model_get_vocab(g_model);

    // 两段式 tokenize：空缓冲查询返回"负的所需数量"（官方约定，见 examples/simple），要取负
    auto need = -llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                                nullptr, 0, true, true);
    std::vector<llama_token> tokens(need);
    llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                   tokens.data(), (int32_t) tokens.size(), true, true);

    if (llama_decode(g_ctx, llama_batch_get_one(tokens.data(), (int32_t) tokens.size())) != 0) {
        LOGE("prompt 解码失败（可能超过上下文长度）");
        return;
    }

    // 采样链：温度 0.7 + top_p 0.8（Qwen 官方推荐档）
    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.8f, 1.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(-1));

    auto   t_start = std::chrono::steady_clock::now();
    auto   t_first = t_start;
    bool   first   = true;
    int    n_out   = 0;

    while (true) {
        llama_token id = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, id)) break;   // <|im_end|> 之类：模型认为说完了

        char piece[64];
        int  n = llama_token_to_piece(vocab, id, piece, sizeof(piece), 0, false);
        if (n <= 0) continue;

        if (first) {
            t_first = std::chrono::steady_clock::now();
            first   = false;
        }

        jbyteArray jb = env->NewByteArray(n);
        env->SetByteArrayRegion(jb, 0, n, (const jbyte *) piece);
        jboolean keep = env->CallBooleanMethod(callback, on_token, jb);
        env->DeleteLocalRef(jb);
        n_out++;
        if (!keep) break;  // Kotlin 侧说停（协程已取消）

        // 把刚吐出的 token 喂回去，作为下一轮的输入
        if (llama_decode(g_ctx, llama_batch_get_one(&id, 1)) != 0) {
            LOGE("生成中解码失败");
            break;
        }
    }

    auto  t_end   = std::chrono::steady_clock::now();
    double total  = std::chrono::duration<double>(t_end - t_start).count();
    double ttft   = std::chrono::duration<double, std::milli>(t_first - t_start).count();
    if (n_out > 0 && total > 0) {
        LOGI("生成统计：%d tokens | 首字 %.0f ms | 总耗时 %.1f s | %.1f tok/s",
             n_out, ttft, total, n_out / total);
    }

    llama_sampler_free(smpl);
}
