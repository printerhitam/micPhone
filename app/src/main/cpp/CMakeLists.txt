cmake_minimum_required(VERSION 3.22.1)
project(livemic-lib LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(OBOE_SOURCE_DIR "$ENV{OBOE_SRC_DIR}")
if(NOT EXISTS "${OBOE_SOURCE_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "Oboe source not found. Set OBOE_SRC_DIR from shell.nix")
endif()

add_subdirectory(${OBOE_SOURCE_DIR} ${CMAKE_BINARY_DIR}/oboe)

add_library(livemic-lib SHARED native-lib.cpp)

target_include_directories(livemic-lib PRIVATE ${OBOE_SOURCE_DIR}/include)

target_link_libraries(
    livemic-lib
    oboe
    android
    log
)
