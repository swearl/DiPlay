package com.shilapi.xcertplay.media

/**
 * 车机能否为 CarPlay 麦克风上行提供 Opus 编码。
 *
 * 精简移植：API 19 无平台 audio/opus 组件（原平台探测与 Concentus 软编探测已删），
 * 能力来自 native libopus（libdiplay_opus.so，源码由 scripts/fetch_libopus.py 拉取）；
 * so 缺失时返回 false，麦克风与语音流按 PCM-only 协商。探测不改音频模式、不打开麦克风。
 */
object OpusEncoderSupport {
    fun isAvailable(): Boolean = NativeOpusCodec.available
}
