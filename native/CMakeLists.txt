cmake_minimum_required(VERSION 3.22)
project(kmd C)

add_library(kmd SHARED kmd.c)
target_compile_options(kmd PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(kmd log m)
set_target_properties(kmd PROPERTIES SUFFIX ".so")
