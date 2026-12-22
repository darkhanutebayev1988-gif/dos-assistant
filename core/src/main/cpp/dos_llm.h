#pragma once
#include <string>

// Minimal offline intent engine on llama.cpp. The model only ever produces grammar-constrained JSON TEXT;
// the Kotlin side validates it against the action allowlist. Nothing here can perform an action.
struct DosLlm;

// promptTemplate: the whole instruction text; it must contain "<<<Q>>>" where the owner's sentence goes.
// The part before the placeholder is evaluated once at load and kept in the KV cache.
DosLlm * dos_llm_load(const std::string & modelPath, const std::string & promptTemplate, int nThreads, int nCtx, std::string & err);
// Returns the JSON text (may be empty on error, err set). msOut: wall time of this call.
std::string dos_llm_run(DosLlm * llm, const std::string & query, const std::string & grammar, int maxTokens, double & msOut, std::string & err);
int dos_llm_prefix_tokens(DosLlm * l);
void dos_llm_free(DosLlm * llm);
// Set once per process before the first load (Android: the app's native library dir, so CPU variants are found).
void dos_llm_backend_init(const char * backendDir);
