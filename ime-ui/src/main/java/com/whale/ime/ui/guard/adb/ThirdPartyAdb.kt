package com.whale.ime.ui.guard.adb

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

internal object ThirdPartyAdb {
    const val SHELL_UID = 2000
    const val PER_USER_RANGE = 100_000
    const val SHELL_LAUNCHED = "XBL_AUTH_LAUNCHED"
    const val SHELL_EXITED = "XBL_AUTH_EXITED"
    const val REGISTER = "xblRegisterAuthorization"
    const val CONTROL = "control"
    const val LIFETIME = "lifetime"
    const val DESCRIPTOR = "com.whale.ime.adb.Authorization"
    const val LIST = IBinder.FIRST_CALL_TRANSACTION
    const val DECIDE = LIST + 1
    const val STOP = LIST + 2
    const val DISCOVER = LIST + 3
    const val PENDING = 0
    const val ALLOWED = 1
    const val DENIED = 2
    const val REVOKE = 3
    const val AVAILABLE = 4

    data class App(val packageName: String, val label: String, val requestId: Long, val decision: Int)

    private val lifetime by lazy { Binder() }
    private val running = MutableStateFlow(false)
    val state = running.asStateFlow()
    @Volatile private var control: IBinder? = null
    private var challenge: String? = null

    @Synchronized
    fun prepare(): String = UUID.randomUUID().toString().also { challenge = it }

    @Synchronized
    fun finish(token: String) {
        if (challenge == token) challenge = null
    }

    @Synchronized
    fun register(token: String?, binder: IBinder?): Bundle? {
        if (challenge == null || token != challenge || binder == null || isRunning()) return null
        binder.linkToDeath({
            synchronized(this) {
                if (control === binder) {
                    control = null
                    running.value = false
                }
            }
        }, 0)
        challenge = null
        control = binder
        running.value = true
        return Bundle().apply { putBinder(LIFETIME, lifetime) }
    }

    fun isRunning() = control?.isBinderAlive == true

    fun apps(): List<App> = call(LIST, read = { result ->
        List(result.readInt()) {
            App(result.readString().orEmpty(), result.readString().orEmpty(), result.readLong(), result.readInt())
        }
    }).orEmpty()

    fun decide(app: App, decision: Int) = call(DECIDE, write = {
        it.writeString(app.packageName)
        it.writeLong(app.requestId)
        it.writeInt(decision)
    }, read = Parcel::readBoolean) == true

    fun stop() = call(STOP, read = { true }) == true
    fun discover() = call(DISCOVER, read = { true }) == true

    private fun <T> call(code: Int, write: (Parcel) -> Unit = {}, read: (Parcel) -> T): T? {
        val binder = control ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            write(data)
            if (!binder.transact(code, data, reply, 0)) return null
            reply.readException()
            read(reply)
        } catch (_: RemoteException) {
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun command(context: Context, token: String): String {
        val apk = shellArgument(context.applicationInfo.sourceDir)
        val entry = ThirdPartyAdbServer::class.java.name
        val packageName = shellArgument(context.packageName)
        val user = context.applicationInfo.uid / PER_USER_RANGE
        // The legacy ADB shell closes its PTY on exit. Give the child time to detach first.
        return """
            [ -r $apk ] && [ -x /system/bin/app_process ] || exit 1
            trap '' HUP
            launcher=/system/bin/nohup
            [ ! -x /system/bin/setsid ] || launcher=/system/bin/setsid
            CLASSPATH=$apk ${'$'}launcher /system/bin/app_process /system/bin --nice-name=xbl_adb_authorization $entry $packageName $user ${shellArgument(token)} </dev/null >/dev/null 2>&1 &
            child=${'$'}!
            /system/bin/sleep 1
            if kill -0 "${'$'}child" 2>/dev/null; then echo $SHELL_LAUNCHED; else echo $SHELL_EXITED; fi
        """.trimIndent()
    }

    private fun shellArgument(value: String) = "'" + value.replace("'", "'\\''") + "'"
}

internal enum class ThirdPartyAdbStart(val message: String) {
    RUNNING("第三方授权服务已启动"),
    NOT_PAIRED("请先完成小白龙的无线调试配对"),
    NOT_CONNECTED("无法连接无线调试，请打开无线调试后重试"),
    LAUNCH_FAILED("无线 ADB 已连接，但 Shell 启动命令未完成"),
    PROCESS_EXITED("第三方授权进程在注册前退出"),
    REGISTRATION_TIMEOUT("第三方授权进程启动后未能完成注册"),
}
