package com.shilapi.xcertplay.dueros

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.baidu.che.codriver.ICoDriverService

/**
 * DuerOS（com.baidu.che.codriver）语音释放器。
 *
 * CarPlay 连接成功时向 DuerOS 发送 asr.tool/disable_asr 释放语音（关唤醒词 + 关 ASR 引擎 + 结束当前对话），
 * 断开时发送 enable_asr 恢复。命令通道为 AIDL 接口 com.baidu.che.codriver.ICoDriverService，
 * 分析依据见 work/docs/202612152103-DuerOS_Auto_config.tool调用分析与语音释放方案.md。
 *
 * 服务绑定为异步操作：连接事件先于绑定完成到达时，把期望状态记入 [asrDisableRequested]，
 * 由 onServiceConnected 补发对应命令，避免竞态丢命令。
 * 所有绑定/发送失败只记录日志，不影响 CarPlay 主流程。
 */
class CoDriverVoiceReleaser(context: Context, private val debugLog: (String) -> Unit) {

    private val appContext = context.applicationContext

    @Volatile
    private var service: ICoDriverService? = null

    @Volatile
    private var bound = false

    /** 期望状态：true 表示 CarPlay 正在占用语音（应 disable_asr），false 表示应 enable_asr。 */
    @Volatile
    private var asrDisableRequested = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = ICoDriverService.Stub.asInterface(binder)
            debugLog("CoDriver service connected")
            // 补发绑定期间挂起的期望状态，保证最终一致
            if (asrDisableRequested) {
                sendAsrCommand("disable_asr")
            } else {
                sendAsrCommand("enable_asr")
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            // DuerOS 进程退出；绑定关系仍在，服务重启后会再次回调 onServiceConnected 并按期望态补发
            service = null
            debugLog("CoDriver service disconnected")
        }
    }

    /** CarPlay 连接成功：请求释放 DuerOS 语音。 */
    fun onCarPlayConnected() {
        asrDisableRequested = true
        if (service != null) {
            sendAsrCommand("disable_asr")
        } else {
            ensureBound()
        }
    }

    /** CarPlay 断开：请求恢复 DuerOS 语音。 */
    fun onCarPlayDisconnected() {
        asrDisableRequested = false
        if (service != null) {
            sendAsrCommand("enable_asr")
        } else {
            // 尚未绑定成功：连接完成后由 onServiceConnected 按期望态补发
            ensureBound()
        }
    }

    /** 控制器关闭：兜底恢复 DuerOS 语音并解除绑定。 */
    fun release() {
        if (asrDisableRequested && service != null) {
            asrDisableRequested = false
            sendAsrCommand("enable_asr")
        }
        if (bound) {
            bound = false
            try {
                appContext.unbindService(connection)
            } catch (_: Exception) {
                // 服务可能已经解绑
            }
        }
        service = null
    }

    /** 首次使用时绑定 DuerOS 的 CoDriverService；失败（未安装/被禁用）仅记录日志。 */
    private fun ensureBound() {
        if (bound) return
        bound = true
        val intent = Intent(ACTION_START_SERVICE).setPackage(PACKAGE_CODRIVER)
        val ok = try {
            appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (t: Throwable) {
            debugLog("CoDriver bindService exception: ${t.javaClass.simpleName}")
            false
        }
        if (!ok) {
            bound = false
            debugLog("CoDriver service bind failed (DuerOS missing or disabled?)")
        }
    }

    /** 发送 asr.tool 命令；任何失败只记录日志，不影响 CarPlay 流程。 */
    private fun sendAsrCommand(param: String) {
        val svc = service ?: return
        try {
            svc.sendCommand(appContext.packageName, CMD_ASR_TOOL, param, null)
            debugLog("CoDriver asr.$param sent")
        } catch (t: Throwable) {
            debugLog("CoDriver asr.$param failed: ${t.javaClass.simpleName}")
        }
    }

    companion object {
        /** DuerOS 服务 action 与包名（AndroidManifest 中 exported=true）。 */
        private const val ACTION_START_SERVICE = "com.baidu.che.codriver.StartService"
        private const val PACKAGE_CODRIVER = "com.baidu.che.codriver"
        private const val CMD_ASR_TOOL = "asr.tool"
    }
}
