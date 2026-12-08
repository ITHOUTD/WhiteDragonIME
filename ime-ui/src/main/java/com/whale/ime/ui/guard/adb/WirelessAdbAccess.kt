package com.whale.ime.ui.guard.adb

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log
import com.whale.ime.ui.service.ImeService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal enum class AdbAccessStatus(val label: String) {
    NOT_PAIRED("未配对"),
    PAIRING("正在配对"),
    CONNECTING("正在连接无线调试"),
    CONNECTED("无线 ADB 已授权"),
    PAIRED("已配对，暂未连接无线调试"),
    PAIRING_NOT_FOUND("未发现本机的配对端口，可手动填写端口"),
    PAIRING_FAILED("配对失败，请打开系统配对窗口获取新配对码"),
    BAD_CODE("配对码不正确或已过期"),
    UNAVAILABLE("无法加载无线调试组件"),
    FORGET_FAILED("应用内授权已停用，请在系统中移除此配对设备"),
}

/** Owns just the app's local ADB identity and connections. The IME never needs it to type. */
internal object WirelessAdbAccess {
    const val WIFI_SETTING = "adb_wifi_enabled"
    private const val PAIRED = "paired"
    private const val SUCCESS_MARKER = "INPUTINPUTIME_OK"
    private const val AUTH_REGISTRATION_TIMEOUT_MS = 8_000L
    private val operations = Mutex()
    private val status = MutableStateFlow(AdbAccessStatus.NOT_PAIRED)
    val state = status.asStateFlow()

    @Volatile private var generation = 0
    private var port: Int? = null

    fun isPaired(context: Context) = prefs(context).getBoolean(PAIRED, false)

    fun onWirelessSettingChanged(context: Context) {
        if (isPaired(context) && Settings.Global.getInt(context.contentResolver, WIFI_SETTING, -1) == 0) {
            status.value = AdbAccessStatus.PAIRED
        }
    }

    suspend fun pair(context: Context, code: String, pairingPort: Int?) {
        val request = generation
        operations.withLock {
            if (request != generation) return
            status.value = AdbAccessStatus.PAIRING
            try {
                val found = pairingPort ?: findAdbPort(context, AdbEndpoint.PAIRING)
                if (found == null) {
                    status.value = AdbAccessStatus.PAIRING_NOT_FOUND
                    return
                }
                withContext(Dispatchers.IO) {
                    pairAdb(found, code, AdbIdentity(prefs(context)))
                    synchronized(this@WirelessAdbAccess) {
                        if (request == generation) check(prefs(context).edit().putBoolean(PAIRED, true).commit())
                    }
                }
                if (request != generation) return
                status.value = AdbAccessStatus.CONNECTING
                port = null
                connectToLocalAdbd(context, null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: InvalidAdbPairingCode) {
                if (request == generation) status.value = AdbAccessStatus.BAD_CODE
            } catch (_: LinkageError) {
                if (request == generation) status.value = AdbAccessStatus.UNAVAILABLE
            } catch (_: Exception) {
                if (request == generation) {
                    status.value = if (isPaired(context)) AdbAccessStatus.PAIRED else AdbAccessStatus.PAIRING_FAILED
                }
            } finally {
                if (request == generation && status.value in setOf(AdbAccessStatus.PAIRING, AdbAccessStatus.CONNECTING)) {
                    status.value = idleStatus(context)
                }
            }
        }
    }

    suspend fun refresh(context: Context, connectPort: Int? = null, silent: Boolean = false) = operations.withLock {
        if (!isPaired(context)) return@withLock
        if (!silent) status.value = AdbAccessStatus.CONNECTING
        try {
            connectToLocalAdbd(context, connectPort)
        } finally {
            if (status.value == AdbAccessStatus.CONNECTING) status.value = idleStatus(context)
        }
    }

    suspend fun forget(context: Context) {
        synchronized(this) {
            generation++
            prefs(context).edit().putBoolean(PAIRED, false).apply()
        }
        status.value = AdbAccessStatus.NOT_PAIRED
        withContext(NonCancellable) {
            operations.withLock {
                withContext(Dispatchers.IO) { ThirdPartyAdb.stop() }
                port = null
                try {
                    withContext(Dispatchers.IO) { AdbIdentity.forget(prefs(context)) }
                } catch (_: Exception) {
                    status.value = AdbAccessStatus.FORGET_FAILED
                }
            }
        }
    }

    suspend fun restoreOwnIme(context: Context, authorize: () -> Boolean?): Boolean = operations.withLock {
        val request = generation
        if (!isPaired(context) || authorize() == null) return@withLock false
        if (!connectToLocalAdbd(context, null)) return@withLock false
        val readyPort = port ?: return@withLock false
        val component = ComponentName(context, ImeService::class.java).flattenToShortString()
        val user = context.applicationInfo.uid / 100_000
        if (request != generation) return@withLock false
        val enable = authorize() ?: return@withLock false
        val target = "--user $user '$component'"
        try {
            withContext(Dispatchers.IO) {
                val identity = AdbIdentity(prefs(context))
                if (enable && !runImeAction(readyPort, identity, "enable", target) {
                        request == generation && authorize() == true
                    }) return@withContext false
                runImeAction(readyPort, identity, "set", target) {
                    request == generation && authorize() == false
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            port = null
            if (request == generation) status.value = idleStatus(context)
            false
        }
    }

    suspend fun startThirdPartyAuthorization(context: Context): ThirdPartyAdbStart = operations.withLock {
        if (!isPaired(context)) return@withLock ThirdPartyAdbStart.NOT_PAIRED
        if (ThirdPartyAdb.isRunning()) return@withLock ThirdPartyAdbStart.RUNNING
        if (!connectToLocalAdbd(context, null)) return@withLock ThirdPartyAdbStart.NOT_CONNECTED
        val readyPort = port ?: return@withLock ThirdPartyAdbStart.NOT_CONNECTED
        val request = generation
        val work = currentCoroutineContext()
        val token = ThirdPartyAdb.prepare()
        try {
            val launcherResult = withContext(Dispatchers.IO) {
                runAdbRequest(readyPort, AdbIdentity(prefs(context)), ThirdPartyAdb.command(context, token)) {
                    work.isActive && request == generation && isPaired(context)
                }?.lineSequence()?.lastOrNull()
            }
            if (request != generation) return@withLock ThirdPartyAdbStart.NOT_PAIRED
            if (ThirdPartyAdb.isRunning()) return@withLock ThirdPartyAdbStart.RUNNING
            if (launcherResult !in setOf(ThirdPartyAdb.SHELL_LAUNCHED, ThirdPartyAdb.SHELL_EXITED)) {
                return@withLock ThirdPartyAdbStart.LAUNCH_FAILED
            }
            val registered = withTimeoutOrNull(AUTH_REGISTRATION_TIMEOUT_MS) { ThirdPartyAdb.state.first { it } }
            when {
                request != generation -> ThirdPartyAdbStart.NOT_PAIRED
                registered == true && ThirdPartyAdb.isRunning() -> ThirdPartyAdbStart.RUNNING
                launcherResult == ThirdPartyAdb.SHELL_EXITED -> ThirdPartyAdbStart.PROCESS_EXITED
                else -> ThirdPartyAdbStart.REGISTRATION_TIMEOUT
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("XblAdbAuthorization", "Launch transport failed (${error.javaClass.simpleName})")
            if (request != generation) ThirdPartyAdbStart.NOT_PAIRED
            else if (ThirdPartyAdb.isRunning()) ThirdPartyAdbStart.RUNNING
            else ThirdPartyAdbStart.LAUNCH_FAILED
        } finally {
            ThirdPartyAdb.finish(token)
        }
    }

    private suspend fun connectToLocalAdbd(context: Context, manual: Int?): Boolean {
        if (!isPaired(context)) return false
        val request = generation
        val candidates = mutableSetOf<Int>()
        suspend fun verify(candidate: Int?): Boolean {
            if (candidate == null || !candidates.add(candidate) || request != generation) return false
            return try {
                withContext(Dispatchers.IO) {
                    runAdbRequest(candidate, AdbIdentity(prefs(context)), "/system/bin/id -u") == "2000"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            } catch (_: LinkageError) {
                false
            }
        }

        val remembered = manual ?: port
        val activePort = if (verify(remembered)) remembered else if (manual == null) {
            findAdbPort(context, AdbEndpoint.CONNECT).takeIf { verify(it) }
        } else null
        if (request != generation || !isPaired(context)) return false
        port = activePort
        status.value = if (activePort == null) AdbAccessStatus.PAIRED else AdbAccessStatus.CONNECTED
        return activePort != null
    }

    private fun runImeAction(
        port: Int, identity: AdbIdentity, operation: String, target: String, authorize: () -> Boolean,
    ): Boolean = runAdbRequest(
        port, identity, "/system/bin/cmd input_method ime $operation $target && echo $SUCCESS_MARKER", authorize,
    )?.lineSequence()?.lastOrNull() == SUCCESS_MARKER

    private fun idleStatus(context: Context) =
        if (isPaired(context)) AdbAccessStatus.PAIRED else AdbAccessStatus.NOT_PAIRED

    private fun prefs(context: Context) = context.getSharedPreferences("wireless_adb", Context.MODE_PRIVATE)
}
