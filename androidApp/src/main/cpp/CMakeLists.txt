# The bridge to Qualcomm's QNN for the Zipformer (qnn_transducer.cpp). QNN's headers come from the QAIRT SDK the
# build fetches (androidApp/build.gradle.kts, qnnHeaders); its libraries are loaded at run time from the APK's
# native folder.
cmake_minimum_required(VERSION 3.22)
project(qnntransducer CXX)
set(CMAKE_CXX_STANDARD 17)
add_library(qnntransducer SHARED qnn_transducer.cpp)
target_include_directories(qnntransducer PRIVATE ${QNN_INCLUDE})
target_compile_options(qnntransducer PRIVATE -O2 -fvisibility=hidden -Wall)
target_link_libraries(qnntransducer log dl)
target_link_options(qnntransducer PRIVATE "-Wl,-z,max-page-size=16384")
