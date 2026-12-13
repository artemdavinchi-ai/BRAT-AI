cmake_minimum_required(VERSION 3.22.1)
project(brat_vulkan_probe LANGUAGES CXX)

add_library(brat_vulkan_probe SHARED vulkan_probe.cpp vulkan_renderer.cpp vulkan_matter_solver.cpp)
target_compile_features(brat_vulkan_probe PRIVATE cxx_std_17)
target_compile_definitions(brat_vulkan_probe PRIVATE VK_USE_PLATFORM_ANDROID_KHR)

find_library(log-lib log)
find_library(android-lib android)
find_library(VULKAN_LIB vulkan)

if(NOT VULKAN_LIB)
    message(FATAL_ERROR "Android Vulkan loader library was not found")
endif()

target_link_libraries(brat_vulkan_probe PRIVATE ${VULKAN_LIB} ${log-lib} ${android-lib})
