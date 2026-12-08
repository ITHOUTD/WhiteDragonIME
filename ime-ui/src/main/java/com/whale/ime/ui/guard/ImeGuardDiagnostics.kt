package com.whale.ime.ui.guard

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.text.DateFormat
import java.util.Date

@Serializable
internal enum class GuardEvent(val label: String) {
    IME_CREATED("输入法服务启动"),
    IME_DESTROYED("输入法服务正常销毁"),
    CONNECTION_UNAVAILABLE("输入会话开始时系统未提供连接"),
    MONITOR_STARTED("后台守护已启动"),
    MONITOR_STOPPED("后台守护已停止"),
    MONITOR_UNAVAILABLE("系统未能启动后台守护"),
    BOOT_UNAVAILABLE("系统未允许开机恢复守护"),
    DEFAULT_CHANGED("默认输入法已切离本应用，原因未知"),
    DEFAULT_RETURNED("本输入法已被选中"),
    RESUMED_OTHER_DEFAULT("守护恢复时本输入法未被选中"),
    LOCK_RESTORED("防抢占锁定已切回本输入法"),
    LOCK_UNAVAILABLE("防抢占锁定无法恢复，请检查 Shizuku 授权、输入法启用状态或系统限制"),
    LOCK_PAUSED("已暂停防抢占锁定"),
    LOCK_RATE_LIMIT("短时间内反复切换，已暂停防抢占锁定"),
    LOCK_RETRY_LATER("短时间内反复切换，防抢占锁定将在冷却后重试"),
}

@Serializable
internal data class GuardEventEntry(val timeMs: Long, val kind: GuardEvent)

internal enum class InputSessionEvent { SERVICE_CREATED, INPUT_STARTED, INPUT_FINISHED, WINDOW_SHOWN, WINDOW_HIDDEN, DESTROYED }

internal data class InputSessionStatus(
    val observed: Boolean = false,
    val serviceObserved: Boolean = false,
    val inputActive: Boolean? = null,
    val connectionPresent: Boolean? = null,
    val windowVisible: Boolean? = null,
) {
    val description: List<String>
        get() = if (!observed) listOf("尚无本次进程的输入法会话样本")
        else listOf(
            if (serviceObserved) "已观察到输入法服务" else "输入法服务已结束",
            when (inputActive) {
                true -> "系统已启动输入会话"
                false -> "当前无活动输入会话"
                null -> "输入会话尚未观测"
            },
            when (connectionPresent) {
                true -> "宿主输入连接已提供"
                false -> "宿主输入连接未提供"
                null -> "当前没有输入连接样本"
            },
            when (windowVisible) {
                true -> "输入法窗口已显示"
                false -> "输入法窗口已收起"
                null -> "输入法窗口尚未观测"
            },
        )
}

internal object ImeGuardLifecycle {
    private val state = MutableStateFlow(InputSessionStatus())
    val status = state.asStateFlow()

    fun clear() { state.value = InputSessionStatus() }

    fun observe(context: Context, event: InputSessionEvent, connection: () -> Boolean = { false }) {
        runCatching { observeEnabledSession(context, event, connection) }
    }

    private fun observeEnabledSession(context: Context, event: InputSessionEvent, connection: () -> Boolean) {
        if (!ImeGuard.standardEnabled(context)) return
        val before = state.value.copy(observed = true, serviceObserved = true)
        state.value = when (event) {
            InputSessionEvent.SERVICE_CREATED -> InputSessionStatus(observed = true, serviceObserved = true)
            InputSessionEvent.INPUT_STARTED -> before.copy(inputActive = true, connectionPresent = connection())
            InputSessionEvent.INPUT_FINISHED -> before.copy(inputActive = false, connectionPresent = null)
            InputSessionEvent.WINDOW_SHOWN -> before.copy(windowVisible = true,
                connectionPresent = if (before.inputActive == true) connection() else before.connectionPresent)
            InputSessionEvent.WINDOW_HIDDEN -> before.copy(windowVisible = false)
            InputSessionEvent.DESTROYED -> InputSessionStatus(observed = true, inputActive = false, windowVisible = false)
        }
        when (event) {
            InputSessionEvent.SERVICE_CREATED -> ImeGuard.appendEvent(context, GuardEvent.IME_CREATED)
            InputSessionEvent.DESTROYED -> ImeGuard.appendEvent(context, GuardEvent.IME_DESTROYED)
            InputSessionEvent.INPUT_STARTED -> {
                if (state.value.connectionPresent == false && before.connectionPresent != false) {
                    ImeGuard.appendEvent(context, GuardEvent.CONNECTION_UNAVAILABLE)
                }
            }
            else -> Unit
        }
    }
}

internal data class GuardExit(val timeMs: Long, val label: String)

internal fun readGuardExits(context: Context): List<GuardExit>? = runCatching {
    context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(context.packageName, 0, 8)
        .filter { it.processName == context.applicationInfo.processName }
        .map { GuardExit(it.timestamp, exitReason(it.reason)) }
}.getOrNull()

private fun exitReason(reason: Int): String = when (reason) {
    ApplicationExitInfo.REASON_CRASH -> "应用崩溃"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生代码崩溃"
    ApplicationExitInfo.REASON_ANR -> "应用无响应"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "系统内存回收"
    ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "用户或系统设置中停止"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "权限变更"
    ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "应用更新"
    else -> "系统原因代码 $reason"
}

internal fun guardTime(time: Long): String = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    .format(Date(time))

internal fun makeGuardReport(
    status: ImeGuardStatus,
    session: InputSessionStatus,
    monitor: String,
    exits: List<GuardExit>?,
    events: List<GuardEventEntry>,
): String = buildString {
    appendLine("IME Guard 本机诊断")
    appendLine("Android API ${Build.VERSION.SDK_INT}")
    appendLine("本输入法已启用：${status.ownEnabled?.let { if (it) "是" else "否" } ?: "未知"}")
    appendLine("当前默认输入法：${if (status.ownSelected) "本应用" else if (status.selected == null) "未知" else "其他"}")
    appendLine("已启用输入法数量：${status.enabledNames?.size ?: "未知"}")
    appendLine("后台监测：$monitor")
    appendLine("通知：${if (status.notificationsAllowed) "可用" else "受限"}")
    session.description.forEach { appendLine(it) }
    appendLine("近期进程退出")
    if (exits.isNullOrEmpty()) appendLine(if (exits == null) "系统未提供记录" else "无记录")
    exits?.forEach { appendLine("${guardTime(it.timeMs)} · ${it.label}") }
    appendLine("守护事件")
    events.takeLast(10).forEach { appendLine("${guardTime(it.timeMs)} · ${it.kind.label}") }
}.trimEnd()
