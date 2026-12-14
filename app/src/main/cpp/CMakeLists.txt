cmake_minimum_required(VERSION 3.18.1)

project("praat_ndk" LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(
    praat_ndk
    SHARED
    praat_dsp.cpp
    jni_bridge.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    praat_ndk
    ${log-lib}
    m
)
