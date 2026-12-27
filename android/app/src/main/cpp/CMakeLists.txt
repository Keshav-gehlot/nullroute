cmake_minimum_required(VERSION 3.22.1)
project(nullroute_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(nullroute_native SHARED
    nullroute_core.cpp
    nullroute_jni.cpp
)

target_compile_options(nullroute_native PRIVATE -O2 -Wall -Wextra)

find_library(log-lib log)
target_link_libraries(nullroute_native ${log-lib})
