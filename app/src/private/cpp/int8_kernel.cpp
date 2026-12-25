// Dot products of int8 rows for the on-device translator; the same contract as Int8Kernel.multiply.
#include <jni.h>
#include <cstdint>
#if defined(__ARM_NEON)
#include <arm_neon.h>
#endif

namespace {

int32_t dot(const int8_t* a, const int8_t* b, int length) {
    int k = 0;
    int32_t sum = 0;
#if defined(__ARM_NEON)
    int32x4_t total = vdupq_n_s32(0);
    for (; k + 16 <= length; k += 16) {
        const int8x16_t x = vld1q_s8(a + k);
        const int8x16_t y = vld1q_s8(b + k);
        // Values stay within -127..127, so two products fit into 16 bits.
        int16x8_t pair = vmull_s8(vget_low_s8(x), vget_low_s8(y));
        pair = vmlal_s8(pair, vget_high_s8(x), vget_high_s8(y));
        total = vpadalq_s16(total, pair);
    }
    int32_t lanes[4];
    vst1q_s32(lanes, total);
    sum = lanes[0] + lanes[1] + lanes[2] + lanes[3];
#endif
    for (; k < length; ++k) sum += static_cast<int32_t>(a[k]) * b[k];
    return sum;
}

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_lirix_app_translations_NativeInt8Kernel_multiply(JNIEnv* env, jobject, jbyteArray a, jint aRows, jbyteArray b, jint bFrom, jint bRows,
                                                          jint columns, jintArray out) {
    if (static_cast<int64_t>(aRows) * columns > env->GetArrayLength(a) || bFrom + static_cast<int64_t>(bRows) * columns > env->GetArrayLength(b) ||
        static_cast<int64_t>(aRows) * bRows > env->GetArrayLength(out) || aRows < 0 || bFrom < 0 || bRows < 0 || columns < 0) {
        env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), "Matrix does not fit its array");
        return;
    }
    auto* left = static_cast<int8_t*>(env->GetPrimitiveArrayCritical(a, nullptr));
    auto* right = static_cast<int8_t*>(env->GetPrimitiveArrayCritical(b, nullptr));
    auto* result = static_cast<int32_t*>(env->GetPrimitiveArrayCritical(out, nullptr));
    if (left != nullptr && right != nullptr && result != nullptr) {
        for (int i = 0; i < aRows; ++i)
            for (int j = 0; j < bRows; ++j)
                result[static_cast<int64_t>(i) * bRows + j] = dot(left + static_cast<int64_t>(i) * columns, right + bFrom + static_cast<int64_t>(j) * columns, columns);
    }
    if (result != nullptr) env->ReleasePrimitiveArrayCritical(out, result, 0);
    if (right != nullptr) env->ReleasePrimitiveArrayCritical(b, right, JNI_ABORT);
    if (left != nullptr) env->ReleasePrimitiveArrayCritical(a, left, JNI_ABORT);
}
