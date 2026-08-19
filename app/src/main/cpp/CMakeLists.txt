cmake_minimum_required(VERSION 3.22)
project(DeepChatNative)

# llama.cpp：只编推理内核，测试/示例/服务器/工具链全关——编译快、体积小
set(LLAMA_BUILD_TESTS   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER  OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS   OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL          OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP         OFF CACHE BOOL "" FORCE)  # NDK 的 OpenMP 偶发链接问题，先关
# x86_64（模拟器）默认只编 SSE2 基线，慢 10 倍+。MuMu 透传宿主 CPU，AVX2/FMA 可用
if (${CMAKE_ANDROID_ARCH_ABI} STREQUAL "x86_64")
    set(GGML_AVX2 ON CACHE BOOL "" FORCE)
    set(GGML_FMA  ON CACHE BOOL "" FORCE)
    set(GGML_F16C ON CACHE BOOL "" FORCE)
endif()
add_subdirectory(llama.cpp)

find_library(log-lib log)

# 我们的 JNI 桥：Kotlin (LlamaBridge) <--JNI--> 这里 <--C API--> llama.cpp
add_library(llamajni SHARED llama-jni.cpp)
target_link_libraries(llamajni
    PRIVATE
    llama
    ${log-lib})
