#include <jni.h>
#include <string>
#include "init.h"
#include "satdump_vars.h"

extern "C" JNIEXPORT jstring JNICALL
Java_cn_mlcia_archsdr_satellite_SatDumpBridge_nativeVersion(JNIEnv *env, jclass) {
    std::string value = std::string("ARCH-SDR Satellite / core ") + SATDUMP_VERSION + " / " + satdump::RESPATH;
    return env->NewStringUTF(value.c_str());
}
