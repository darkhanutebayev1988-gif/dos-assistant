#include "dos_llm.h"
#include "llama.h"
#include "ggml-backend.h"
#include <algorithm>
#include <chrono>
#include <cstring>
#include <mutex>
#include <vector>

struct DosLlm {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    llama_batch_ext * batch = nullptr;
    int nPrefix = 0;
    int nCtx = 0;
    std::string suffix;
    std::mutex mu;
};

static std::once_flag g_init;

void dos_llm_backend_init(const char * backendDir) {
    std::string d = backendDir ? backendDir : "";
    std::call_once(g_init, [d]() {
#ifdef DOS_BACKEND_DL
        if (!d.empty()) ggml_backend_load_all_from_path(d.c_str()); else ggml_backend_load_all();
#endif
        llama_backend_init();
    });
}

static bool tokenize(const llama_vocab * vocab, const std::string & s, bool addSpecial, std::vector<llama_token> & out) {
    int n = -llama_tokenize(vocab, s.c_str(), (int32_t) s.size(), nullptr, 0, addSpecial, true);
    if (n <= 0) { out.clear(); return n == 0; }
    out.resize(n);
    return llama_tokenize(vocab, s.c_str(), (int32_t) s.size(), out.data(), (int32_t) out.size(), addSpecial, true) >= 0;
}

// Decodes tokens at positions pos0.. in chunks; logits only for the very last token.
static bool decode(DosLlm * l, const std::vector<llama_token> & toks, int pos0, int chunk) {
    for (size_t i = 0; i < toks.size(); i += chunk) {
        size_t n = std::min(toks.size() - i, (size_t) chunk);
        llama_batch_ext_clear(l->batch);
        for (size_t j = 0; j < n; ++j) {
            int32_t idx = llama_batch_ext_add_token(l->batch, 0, toks[i + j]);
            llama_pos pos = pos0 + (llama_pos) (i + j);
            llama_batch_ext_set_pos(l->batch, idx, &pos);
        }
        if (i + n == toks.size()) llama_batch_ext_set_output_logits(l->batch, (int32_t) n - 1, true);
        if (llama_process(l->ctx, LLAMA_PROCESS_TYPE_DECODE, l->batch)) return false;
    }
    return true;
}

DosLlm * dos_llm_load(const std::string & modelPath, const std::string & promptTemplate, int nThreads, int nCtx, std::string & err) {
    const std::string PH = "<<<Q>>>";
    auto mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model * model = llama_model_load_from_file(modelPath.c_str(), mp);
    if (!model) { err = "model load failed"; return nullptr; }
    auto * l = new DosLlm();
    l->model = model;
    l->vocab = llama_model_get_vocab(model);

    // Render the model's own chat template around a single user turn, then split at the placeholder.
    const char * tmpl = llama_model_chat_template(model, nullptr);
    llama_chat_message msg = { "user", promptTemplate.c_str() };
    std::vector<char> buf(promptTemplate.size() * 2 + 1024);
    int n = llama_chat_apply_template(tmpl, &msg, 1, true, buf.data(), (int32_t) buf.size());
    if (n > (int) buf.size()) { buf.resize(n + 1); n = llama_chat_apply_template(tmpl, &msg, 1, true, buf.data(), (int32_t) buf.size()); }
    std::string rendered = n > 0 ? std::string(buf.data(), n) : promptTemplate;
    size_t at = rendered.find(PH);
    if (at == std::string::npos) { err = "placeholder missing"; dos_llm_free(l); return nullptr; }
    std::string prefix = rendered.substr(0, at);
    l->suffix = rendered.substr(at + PH.size());

    std::vector<llama_token> toks;
    if (!tokenize(l->vocab, prefix, true, toks)) { err = "tokenize failed"; dos_llm_free(l); return nullptr; }
    auto cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) toks.size() + (uint32_t) nCtx; // nCtx = room for query + answer
    cp.n_batch = 512;
    cp.n_ubatch = 128; // small compute buffer (RAM) on phones
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;
    cp.no_perf = true;
    l->ctx = llama_init_from_model(model, cp);
    if (!l->ctx) { err = "context init failed"; dos_llm_free(l); return nullptr; }
    l->batch = llama_batch_ext_init(l->ctx);

    l->nCtx = (int) llama_n_ctx(l->ctx);
    if (!decode(l, toks, 0, 512)) { err = "prefix decode failed"; dos_llm_free(l); return nullptr; }
    l->nPrefix = (int) toks.size();
    return l;
}

int dos_llm_prefix_tokens(DosLlm * l) { return l ? l->nPrefix : 0; }

std::string dos_llm_run(DosLlm * l, const std::string & query, const std::string & grammar, int maxTokens, double & msOut, std::string & err) {
    std::lock_guard<std::mutex> g(l->mu);
    auto t0 = std::chrono::steady_clock::now();
    std::string out;
    llama_memory_seq_rm(llama_get_memory(l->ctx), 0, l->nPrefix, -1);
    std::string q = query.substr(0, 400);
    std::vector<llama_token> toks;
    if (!tokenize(l->vocab, q + l->suffix, false, toks)) { err = "tokenize failed"; return ""; }
    if (l->nPrefix + (int) toks.size() + maxTokens > l->nCtx) { err = "too long"; return ""; }
    if (!decode(l, toks, l->nPrefix, 512)) { err = "decode failed"; return ""; }
    int pos = l->nPrefix + (int) toks.size();

    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler * gr = llama_sampler_init_grammar(l->vocab, grammar.c_str(), "root");
    if (!gr) { llama_sampler_free(smpl); err = "bad grammar"; return ""; }
    // Mild repetition penalty: stops small models from looping inside a text slot.
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(l->vocab), 48, 1.15f, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, gr);
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    for (int i = 0; i < maxTokens; ++i) {
        llama_token t = llama_sampler_sample(smpl, l->ctx, -1);
        if (llama_vocab_is_eog(l->vocab, t)) break;
        char piece[256];
        int n = llama_token_to_piece(l->vocab, t, piece, sizeof(piece), 0, false);
        if (n > 0) out.append(piece, n);
        // The grammar's root ends with "]}": stop as soon as the object is closed.
        if (out.size() > 2 && out.compare(out.size() - 2, 2, "]}") == 0) break;
        std::vector<llama_token> one = { t };
        if (!decode(l, one, pos, 1)) { err = "decode failed"; break; }
        pos++;
    }
    llama_sampler_free(smpl);
    msOut = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    return out;
}

void dos_llm_free(DosLlm * l) {
    if (!l) return;
    if (l->batch) llama_batch_ext_free(l->batch);
    if (l->ctx) llama_free(l->ctx);
    if (l->model) llama_model_free(l->model);
    delete l;
}
