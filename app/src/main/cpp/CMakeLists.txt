cmake_minimum_required(VERSION 3.22.1)
project(guitar_llm)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp hentes af CI (eller manuelt) hertil — kopier aldrig som tomt submodule.
set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/llama.cpp")
if(NOT EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(FATAL_ERROR
        "llama.cpp mangler i ${LLAMA_CPP_DIR}. "
        "Klon med: git clone --depth 1 --branch b3751 https://github.com/ggml-org/llama.cpp.git ${LLAMA_CPP_DIR} "
        "(GitHub Actions gør dette automatisk før build).")
endif()

# CPU-only, arm64-v8a (abiFilters i app/build.gradle.kts begrænser til arm64).
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)

add_subdirectory(${LLAMA_CPP_DIR} ${CMAKE_CURRENT_BINARY_DIR}/llama)

add_library(guitar_llm SHARED llama_bridge.cpp)

target_include_directories(guitar_llm PRIVATE
    ${LLAMA_CPP_DIR}/include
    ${LLAMA_CPP_DIR}/ggml/include
)

# NB: kun `llama` linkes direkte — det trækker ggml ind som PUBLIC-afhængighed.
target_link_libraries(guitar_llm PRIVATE
    llama
    log
)

target_compile_options(guitar_llm PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter)
