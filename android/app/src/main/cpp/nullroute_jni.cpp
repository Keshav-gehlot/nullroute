#include <jni.h>
#include <limits>
#include <string>
#include <vector>

#include "nullroute_core.hpp"

extern "C" {

JNIEXPORT jstring JNICALL
Java_io_github_keshavgehlot_nullroute_ndk_NullRouteNative_nativeVersion(
    JNIEnv* env, jobject /* thiz */) {
    return env->NewStringUTF("nullroute-ndk-cpp20/1.0");
}

JNIEXPORT jint JNICALL
Java_io_github_keshavgehlot_nullroute_ndk_NullRouteNative_nativeChecksum(
    JNIEnv* env, jobject /* thiz */,
    jbyteArray data, jint off, jint len, jlong initial) {
    if (!data || off < 0 || len < 0) return 0;
    jsize total = env->GetArrayLength(data);
    if (static_cast<jlong>(off) + static_cast<jlong>(len) > total) return 0;
    jbyte* ptr = env->GetByteArrayElements(data, nullptr);
    if (!ptr) return 0;
    int result = nullroute::rfc1071_checksum(
        reinterpret_cast<const uint8_t*>(ptr),
        static_cast<size_t>(total),
        static_cast<size_t>(off),
        static_cast<size_t>(len),
        static_cast<uint64_t>(initial));
    env->ReleaseByteArrayElements(data, ptr, JNI_ABORT);
    return result;
}

// Returns "NEED", "NONE", or "FOUND:<ech 0|1>:<rawHost>"
JNIEXPORT jstring JNICALL
Java_io_github_keshavgehlot_nullroute_ndk_NullRouteNative_nativeParseTlsSni(
    JNIEnv* env, jobject /* thiz */, jbyteArray data, jint len) {
    if (!data || len < 0) return env->NewStringUTF("NEED");
    jsize total = env->GetArrayLength(data);
    size_t use_len = static_cast<size_t>(len < total ? len : total);
    jbyte* ptr = env->GetByteArrayElements(data, nullptr);
    if (!ptr) return env->NewStringUTF("NONE");
    nullroute::SniResult res = nullroute::tls_parse_sni(
        reinterpret_cast<const uint8_t*>(ptr), use_len);
    env->ReleaseByteArrayElements(data, ptr, JNI_ABORT);

    if (res.status == nullroute::SniStatus::NeedMore) {
        return env->NewStringUTF("NEED");
    }
    if (res.status == nullroute::SniStatus::None) {
        return env->NewStringUTF("NONE");
    }
    std::string encoded = res.ech ? "FOUND:1:" : "FOUND:0:";
    encoded += res.host;
    return env->NewStringUTF(encoded.c_str());
}

JNIEXPORT jdouble JNICALL
Java_io_github_keshavgehlot_nullroute_ndk_NullRouteNative_nativeDgaScore(
    JNIEnv* env, jobject /* thiz */,
    jstring alphabet_j, jdoubleArray flat_table_j, jstring label_j) {
    if (!alphabet_j || !flat_table_j || !label_j) return std::numeric_limits<double>::quiet_NaN();
    const char* alpha = env->GetStringUTFChars(alphabet_j, nullptr);
    jsize alpha_len = env->GetStringUTFLength(alphabet_j);
    const char* label = env->GetStringUTFChars(label_j, nullptr);
    jsize label_len = env->GetStringUTFLength(label_j);
    jsize table_len = env->GetArrayLength(flat_table_j);
    jdouble* table = env->GetDoubleArrayElements(flat_table_j, nullptr);

    double score = 0.0;
    bool ok = alpha && label && table &&
              nullroute::dga_score(alpha, static_cast<size_t>(alpha_len),
                                   table, static_cast<size_t>(table_len),
                                   label, static_cast<size_t>(label_len),
                                   &score);

    if (table) env->ReleaseDoubleArrayElements(flat_table_j, table, JNI_ABORT);
    if (label) env->ReleaseStringUTFChars(label_j, label);
    if (alpha) env->ReleaseStringUTFChars(alphabet_j, alpha);
    return ok ? score : std::numeric_limits<double>::quiet_NaN();
}

JNIEXPORT jintArray JNICALL
Java_io_github_keshavgehlot_nullroute_ndk_NullRouteNative_nativeDecodePrefixSet(
    JNIEnv* env, jobject /* thiz */, jbyteArray blob) {
    if (!blob) return nullptr;
    jsize len = env->GetArrayLength(blob);
    jbyte* ptr = env->GetByteArrayElements(blob, nullptr);
    if (!ptr) return nullptr;
    std::vector<int32_t> sorted;
    bool ok = nullroute::prefix_set_decode(
        reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len), &sorted);
    env->ReleaseByteArrayElements(blob, ptr, JNI_ABORT);
    if (!ok) return nullptr;
    jintArray out = env->NewIntArray(static_cast<jsize>(sorted.size()));
    if (!out) return nullptr;
    if (!sorted.empty()) {
        env->SetIntArrayRegion(out, 0, static_cast<jsize>(sorted.size()), sorted.data());
    }
    return out;
}

JNIEXPORT jboolean JNICALL
Java_io_github_keshavgehlot_nullroute_ndk_NullRouteNative_nativePrefixSetContains(
    JNIEnv* env, jobject /* thiz */, jintArray sorted, jint prefix) {
    if (!sorted) return JNI_FALSE;
    jsize count = env->GetArrayLength(sorted);
    jint* ptr = static_cast<jint*>(env->GetPrimitiveArrayCritical(sorted, nullptr));
    if (!ptr) return JNI_FALSE;
    bool found = nullroute::prefix_set_contains(ptr, static_cast<size_t>(count), prefix);
    env->ReleasePrimitiveArrayCritical(sorted, ptr, JNI_ABORT);
    return found ? JNI_TRUE : JNI_FALSE;
}

}  // extern "C"
