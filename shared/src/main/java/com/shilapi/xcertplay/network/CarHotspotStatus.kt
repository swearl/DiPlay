package com.shilapi.xcertplay.network

import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * Reads whether the head unit's own Wi-Fi hotspot is on, for the "Car hotspot" link.
 *
 * The user can turn it on in car settings or opt into [CarHotspotTethering] after granting permission.
 */
object CarHotspotStatus {
    private const val ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
    private const val EXTRA_WIFI_AP_STATE = "wifi_state"
    private const val EXTRA_WIFI_AP_MODE = "wifi_ap_mode"

    // 兜底检测：应用 uid 对 /data/misc/wifi 无读权限，经 su 提权访问 hostapd 目录
    private val SU_PATHS = listOf("/system/xbin/su", "/system/bin/su", "/su/bin/su")
    private const val HOSTAPD_DIR = "/data/misc/wifi/hostapd"
    private const val HOSTAPD_IFACE_PREFIX = "wlan"
    private const val LOG_TAG = "DiPlay-Hotspot"

    /**
     * True/false from the Wi-Fi AP state, or null when the firmware hides it (then callers must
     * not block the connection). Interface flags are not used: BYD keeps wlan1 up with an address
     * while tethering is off.
     *
     * 精简移植：固件不上报 AP 状态（如 ADB 开启的 5G 热点）时，兜底用 root shell 检查
     * [HOSTAPD_DIR] 下是否存在 wlan 前缀接口项（hostapd 运行时生成，飞思卡尔为 wlan0 套接字），
     * 存在即视为热点已开启。
     */
    fun isEnabled(context: Context): Boolean? {
        val app = context.applicationContext
        val wifi = (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
        val reported = read(
            state = { wifi?.let { WifiManager::class.java.getMethod("getWifiApState").invoke(it) as? Int } },
            enabled = { wifi?.let { WifiManager::class.java.getMethod("isWifiApEnabled").invoke(it) as? Boolean } },
            sticky = { app.registerReceiver(null, IntentFilter(ACTION_WIFI_AP_STATE_CHANGED)) },
        )
        if (reported == true) return reported
        // 兜底正信号：hostapd 接口项存在才覆盖，不存在或探测失败时维持原结果
        if (hostapdConfigExists() == true) return true
        return reported
    }

    internal fun stateEnabled(state: Int?): Boolean? = state?.takeIf { it in 10..14 }?.let { it == 13 }

    internal fun read(state: () -> Int?, enabled: () -> Boolean?, sticky: () -> Intent?): Boolean? {
        stateEnabled(runCatching(state).getOrNull())?.let { return it }
        runCatching(enabled).getOrNull()?.let { return it }
        val intent = runCatching(sticky).getOrNull() ?: return null
        // Local-only AP state says nothing about the car's tethered hotspot, including on multi-AP firmware.
        if (intent.hasExtra(EXTRA_WIFI_AP_MODE) && intent.getIntExtra(EXTRA_WIFI_AP_MODE, -1) != 1) return null
        return stateEnabled(intent.getIntExtra(EXTRA_WIFI_AP_STATE, -1))
    }

    // 兜底探测缓存（1 秒 TTL）：250ms 轮询与 UI 调用共用，避免反复 fork su 子进程
    private val probe = AtomicReference<Pair<Long, Boolean?>?>()
    private val probeLock = Any()

    // 主线程 UI 的正信号记忆：探测确认开启后 15 秒内，主线程无需子进程也能读到 true，
    // 避免主页警告因 1 秒缓存过期反复出现；负信号不记忆（关闭状态必须实时）
    private const val POSITIVE_MEMORY_MILLIS = 15_000L
    private val positiveAt = AtomicReference<Long?>()

    /** true=hostapd 接口项存在；false=确认不存在；null=无法探测（无 su、超时或缓存过期）。
     *  主线程读取额外享受 15 秒正信号记忆，供主页热点警告显隐使用。 */
    internal fun hostapdConfigExists(): Boolean? {
        val su = SU_PATHS.firstOrNull { File(it).exists() } ?: return null
        fun cached() = probe.get()?.takeIf { SystemClock.elapsedRealtime() - it.first < 1_000 }
        // 主线程不 spawn 子进程（DiPlayActivity 等 UI 调用点）：先读 1 秒新鲜缓存，
        // 再退回 15 秒内的正信号记忆，都没有才是 null
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cached()?.second?.let { return it }
            val at = positiveAt.get() ?: return null
            return if (SystemClock.elapsedRealtime() - at < POSITIVE_MEMORY_MILLIS) true else null
        }
        synchronized(probeLock) {
            cached()?.let { return it.second }
            val output = suShell(su, "ls $HOSTAPD_DIR")
            val result = output?.lineSequence()?.any { it.trim().startsWith(HOSTAPD_IFACE_PREFIX) }
            logProbe(result, output)
            if (result == true) positiveAt.set(SystemClock.elapsedRealtime())
            probe.set(SystemClock.elapsedRealtime() to result)
            return result
        }
    }

    // 探测结果变化时打印一次（仅在 probeLock 内访问）：su 不可用、被拒或目录布局不符都能直接从 logcat 看到
    private var lastProbeLog: String? = null
    private fun logProbe(result: Boolean?, output: String?) {
        val message = "car hotspot: su probe hostapd=$result dir=${output?.take(120) ?: "unavailable"}"
        if (message != lastProbeLog) {
            lastProbeLog = message
            Log.i(LOG_TAG, message)
        }
    }

    /** 经 su 执行命令并返回合并 stdout/stderr 的输出。API 19 没有 waitFor(timeout)：
     *  读流放在独立线程限时 join，超时则 destroy su，防止授权等待或管道未关闭导致调用线程挂起。 */
    private fun suShell(su: String, command: String, timeoutMillis: Long = 2_000): String? = try {
        val process = ProcessBuilder(su, "-c", command).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = Thread {
            try { process.inputStream.bufferedReader().forEachLine { output.appendLine(it) } }
            catch (_: Exception) { }
        }.apply { isDaemon = true; start() }
        reader.join(timeoutMillis)
        if (reader.isAlive) {
            // 读流未结束说明 su 未正常退出（如等待授权）才需要销毁。
            // 正常快速退出时不销毁：exitValue 与实际退出存在竞态，此时 destroy 会因进程已死
            // 触发内核 ESRCH，被框架当作 info 日志反复打印（kill failed: ESRCH）
            runCatching {
                try { process.exitValue() } catch (_: IllegalThreadStateException) { process.destroy() }
            }
            reader.join(500)
        }
        if (output.isBlank()) null else output.toString()
    } catch (_: Exception) {
        null
    }
}
