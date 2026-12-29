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
set(GGML_SVE OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)

# ── Hastighedsindstillinger (verificeret mod llama.cpp b3751's CMake) ─────────
# * AGP bygger Debug med CMAKE_BUILD_TYPE=Debug, hvor CMake-standardflaget kun
#   er "-g" (implicit -O0). Uden modtræk ville ggml's C-kerner (Q4_K/Q8_0-matvec)
#   være uoptimerede i Debug-APK'er. Vi tvinger derfor -O3 -DNDEBUG på alle
#   native targets nedenfor — uanset build-variant (Debug == Release fartmæssigt).
# * b3751 har INGEN runtime CPU-dispatch (GGML_CPU_ALL_VARIANTS/backend-DL kom
#   først i nyere llama.cpp), og compiler-default for arm64-v8a er ARMv8-A uden
#   fp16/dotprod. ARMv8.2-udvidelserne kræver -march ved compile-tid og kan
#   SIGILL-crashe på pre-2018-SoC'er, så de ligger bag en option (default OFF =
#   sikker arm64-v8a-baseline med NEON). Slå til på enheder med Snapdragon
#   845+/Kirin 980+/Helio G90+ via -DGUITAR_ARM82_FEATURES=ON for hurtigere
#   int8/fp16-kerner.
option(GUITAR_ARM82_FEATURES
    "ARMv8.2 fp16+dotprod til ggml/llama (kræver 2018+ SoC; ellers SIGILL)" OFF)

set(GUITAR_BUILD_FLAGS "-O3 -DNDEBUG")
set(GUITAR_ARCH_FLAGS "")
if(GUITAR_ARM82_FEATURES)
    set(GUITAR_ARCH_FLAGS -march=armv8.2-a+fp16+dotprod)
    set(GUITAR_BUILD_FLAGS "-O3 -DNDEBUG armv8.2-a+fp16+dotprod")
endif()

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

target_compile_options(guitar_llm PRIVATE -O3 -Wall -Wextra -Wno-unused-parameter ${GUITAR_ARCH_FLAGS})
target_compile_definitions(guitar_llm PRIVATE
    NDEBUG
    GUITAR_BUILD_FLAGS_STR="${GUITAR_BUILD_FLAGS}"
)
if(GUITAR_ARM82_FEATURES)
    target_compile_definitions(guitar_llm PRIVATE GUITAR_ARM82_ENABLED=1)
endif()

# Tving -O3 -DNDEBUG på ggml/llama-kernerne også i Debug-builds (se ovenfor).
# Tilføjet efter add_subdirectory, så flaget står sidst på kommandolinjen og
# vinder over Debug-variantens implicitte -O0.
foreach(_tgt ggml ggml-base ggml-cpu llama)
    if(TARGET ${_tgt})
        target_compile_options(${_tgt} PRIVATE -O3 ${GUITAR_ARCH_FLAGS})
        target_compile_definitions(${_tgt} PRIVATE NDEBUG)
    endif()
endforeach()
unset(_tgt)
