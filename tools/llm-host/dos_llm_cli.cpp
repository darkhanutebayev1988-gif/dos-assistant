// Host benchmark for the exact engine code used on the phone (core/src/main/cpp/dos_llm.cpp).
#include "../../core/src/main/cpp/dos_llm.h"
#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>
#include <chrono>

static std::string slurp(const char * p) { std::ifstream f(p); std::stringstream s; s << f.rdbuf(); return s.str(); }

int main(int argc, char ** argv) {
    if (argc < 5) { fprintf(stderr, "usage: model prompt.txt grammar.gbnf queries.txt [threads]\n"); return 1; }
    int threads = argc > 5 ? atoi(argv[5]) : 4;
    dos_llm_backend_init(nullptr);
    std::string err;
    auto t0 = std::chrono::steady_clock::now();
    DosLlm * l = dos_llm_load(argv[1], slurp(argv[2]), threads, 512, err);
    double loadMs = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    if (!l) { fprintf(stderr, "load failed: %s\n", err.c_str()); return 1; }
    fprintf(stdout, "LOAD_MS %.0f\n", loadMs);
    std::string g = slurp(argv[3]);
    std::ifstream q(argv[4]); std::string line;
    while (std::getline(q, line)) {
        if (line.empty()) continue;
        double ms = 0; err.clear();
        std::string out = dos_llm_run(l, line, g, 96, ms, err);
        fprintf(stdout, "%.0fms\t%s\t%s%s\n", ms, line.c_str(), out.c_str(), err.empty() ? "" : ("  ERR " + err).c_str());
        fflush(stdout);
    }
    dos_llm_free(l);
}
