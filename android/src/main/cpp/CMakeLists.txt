cmake_minimum_required(VERSION 3.22)
project(wplug_quickjs LANGUAGES C)

add_library(wplug_quickjs SHARED
    wplug_jni.c
    quickjs-ng/quickjs.c
    quickjs-ng/dtoa.c
    quickjs-ng/libregexp.c
    quickjs-ng/libunicode.c
)
target_compile_features(wplug_quickjs PRIVATE c_std_11)
target_compile_definitions(wplug_quickjs PRIVATE _GNU_SOURCE QUICKJS_NG_BUILD)
target_include_directories(wplug_quickjs PRIVATE quickjs-ng)
set_target_properties(wplug_quickjs PROPERTIES C_VISIBILITY_PRESET hidden)
target_link_libraries(wplug_quickjs PRIVATE m)
target_link_options(wplug_quickjs PRIVATE "-Wl,-z,max-page-size=16384")
