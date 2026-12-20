#include "launcher_safety.h"
#include <jni.h>

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_suzukinatsume_monoiconglass_safety_LauncherSafetyNative_nativeBegin(JNIEnv*, jobject) {
    return monoicon::safety::Begin() ? JNI_TRUE : JNI_FALSE;
}
