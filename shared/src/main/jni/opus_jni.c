/*
 * native libopus JNI 封装（libdiplay_opus.so）。
 *
 * API 19 无平台 audio/opus 编解码组件，CarPlay 的语音/电话流统一由本库软编软解：
 *  - 下行：Kotlin 传入完整 opus 包，opus_decode 输出 16-bit PCM（本机字节序，ARM 上即 LE）
 *  - 上行：Kotlin 传入 16-bit PCM 帧，opus_encode 输出原始 opus 包
 * 源码由 scripts/fetch_libopus.py 拉取到 libopus/，编译配置见 Android.mk。
 */
#include <jni.h>
#include <opus.h>
#include <android/log.h>
#include <stdint.h>

#define LOG_TAG "xcertplay-opus"
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

/*
 * 创建解码器；失败返回 0。
 */
JNIEXPORT jlong JNICALL
Java_com_shilapi_xcertplay_media_NativeOpusCodec_nativeNewDecoder(
    JNIEnv *env, jobject type, jint sample_rate, jint channels)
{
    (void)env;
    (void)type;
    int error = OPUS_OK;
    OpusDecoder *decoder = opus_decoder_create((opus_int32)sample_rate, (int)channels, &error);
    if (error != OPUS_OK || decoder == NULL) {
        LOGW("opus_decoder_create failed rate=%d channels=%d error=%d", sample_rate, channels, error);
        return 0;
    }
    return (jlong)(intptr_t)decoder;
}

/*
 * 解码一个完整 opus 包：packet[offset, offset+length) → out。
 * channels 由 Kotlin 侧传入（opus-1.3.1 无 opus_decoder_get_nb_channels）。
 * 返回写入 out 的 PCM 字节数；失败返回负的 opus 错误码。
 */
JNIEXPORT jint JNICALL
Java_com_shilapi_xcertplay_media_NativeOpusCodec_nativeDecode(
    JNIEnv *env, jobject type, jlong handle, jbyteArray packet, jint offset, jint length,
    jint channels, jbyteArray out)
{
    (void)type;
    OpusDecoder *decoder = (OpusDecoder *)(intptr_t)handle;
    if (decoder == NULL || channels < 1) {
        return -1;
    }
    jbyte *packet_buf = (*env)->GetByteArrayElements(env, packet, NULL);
    if (packet_buf == NULL) {
        return -1;
    }
    jsize out_capacity = (*env)->GetArrayLength(env, out);
    jbyte *out_buf = (*env)->GetByteArrayElements(env, out, NULL);
    if (out_buf == NULL) {
        (*env)->ReleaseByteArrayElements(env, packet, packet_buf, JNI_ABORT);
        return -1;
    }
    /* 每样本 2 字节：按 out 容量折算最大帧长（样本/声道） */
    int frame_size = out_capacity / (2 * channels);
    int samples = opus_decode(
        decoder,
        (const unsigned char *)(packet_buf + offset),
        (opus_int32)length,
        (opus_int16 *)out_buf,
        frame_size,
        0 /* 无 FEC */);
    (*env)->ReleaseByteArrayElements(env, packet, packet_buf, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, out, out_buf, 0);
    if (samples < 0) {
        LOGW("opus_decode failed bytes=%d error=%d", length, samples);
        return samples;
    }
    return (jint)(samples * 2 * channels);
}

JNIEXPORT void JNICALL
Java_com_shilapi_xcertplay_media_NativeOpusCodec_nativeFreeDecoder(JNIEnv *env, jobject type, jlong handle)
{
    (void)env;
    (void)type;
    OpusDecoder *decoder = (OpusDecoder *)(intptr_t)handle;
    if (decoder != NULL) {
        opus_decoder_destroy(decoder);
    }
}

/*
 * 创建编码器（application 取 opus_defines.h 的 OPUS_APPLICATION_* 值）；失败返回 0。
 */
JNIEXPORT jlong JNICALL
Java_com_shilapi_xcertplay_media_NativeOpusCodec_nativeNewEncoder(
    JNIEnv *env, jobject type, jint sample_rate, jint channels, jint application, jint bitrate)
{
    (void)env;
    (void)type;
    int error = OPUS_OK;
    OpusEncoder *encoder = opus_encoder_create((opus_int32)sample_rate, (int)channels, (int)application, &error);
    if (error != OPUS_OK || encoder == NULL) {
        LOGW("opus_encoder_create failed rate=%d channels=%d error=%d", sample_rate, channels, error);
        return 0;
    }
    if (opus_encoder_ctl(encoder, OPUS_SET_BITRATE((opus_int32)bitrate)) != OPUS_OK) {
        LOGW("OPUS_SET_BITRATE failed bitrate=%d", bitrate);
        opus_encoder_destroy(encoder);
        return 0;
    }
    return (jlong)(intptr_t)encoder;
}

/*
 * 编码一帧 16-bit PCM：pcm[offset, offset+length) → out。
 * channels 由 Kotlin 侧传入（opus-1.3.1 无 opus_encoder_get_nb_channels）。
 * 返回 opus 包字节数；失败返回负的 opus 错误码。
 */
JNIEXPORT jint JNICALL
Java_com_shilapi_xcertplay_media_NativeOpusCodec_nativeEncode(
    JNIEnv *env, jobject type, jlong handle, jbyteArray pcm, jint offset, jint length,
    jint channels, jbyteArray out)
{
    (void)type;
    OpusEncoder *encoder = (OpusEncoder *)(intptr_t)handle;
    if (encoder == NULL || channels < 1) {
        return -1;
    }
    jbyte *pcm_buf = (*env)->GetByteArrayElements(env, pcm, NULL);
    if (pcm_buf == NULL) {
        return -1;
    }
    jsize out_capacity = (*env)->GetArrayLength(env, out);
    jbyte *out_buf = (*env)->GetByteArrayElements(env, out, NULL);
    if (out_buf == NULL) {
        (*env)->ReleaseByteArrayElements(env, pcm, pcm_buf, JNI_ABORT);
        return -1;
    }
    int frame_size = length / (2 * channels);
    int bytes = opus_encode(
        encoder,
        (const opus_int16 *)(pcm_buf + offset),
        frame_size,
        (unsigned char *)out_buf,
        (opus_int32)out_capacity);
    (*env)->ReleaseByteArrayElements(env, pcm, pcm_buf, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, out, out_buf, 0);
    if (bytes < 0) {
        LOGW("opus_encode failed frameSize=%d error=%d", frame_size, bytes);
        return bytes;
    }
    return (jint)bytes;
}

JNIEXPORT void JNICALL
Java_com_shilapi_xcertplay_media_NativeOpusCodec_nativeFreeEncoder(JNIEnv *env, jobject type, jlong handle)
{
    (void)env;
    (void)type;
    OpusEncoder *encoder = (OpusEncoder *)(intptr_t)handle;
    if (encoder != NULL) {
        opus_encoder_destroy(encoder);
    }
}
