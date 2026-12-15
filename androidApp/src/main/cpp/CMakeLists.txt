# The bridges to Qualcomm's QNN: the Zipformer (qnn_transducer.cpp) and one graph of the face portrait (qnn_graph.cpp),
# sharing qnn_common.h. QNN's headers come from the QAIRT SDK the build fetches (androidApp/build.gradle.kts,
# qnnHeaders); its libraries are loaded at run time from the APK's native folder.
cmake_minimum_required(VERSION 3.22)
project(qnntransducer CXX)
set(CMAKE_CXX_STANDARD 17)
foreach(bridge qnntransducer qnngraph)
  if(bridge STREQUAL "qnntransducer")
    add_library(${bridge} SHARED qnn_transducer.cpp)
  else()
    add_library(${bridge} SHARED qnn_graph.cpp)
  endif()
  target_include_directories(${bridge} PRIVATE ${QNN_INCLUDE})
  target_compile_options(${bridge} PRIVATE -O2 -fvisibility=hidden -Wall)
  target_link_libraries(${bridge} log dl)
  target_link_options(${bridge} PRIVATE "-Wl,-z,max-page-size=16384")
endforeach()
