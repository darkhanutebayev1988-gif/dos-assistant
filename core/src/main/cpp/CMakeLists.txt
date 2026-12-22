cmake_minimum_required(VERSION 3.22.1)
project("dosllm" LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp source pinned by commit (see tools/fetch_llama.sh). Not vendored into source.zip.
set(LLAMA_SRC "${LLAMA_CPP_DIR}")
if(NOT EXISTS "${LLAMA_SRC}/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp not found at ${LLAMA_SRC}; run tools/fetch_llama.sh")
endif()

set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_MTMD OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
# One libggml-cpu-<variant>.so per CPU level; the best is picked at runtime (no SIGILL on older cores).
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)

add_subdirectory(${LLAMA_SRC} build-llama)

add_library(dosllm SHARED dos_llm.cpp dos_llm_jni.cpp)
target_compile_definitions(dosllm PRIVATE DOS_BACKEND_DL)
target_include_directories(dosllm PRIVATE ${LLAMA_SRC}/include ${LLAMA_SRC}/ggml/include)
target_link_libraries(dosllm llama ggml log)
target_link_options(dosllm PRIVATE "-Wl,--gc-sections" "-Wl,-z,max-page-size=16384")

# Offline Whisper (v16): whisper.cpp pinned by commit (see tools/fetch_whisper.sh), built against the ggml above,
# so the process has ONE ggml. Only whisper.cpp's own source is compiled; its bundled ggml copy is not used.
if(DEFINED WHISPER_CPP_DIR AND EXISTS "${WHISPER_CPP_DIR}/src/whisper.cpp")
    add_library(doswhisper SHARED ${WHISPER_CPP_DIR}/src/whisper.cpp ${WHISPER_CPP_DIR}/src/aneforge/whisper-aneforge.cpp dos_whisper_jni.cpp)
    target_compile_definitions(doswhisper PRIVATE WHISPER_SHARED WHISPER_BUILD WHISPER_VERSION="1.9.6-c331e9c")
    target_include_directories(doswhisper PRIVATE ${WHISPER_CPP_DIR}/include ${WHISPER_CPP_DIR}/src ${LLAMA_SRC}/ggml/include)
    target_link_libraries(doswhisper ggml ggml-base log)
    target_link_options(doswhisper PRIVATE "-Wl,--gc-sections" "-Wl,-z,max-page-size=16384")
else()
    message(FATAL_ERROR "whisper.cpp not found at ${WHISPER_CPP_DIR}; run tools/fetch_whisper.sh")
endif()
