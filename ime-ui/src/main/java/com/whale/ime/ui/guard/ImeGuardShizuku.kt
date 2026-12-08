package com.whale.ime.ui.guard

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import com.whale.ime.ui.guard.adb.ThirdPartyAdb
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider

class ImeGuardShizukuProvider : ShizukuProvider() {
    override fun onCreate(): Boolean {
        disableAutomaticSuiInitialization()
        return super.onCreate()
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != ThirdPartyAdb.REGISTER) return super.call(method, arg, extras)
        if (Binder.getCallingUid() != ThirdPartyAdb.SHELL_UID) {
            throw SecurityException("ADB authorization registration requires the local shell")
        }
        return ThirdPartyAdb.register(arg, extras?.getBinder(ThirdPartyAdb.CONTROL))
    }
}

internal enum class ShizukuStatus(val label: String) {
    DISCONNECTED("未收到 Shizuku 服务连接"),
    UNSUPPORTED("Shizuku 接口版本过旧"),
    NOT_GRANTED("已连接，当前应用未授权"),
    ADB("已授权，Shizuku 由 ADB 启动"),
    ROOT("已授权，Shizuku 由 Root 启动"),
    GRANTED("已授权"),
}

internal object ImeGuardShizuku {
    fun status(): ShizukuStatus = runCatching {
        when {
            !Shizuku.pingBinder() -> ShizukuStatus.DISCONNECTED
            Shizuku.isPreV11() -> ShizukuStatus.UNSUPPORTED
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuStatus.NOT_GRANTED
            else -> when (Shizuku.getUid()) {
                2000 -> ShizukuStatus.ADB
                0 -> ShizukuStatus.ROOT
                else -> ShizukuStatus.GRANTED
            }
        }
    }.getOrDefault(ShizukuStatus.DISCONNECTED)

    fun canRestore(): Boolean = runCatching {
        val status = status()
        (status == ShizukuStatus.ADB || status == ShizukuStatus.ROOT) && Shizuku.getVersion() >= 13
    }.getOrDefault(false)

    suspend fun restore(context: Context, authorizeOperation: () -> Boolean?): Boolean {
        if (!canRestore()) return false
        val connected = CompletableDeferred<IImeGuardControl>()
        val args = Shizuku.UserServiceArgs(ComponentName(context, ImeGuardShellService::class.java))
            .tag("ime-guard-${Process.myUid()}")
            .processNameSuffix("ime_guard")
            .daemon(false)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                connected.complete(IImeGuardControl.Stub.asInterface(binder))
            }
            override fun onServiceDisconnected(name: ComponentName) {
                connected.completeExceptionally(IllegalStateException("Shizuku 已断开"))
            }
        }
        return try {
            Shizuku.bindUserService(args, connection)
            val control = withTimeout(5_000) { connected.await() }
            val enable = authorizeOperation() ?: return false
            withContext(Dispatchers.IO) { control.restoreOwnIme(enable) }
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }
}
