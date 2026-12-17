package com.shilapi.xcertplay.update

import java.net.URL
import java.net.URLConnection

internal object UpdateReleaseLookup {
    fun latest(
        installedVersion: String,
        userAgent: String,
        // 默认必须委托 UpdateClient 的新 TLS 栈（内置 Conscrypt + OkUrlFactory），
        // 不能用系统 it.openConnection()——Android 4.4 系统栈缺 AEAD 套件必握手失败
        openConnection: (URL) -> URLConnection = { UpdateClient.open(it) },
    ): UpdateRelease? {
        // 镜像优先抓 releases/latest JSON 端点（Android 4.4 无法直连 GitHub，镜像回退直连）；
        // 一次请求同时取得 tag 与资产列表，取代旧的 latest 页 + expanded_assets 页两步解析
        val json = UpdateClient.fetchTextMirrored(
            UpdateClient.LATEST_RELEASE_API_URL,
            UpdateClient.GITHUB_JSON_ACCEPT,
            userAgent,
            openConnection,
        )
        val release = UpdateCatalog.parseLatestRelease(json) ?: return null
        return release.takeIf { UpdateVersion.isNewer(it.tagName, installedVersion) }
    }
}
