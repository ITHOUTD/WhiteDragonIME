cmake_minimum_required(VERSION 3.31)
project(whale_adb_pairing LANGUAGES CXX)

find_package(boringssl REQUIRED CONFIG)
add_library(whale_adb_pairing SHARED adb_pairing.cpp)
target_compile_features(whale_adb_pairing PRIVATE cxx_std_17)
target_link_options(whale_adb_pairing PRIVATE -Wl,--exclude-libs,ALL)
target_link_libraries(whale_adb_pairing PRIVATE log boringssl::crypto_static)
