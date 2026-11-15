cmake_minimum_required(VERSION 3.22)
project(tratto_llm C CXX)

# Always optimized (an unoptimized llama.cpp is too slow even for testing) and without DWARF debug info:
# NDK 30 clang on Windows crashes compiling the SVE2 CPU variant with -g. Crash reports keep the symbol table.
foreach(config DEBUG RELEASE RELWITHDEBINFO MINSIZEREL)
    set(CMAKE_C_FLAGS_${config} "-O3 -g0 -DNDEBUG" CACHE STRING "" FORCE)
    set(CMAKE_CXX_FLAGS_${config} "-O3 -g0 -DNDEBUG" CACHE STRING "" FORCE)
endforeach()

# Shared ggml with every Android ARM64 CPU variant (ARMv8.0 ... ARMv9.2) as a dynamic backend:
# at runtime the fastest variant supported by the device is loaded, so one APK runs on old and new tablets.
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)

# Library only: no tools, examples, tests, server, network.
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)

add_subdirectory(llama.cpp)

add_library(tratto_llm SHARED tratto_llm.cpp)
target_link_libraries(tratto_llm PRIVATE llama ggml log)
