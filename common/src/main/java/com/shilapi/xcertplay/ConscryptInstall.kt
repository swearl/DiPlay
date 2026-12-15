package com.shilapi.xcertplay

import java.security.Security
import org.conscrypt.Conscrypt

/**
 * 把 Conscrypt（BoringSSL native）注册进 JCE Provider 注册表。
 *
 * Android 4.4 平台没有 ChaCha20-Poly1305 的 JCE 实现，视频帧解密
 * （[com.shilapi.xcertplay.airplay.AirPlayCrypto] 用 Cipher.getInstance
 * ("ChaCha20/Poly1305/NoPadding") 探测，ThreadLocal 缓存探测结果）会永久退回
 * BouncyCastle 纯 Java：每帧新建 cipher 对象与输出数组，CPU 与 GC 开销大。
 * 注册后查找自动命中 Conscrypt 的 BoringSSL native 实现，shared 模块零修改。
 *
 * 采用"末尾注册"（addProvider）：JCE 按注册顺序查找，平台各 Provider 都缺失
 * ChaCha20-Poly1305，末尾注册后只有这个缺失算法落到 Conscrypt；平台已有的算法
 * （TLS 等）不受影响，LockdownTlsEngineFactory 的 SSLContext.getInstance("TLS")
 * 仍走平台实现。详细评估见 work/inquiry/20261215-conscrypt-native-requirements.md。
 */
internal object ConscryptInstall {
    /** 幂等安装：已注册或创建失败（异常环境）时跳过，绝不影响启动流程。 */
    fun install() = runCatching {
        val provider = Conscrypt.newProvider()
        // Conscrypt 2.5.2 未在公共 API 暴露 PROVIDER_NAME 常量，用 Provider 实例的注册名判重
        if (Security.getProvider(provider.name) == null) Security.addProvider(provider)
    }
}
