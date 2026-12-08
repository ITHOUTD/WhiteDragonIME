package com.whale.ime.ui.guard

import android.content.ComponentName
import android.content.Context
import android.os.Binder
import android.os.Process
import androidx.annotation.Keep
import com.whale.ime.ui.service.ImeService
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** Shizuku UserService. Only its originating app can request a fixed restore operation. */
@Keep
class ImeGuardShellService(context: Context) : IImeGuardControl.Stub() {
    private val applicationUid = context.applicationInfo.uid
    private val component = ComponentName(context.packageName, ImeService::class.java.name).flattenToShortString()
    private val user = (applicationUid / ANDROID_UIDS_PER_USER).toString()

    @Synchronized
    override fun restoreOwnIme(enableOwnIme: Boolean): Boolean {
        if (Binder.getCallingUid() != applicationUid || Process.myUid() !in listOf(0, 2000)) return false
        if (enableOwnIme && !runImeCommand("enable")) return false
        return runImeCommand("set")
    }

    private fun runImeCommand(operation: String): Boolean {
        val command = ProcessBuilder("/system/bin/cmd", "input_method", "ime", operation, "--user", user, component)
            .redirectErrorStream(true)
            .redirectOutput(File("/dev/null"))
            .start()
        return try {
            command.waitFor(2, TimeUnit.SECONDS) && command.exitValue() == 0
        } finally {
            if (command.isAlive) command.destroyForcibly()
        }
    }

    override fun destroy() {
        val caller = Binder.getCallingUid()
        if (caller == applicationUid || caller == Process.myUid()) exitProcess(0)
    }

    private companion object {
        // Android encodes the user in the upper part of an application UID.
        const val ANDROID_UIDS_PER_USER = 100_000
    }
}
