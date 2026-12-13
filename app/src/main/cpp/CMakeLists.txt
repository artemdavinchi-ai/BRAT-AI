cmake_minimum_required(VERSION 3.22.1)
project(brat_vulkan_probe LANGUAGES CXX)

add_library(brat_vulkan_probe SHARED vulkan_probe.cpp)
target_compile_features(brat_vulkan_probe PRIVATE cxx_std_17)

find_library(log-lib log)
find_library(vulkan-lib vulkan)

if(NOT vulkan-lib)
    message(FATAL_ERROR "Android Vulkan loader library was not found")
endif()

target_link_libraries(brat_vulkan_probe PRIVATE ${vulkan-lib} ${log-lib})
