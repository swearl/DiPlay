package com.shilapi.xcertplay.media

import java.io.Closeable

/** Encodes 20 ms chunks of 48 kHz mono PCM into raw Opus access units for the CarPlay microphone uplink. */
internal interface MicrophoneOpusEncoder : Closeable {
    /** Short implementation name for diagnostic reports. */
    val implementation: String

    val available: Boolean

    /** Encodes one 20 ms little-endian 16-bit PCM frame and returns the Opus access units it produced. */
    fun encode(pcm: ByteArray): List<ByteArray>
}

internal object MicrophoneOpusEncoders {
    /**
     * 精简移植：API 19 无平台 Opus 编码器（平台 MediaCodec 版与 Concentus 软编均已删除），
     * 统一使用 native libopus 软编（libdiplay_opus.so 缺失时返回 null，协商按 PCM-only 降级）。
     */
    fun create(bitrate: Int): MicrophoneOpusEncoder? {
        val encoder = NativeOpusEncoder(bitrate)
        if (encoder.available) return encoder
        encoder.close()
        return null
    }
}
