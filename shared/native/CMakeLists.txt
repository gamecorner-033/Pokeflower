# The emulator core for iOS: pk_api (mGBA + the portable pk_*.c), pk_ra (rcheevos), and pk_nds (melonDS interpreter +
# the portable pk_nds*.cpp) built for one iOS slice. build_ios_core.sh runs it for the iPhone/iPad and the simulator and
# packs the result for Kotlin (cinterop) and Xcode (PkCore.xcframework).
cmake_minimum_required(VERSION 3.22.1)
project(pk_core_ios C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(IOS AND CMAKE_OSX_DEPLOYMENT_TARGET VERSION_LESS 13.0)
    include_directories("${CMAKE_CURRENT_SOURCE_DIR}/ios12_fs")
endif()
set(PK_NDS_ENABLE_JIT OFF)
option(PK_NDS_GL "Enable ANGLE OpenGL ES renderer" ON)
option(PK_NDS_MULTI_CORE "Enable DSperate + melonDS multi-core dispatch" OFF)
include("${CMAKE_CURRENT_SOURCE_DIR}/../src/commonMain/cpp/pk_api.cmake")
include("${CMAKE_CURRENT_SOURCE_DIR}/../src/commonMain/cpp/pk_ra.cmake")
include("${CMAKE_CURRENT_SOURCE_DIR}/../src/commonMain/cpp/pk_nds.cmake")
if(PK_NDS_MULTI_CORE)
    include("${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp/nds/dsperate.cmake")
    target_sources(pk_nds PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp/nds/pk_nds_dsp.cpp"
        "${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp/nds/pk_nds_dsp_wide.cpp"
        "${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp/nds/pk_nds_dsp_smooth.cpp"
        "${CMAKE_CURRENT_SOURCE_DIR}/pk_nds_bnd_stub.cpp")
    target_include_directories(pk_nds PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp/nds")
    target_link_libraries(pk_nds PUBLIC dsperate_core)
endif()
