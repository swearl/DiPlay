package com.shilapi.xcertplay.media

import java.io.Closeable

/**
 * native libopus 绑定（libdiplay_opus.so，opus-1.3.1 定点编译）。
 *
 * API 19 无平台 audio/opus 编解码组件，CarPlay 的语音/电话流统一走本库软编软解；
 * 源码由 [scripts/fetch_libopus.py] 拉取（不入库），编译配置见 jni/Android.mk。
 * so 缺失（未运行拉取脚本等）时 [available] 为 false，协商按 PCM-only 降级，不崩溃。
 */
object NativeOpusCodec {
    /** opus_defines.h 的 OPUS_APPLICATION_VOIP。 */
    const val APPLICATION_VOIP = 2048

    /** 加载 libdiplay_opus.so 是否成功；对象首次访问时探测一次。 */
    val available: Boolean = try {
        System.loadLibrary("diplay_opus")
        true
    } catch (_: Throwable) {
        false
    }

    /** 解码器：CarPlay 下行 opus 流（48 kHz mono）。 */
    class Decoder(sampleRate: Int, private val channels: Int) : Closeable {
        // opus 最大帧长 120 ms，按采样率折算输出缓冲上限
        private val maxFrameBytes = sampleRate * 2 * channels * 120 / 1000
        private var handle: Long = if (available) nativeNewDecoder(sampleRate, channels) else 0L
        private val outBuffer = ByteArray(if (handle != 0L) maxFrameBytes else 0)

        /** 句柄是否创建成功。 */
        val isReady: Boolean
            get() = handle != 0L

        /**
         * 解码一个完整 opus 包，返回 16-bit LE PCM；句柄无效或解码失败返回 null。
         */
        fun decode(packet: ByteArray, offset: Int, length: Int): ByteArray? {
            val current = handle
            if (current == 0L) return null
            val bytes = nativeDecode(current, packet, offset, length, channels, outBuffer)
            if (bytes < 0) return null
            return outBuffer.copyOf(bytes)
        }

        override fun close() {
            val current = handle
            if (current != 0L) {
                handle = 0L
                nativeFreeDecoder(current)
            }
        }
    }

    /** 编码器：麦克风上行（48 kHz mono，20 ms 帧）。 */
    class Encoder(sampleRate: Int, private val channels: Int, application: Int, bitrate: Int) : Closeable {
        // 20 ms VOIP 帧的码率上限远小于 4 KB，留足余量
        private var handle: Long = if (available) nativeNewEncoder(sampleRate, channels, application, bitrate) else 0L
        private val outBuffer = ByteArray(4 * 1024)

        /** 句柄是否创建成功。 */
        val isReady: Boolean
            get() = handle != 0L

        /**
         * 编码一帧 16-bit LE PCM，返回原始 opus 包；句柄无效或编码失败返回 null。
         */
        fun encode(pcm: ByteArray, offset: Int, length: Int): ByteArray? {
            val current = handle
            if (current == 0L) return null
            val bytes = nativeEncode(current, pcm, offset, length, channels, outBuffer)
            if (bytes < 0) return null
            return outBuffer.copyOf(bytes)
        }

        override fun close() {
            val current = handle
            if (current != 0L) {
                handle = 0L
                nativeFreeEncoder(current)
            }
        }
    }

    private external fun nativeNewDecoder(sampleRate: Int, channels: Int): Long

    /** 返回写入 out 的 PCM 字节数；失败返回负的 opus 错误码。声道数由调用方传入。 */
    private external fun nativeDecode(
        handle: Long,
        packet: ByteArray,
        offset: Int,
        length: Int,
        channels: Int,
        out: ByteArray,
    ): Int

    private external fun nativeFreeDecoder(handle: Long)

    private external fun nativeNewEncoder(sampleRate: Int, channels: Int, application: Int, bitrate: Int): Long

    /** 返回 opus 包字节数；失败返回负的 opus 错误码。声道数由调用方传入。 */
    private external fun nativeEncode(
        handle: Long,
        pcm: ByteArray,
        offset: Int,
        length: Int,
        channels: Int,
        out: ByteArray,
    ): Int

    private external fun nativeFreeEncoder(handle: Long)
}
