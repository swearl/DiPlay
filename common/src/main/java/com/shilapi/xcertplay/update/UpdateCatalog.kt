package com.shilapi.xcertplay.update

import java.net.URI
import org.json.JSONObject

/** The published release that a newer build can be downloaded from. */
internal data class UpdateRelease(
    val tagName: String,
    val apkName: String,
    val apkUrl: String,
    val checksumsUrl: String,
)

internal object UpdateCatalog {
    // 校验文件与 APK 同名，后缀 .sha256（如 DiPlay-0.2.22-20-release.apk.sha256）
    private const val CHECKSUMS_SUFFIX = ".sha256"
    private const val DOWNLOAD_HOST = "github.com"
    // 资产下载地址必须落在发布仓库的 releases/download/{tag}/ 目录内
    private const val DOWNLOAD_PATH_PREFIX = "/swearl/DiPlay/releases/download/"
    // The name becomes a file in the cache folder, so it can hold no path.
    private val APK_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]*\\.apk")
    // releases/latest JSON 的 tag 必须是 v{major}.{minor}.{patch}(-{versionCode}) 形态
    private val TAG = Regex("v\\d+\\.\\d+\\.\\d+(?:-\\d+)?")

    /** 校验文件名规则：APK 文件名后加 .sha256 */
    internal fun checksumsName(apkName: String) = "$apkName$CHECKSUMS_SUFFIX"

    /**
     * 解析 releases/latest JSON 端点：APK 需与同名 .sha256 校验文件成对出现，
     * 多个 APK 时取第一个成对的；格式非法或缺任一返回 null（视为无可用发布）。
     */
    internal fun parseLatestRelease(json: String): UpdateRelease? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val tag = root.optString("tag_name").takeIf { TAG.matches(it) } ?: return null
        val assets = root.optJSONArray("assets") ?: return null
        val apks = LinkedHashSet<String>()
        val checksums = LinkedHashSet<String>()
        val urls = LinkedHashMap<String, String>()
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            // 只认校验通过的资产地址，避免 JSON 字段被篡改或格式异常时拼出不可信链接
            val url = asset.optString("browser_download_url")
                .takeIf { isAssetDownloadUrl(it, tag, name) } ?: continue
            urls[name] = url
            when {
                APK_NAME.matches(name) -> apks.add(name)
                name.endsWith(CHECKSUMS_SUFFIX, ignoreCase = true) ->
                    checksums.add(name.dropLast(CHECKSUMS_SUFFIX.length))
            }
        }
        for (apk in apks) {
            val checksumsName = checksumsName(apk)
            if (checksums.none { it.equals(checksumsName, ignoreCase = true) }) continue
            val apkUrl = urls[apk] ?: continue
            val checksumsUrl = urls[checksumsName] ?: continue
            return UpdateRelease(tag, apk, apkUrl, checksumsUrl)
        }
        return null
    }

    // 校验下载地址：https + github.com + 无 userinfo/port，且路径恰好为仓库 releases/download/{tag}/{文件名}
    private fun isAssetDownloadUrl(url: String, tag: String, fileName: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && uri.host.equals(DOWNLOAD_HOST, ignoreCase = true) &&
            uri.rawUserInfo == null && uri.port == -1 &&
            uri.rawPath.equals("$DOWNLOAD_PATH_PREFIX$tag/$fileName", ignoreCase = false)
    }
}
