cmake_minimum_required(VERSION 3.22.1)
project(pd24_audio LANGUAGES CXX)

find_package(oboe REQUIRED CONFIG)

add_library(pd24_audio SHARED
    native_audio.cpp
)

target_compile_features(pd24_audio PRIVATE cxx_std_17)
target_compile_options(pd24_audio PRIVATE -Wall -Wextra)
target_link_libraries(pd24_audio PRIVATE oboe::oboe log)
