package com.shilapi.xcertplay.media

import android.util.Log

/**
 * native libopus 麦克风上行编码器（精简移植：替代原 Concentus 纯 Java 软编）。
 *
 * 编码 20 ms 48 kHz mono PCM 帧为原始 opus 包；native 库缺失时 [available] 为 false，
 * 由 [MicrophoneOpusEncoders] 回落到 null（协商按 PCM-only）。
 */
internal class NativeOpusEncoder(
    private val bitrate: Int,
    private val onError: (String, Throwable) -> Unit = { message, _ -> Log.w(TAG, message) },
) : MicrophoneOpusEncoder {
    override val implementation: String = "native"

    private val encoder = NativeOpusCodec.Encoder(
        sampleRate = SAMPLE_RATE,
        channels = CHANNELS,
        application = NativeOpusCodec.APPLICATION_VOIP,
        bitrate = bitrate,
    )

    override val available: Boolean
        get() = encoder.isReady

    override fun encode(pcm: ByteArray): List<ByteArray> {
        if (pcm.size != FRAME_BYTES) {
            onError("opus encode frame size unexpected bytes=${pcm.size} expected=$FRAME_BYTES", IllegalStateException("frame size"))
            return emptyList()
        }
        val packet = encoder.encode(pcm, 0, pcm.size)
        if (packet == null) {
            onError("opus encode failed bitrate=$bitrate", IllegalStateException("encode failed"))
            return emptyList()
        }
        return listOf(packet)
    }

    override fun close() {
        encoder.close()
    }

    companion object {
        private const val TAG = "xcertplay-usb"
        const val SAMPLE_RATE = 48_000
        const val CHANNELS = 1

        /** 20 ms @ 48 kHz mono 16-bit PCM 的字节数。 */
        const val FRAME_BYTES = SAMPLE_RATE / 1000 * 20 * 2 * CHANNELS
    }
}
