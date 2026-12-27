// Turan Asistan 1.5.7 — llama.cpp JNI köprüsü (yalnızca cihaz üstü; ağ kodu yok).
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <string>
#include <vector>
#include <cstring>
#include "llama.h"

#define TAG "TuranLlm"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {
struct Ctx {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    int n_ctx = 0, n_batch = 0;
    std::atomic<bool> abort{false};
    long ttft_ms = -1, gen_ms = 0; int n_gen = 0, n_prompt = 0;
};
bool g_init = false;
void log_cb(enum ggml_log_level lv, const char * text, void *) {
    if (lv >= GGML_LOG_LEVEL_WARN) __android_log_print(ANDROID_LOG_WARN, TAG, "%s", text);
}
long now_ms() { return (long) std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
std::string jstr(JNIEnv * e, jstring s) {
    if (!s) return "";
    const char * c = e->GetStringUTFChars(s, nullptr); std::string r(c ? c : ""); if (c) e->ReleaseStringUTFChars(s, c); return r;
}
void throwJava(JNIEnv * e, const char * m) {
    jclass c = e->FindClass("java/lang/IllegalStateException"); if (c) e->ThrowNew(c, m);
}
// UTF-8 bütünlüğü: parça parça gelen baytlar tam karakter olunca JNI'ye verilir
size_t utf8_complete(const std::string & s) {
    size_t n = s.size(), i = n;
    int back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = (unsigned char) s[i - 1];
        if ((c & 0xC0) == 0x80) { i--; back++; continue; }
        size_t need = c >= 0xF0 ? 4 : c >= 0xE0 ? 3 : c >= 0xC0 ? 2 : 1;
        return (n - (i - 1)) >= need ? n : i - 1;
    }
    return n;
}
} // namespace


// ---- işlemci özelliği (v1.5.8): getauxval + SIGILL korumalı deneme ----
#if defined(__aarch64__)
#include <sys/auxv.h>
#include <setjmp.h>
#include <signal.h>
static sigjmp_buf g_jb;
static void on_ill(int) { siglongjmp(g_jb, 1); }
static int try_insn(int which) {
    struct sigaction sa; memset(&sa, 0, sizeof sa); sa.sa_handler = on_ill; sigemptyset(&sa.sa_mask);
    struct sigaction old; sigaction(SIGILL, &sa, &old);
    int ok = 0;
    if (sigsetjmp(g_jb, 1) == 0) {
        if (which == 0) asm volatile(".arch_extension dotprod\n\tsdot v0.4s, v1.16b, v2.16b" ::: "v0");
        else asm volatile(".arch_extension fp16\n\tfadd v0.8h, v1.8h, v2.8h" ::: "v0");
        ok = 1;
    }
    sigaction(SIGILL, &old, nullptr);
    return ok;
}
static int cpu_features() {
    unsigned long hw = getauxval(AT_HWCAP);
    bool dp = (hw & (1UL << 20)) != 0;   // HWCAP_ASIMDDP
    bool fp = (hw & (1UL << 10)) != 0;   // HWCAP_ASIMDHP
    if (dp && fp) return 1;
    if (!dp) dp = try_insn(0) != 0;
    if (!fp) fp = try_insn(1) != 0;
    return dp && fp ? 1 : 0;
}
#else
static int cpu_features() { return 1; }
#endif

extern "C" {

JNIEXPORT jint JNICALL Java_com_ahmet_emirerituran_LlamaBridge_nativeCpuFeatures(JNIEnv *, jclass) { return cpu_features(); }

JNIEXPORT jlong JNICALL Java_com_ahmet_emirerituran_LlamaBridge_nativeLoad(JNIEnv * env, jclass, jstring jpath, jint nCtx, jint nThreads) {
    if (!g_init) { llama_log_set(log_cb, nullptr); llama_backend_init(); g_init = true; }
    std::string path = jstr(env, jpath);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model * m = llama_model_load_from_file(path.c_str(), mp);
    if (!m) { LOGW("model yüklenemedi: %s", path.c_str()); return 0; }
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = nCtx; cp.n_batch = 512; cp.n_ubatch = 512;
    cp.n_threads = nThreads; cp.n_threads_batch = nThreads;
    llama_context * c = llama_init_from_model(m, cp);
    if (!c) { llama_model_free(m); LOGW("bağlam oluşturulamadı"); return 0; }
    Ctx * x = new Ctx(); x->model = m; x->ctx = c; x->vocab = llama_model_get_vocab(m);
    x->n_ctx = (int) llama_n_ctx(c); x->n_batch = (int) cp.n_batch;
    LOGI("model hazır n_ctx=%d threads=%d", x->n_ctx, nThreads);
    return (jlong) (intptr_t) x;
}

JNIEXPORT void JNICALL Java_com_ahmet_emirerituran_LlamaBridge_nativeAbort(JNIEnv *, jclass, jlong h) {
    if (h) ((Ctx *) (intptr_t) h)->abort = true;
}

JNIEXPORT void JNICALL Java_com_ahmet_emirerituran_LlamaBridge_nativeFree(JNIEnv *, jclass, jlong h) {
    Ctx * x = (Ctx *) (intptr_t) h; if (!x) return;
    if (x->ctx) llama_free(x->ctx);
    if (x->model) llama_model_free(x->model);
    delete x;
}

JNIEXPORT jstring JNICALL Java_com_ahmet_emirerituran_LlamaBridge_nativeStats(JNIEnv * env, jclass, jlong h) {
    Ctx * x = (Ctx *) (intptr_t) h; if (!x) return env->NewStringUTF("");
    char b[160]; snprintf(b, sizeof b, "{\"ttftMs\":%ld,\"genMs\":%ld,\"genTokens\":%d,\"promptTokens\":%d}", x->ttft_ms, x->gen_ms, x->n_gen, x->n_prompt);
    return env->NewStringUTF(b);
}

JNIEXPORT jstring JNICALL Java_com_ahmet_emirerituran_LlamaBridge_nativeChat(JNIEnv * env, jclass, jlong h, jstring jsys, jstring juser, jint maxTok, jfloat temp) {
    Ctx * x = (Ctx *) (intptr_t) h;
    if (!x) { throwJava(env, "model yok"); return nullptr; }
    x->abort = false; x->ttft_ms = -1; x->gen_ms = 0; x->n_gen = 0; x->n_prompt = 0;
    std::string sys = jstr(env, jsys), user = jstr(env, juser);
    llama_chat_message msgs[2] = { {"system", sys.c_str()}, {"user", user.c_str()} };
    const char * tmpl = llama_model_chat_template(x->model, nullptr);
    std::vector<char> buf(sys.size() + user.size() + 512);
    int n = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t) buf.size());
    if (n > (int) buf.size()) { buf.resize(n); n = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t) buf.size()); }
    std::string prompt;
    if (n < 0) { // şablon çözülemedi: ChatML
        prompt = "<|im_start|>system\n" + sys + "<|im_end|>\n<|im_start|>user\n" + user + "<|im_end|>\n<|im_start|>assistant\n";
    } else prompt.assign(buf.data(), n);

    int np = -llama_tokenize(x->vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (np <= 0) { throwJava(env, "tokenize"); return nullptr; }
    std::vector<llama_token> toks(np);
    if (llama_tokenize(x->vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(), np, true, true) < 0) { throwJava(env, "tokenize"); return nullptr; }
    if (np + 32 > x->n_ctx) {
        throwJava(env, "istem çok uzun"); return nullptr;
    }
    if (np + maxTok > x->n_ctx) {
        maxTok = x->n_ctx - np;
    }
    x->n_prompt = np;
    llama_memory_clear(llama_get_memory(x->ctx), true);

    // v1.9.1: daha net, tutarlı ve tekrarsız Türkçe üretim için min_p + tekrar cezası
    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_min_p(0.05f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(x->vocab), 64, 1.12f, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(7));
    llama_batch_ext * batch = llama_batch_ext_init(x->ctx);

    long t0 = now_ms();
    std::string out, pending;
    bool ok = true; int pos = 0;
    llama_token tok = 0;
    for (int off = 0; off < np && ok; off += x->n_batch) {
        int cnt = std::min(x->n_batch, np - off);
        llama_batch_ext_clear(batch);
        for (int i = 0; i < cnt; i++) {
            int idx = llama_batch_ext_add_token(batch, 0, toks[off + i]);
            llama_pos p = pos + i; llama_batch_ext_set_pos(batch, idx, &p);
        }
        llama_batch_ext_set_output_logits(batch, cnt - 1, true);
        if (llama_process(x->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) { ok = false; break; }
        pos += cnt;
        if (x->abort) { ok = false; break; }
    }
    int produced = 0;
    while (ok && produced < maxTok && !x->abort) {
        tok = llama_sampler_sample(smpl, x->ctx, -1);
        if (x->ttft_ms < 0) x->ttft_ms = now_ms() - t0;
        if (llama_vocab_is_eog(x->vocab, tok)) break;
        char pc[256]; int pl = llama_token_to_piece(x->vocab, tok, pc, sizeof pc, 0, false);
        if (pl > 0) pending.append(pc, pl);
        size_t k = utf8_complete(pending);
        out.append(pending, 0, k); pending.erase(0, k);
        produced++;
        // v1.9.1: şablon sonu veya sahte kullanıcı turu sızıntısını anında durdur
        static const char * STOPS[] = { "<end_of_turn>", "<|im_end|>", "\nKomutan:", "\nKullanıcı:" };
        bool hitStop = false;
        for (const char * st : STOPS) {
            size_t posStop = out.rfind(st);
            if (posStop != std::string::npos && posStop + std::strlen(st) >= out.size() - 4) {
                out.erase(posStop); hitStop = true; break;
            }
        }
        if (hitStop) break;
        llama_batch_ext_clear(batch);
        llama_batch_ext_add_token(batch, 0, tok);
        llama_pos p = pos; llama_batch_ext_set_pos(batch, 0, &p);
        llama_batch_ext_set_output_logits(batch, 0, true);
        if (llama_process(x->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) { ok = false; break; }
        pos++;
    }
    x->n_gen = produced; x->gen_ms = now_ms() - t0;
    bool aborted = x->abort;
    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    if (aborted) { throwJava(env, "iptal"); return nullptr; }
    if (!ok) { throwJava(env, "çözümleme hatası"); return nullptr; }
    LOGI("üretim: istem=%d üretilen=%d ilk-belirteç=%ldms toplam=%ldms", np, produced, x->ttft_ms, x->gen_ms);
    return env->NewStringUTF(out.c_str());
}

} // extern "C"
