cmake_minimum_required(VERSION 3.22)
project(a7znext LANGUAGES C CXX ASM)

# liba7z.so : 7-Zip engine (all formats and methods) + JNI bridge.
# The same file also builds the library for a Linux host, where it is used by unit tests.

if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# 7-Zip is slow without optimization, so debug builds are optimized too
string(REPLACE "-O0" "-O2" CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O2")
string(REPLACE "-O0" "-O2" CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O2")

set(Z ${CMAKE_CURRENT_SOURCE_DIR}/7zip)
include(sources.cmake)

find_package(Threads REQUIRED)

add_library(sevenzip OBJECT ${SEVENZIP_SOURCES})
target_compile_definitions(sevenzip PRIVATE NDEBUG _REENTRANT _FILE_OFFSET_BITS=64 _LARGEFILE_SOURCE Z7_ANDROID_GUI)
target_compile_options(sevenzip PRIVATE -O2 -ffunction-sections -fdata-sections -fvisibility=hidden -w)

if(CMAKE_SYSTEM_PROCESSOR MATCHES "^(aarch64|arm64)")
  # the decoder of LZMA in assembler is about 30% faster
  target_sources(sevenzip PRIVATE ${Z}/Asm/arm64/LzmaDecOpt.S)
  set_source_files_properties(${Z}/C/LzmaDec.c PROPERTIES COMPILE_DEFINITIONS Z7_LZMA_DEC_OPT)
endif()

file(GLOB BRIDGE_SOURCES CONFIGURE_DEPENDS bridge/*.cpp)
add_library(a7z SHARED ${BRIDGE_SOURCES} $<TARGET_OBJECTS:sevenzip>)
target_include_directories(a7z PRIVATE ${Z}/CPP/7zip/UI/Common)
target_compile_definitions(a7z PRIVATE NDEBUG _REENTRANT _FILE_OFFSET_BITS=64 _LARGEFILE_SOURCE Z7_ANDROID_GUI)
target_compile_options(a7z PRIVATE -O2 -Wall -Wextra -fvisibility=hidden)
target_link_libraries(a7z PRIVATE Threads::Threads ${CMAKE_DL_LIBS})

target_link_options(a7z PRIVATE -Wl,--no-undefined)
if(ANDROID)
  target_link_options(a7z PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
  target_link_libraries(a7z PRIVATE log)
else()
  find_package(JNI REQUIRED)
  target_include_directories(a7z PRIVATE ${JNI_INCLUDE_DIRS})
endif()

# lib7zsfx.so : it's not a library. It's the static program 7zCon.sfx, which is written before the archive in SFX (.run) files.
# Android only installs files with names lib*.so, so the program has such name.
add_executable(7zsfx ${SFX_SOURCES})
set_target_properties(7zsfx PROPERTIES PREFIX lib SUFFIX .so)
if(CMAKE_LIBRARY_OUTPUT_DIRECTORY)
  set_target_properties(7zsfx PROPERTIES RUNTIME_OUTPUT_DIRECTORY ${CMAKE_LIBRARY_OUTPUT_DIRECTORY})
endif()
target_compile_definitions(7zsfx PRIVATE NDEBUG _REENTRANT _FILE_OFFSET_BITS=64 _LARGEFILE_SOURCE
  Z7_EXTRACT_ONLY Z7_NO_READ_FROM_CODER Z7_SFX Z7_NO_LARGE_PAGES)
target_compile_options(7zsfx PRIVATE -Os -ffunction-sections -fdata-sections -w)
if(CMAKE_SYSTEM_PROCESSOR MATCHES "^(aarch64|arm64)")
  target_sources(7zsfx PRIVATE ${Z}/Asm/arm64/LzmaDecOpt.S)
endif()
target_link_options(7zsfx PRIVATE -static -Wl,--gc-sections -s)
target_link_libraries(7zsfx PRIVATE Threads::Threads)
