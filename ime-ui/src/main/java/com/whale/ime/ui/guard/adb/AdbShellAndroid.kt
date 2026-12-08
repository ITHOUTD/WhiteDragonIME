package com.whale.ime.ui.guard.adb

import android.app.ActivityManager.RunningAppProcessInfo
import android.content.AttributionSource
import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.UserHandle

/** Framework entry points for an APK running in app_process under the local ADB shell UID. */
internal class AdbShellAndroid {
    private val activityThread = Class.forName("android.app.ActivityThread")
    val context = activityThread.getMethod("getSystemContext")
        .invoke(activityThread.getMethod("systemMain").invoke(null)) as Context
    private val activityManager = Class.forName("android.app.ActivityManager")
        .getMethod("getService").invoke(null)
    private val activityManagerApi = Class.forName("android.app.IActivityManager")
    private val providerApi = Class.forName("android.content.IContentProvider")
    private val getProvider = activityManagerApi.getMethod(
        "getContentProviderExternal", String::class.java, Int::class.javaPrimitiveType,
        IBinder::class.java, String::class.java,
    )
    private val removeProvider = activityManagerApi.getMethod(
        "removeContentProviderExternal", String::class.java, IBinder::class.java,
    )
    private val callProvider = providerApi.getMethod(
        "call", AttributionSource::class.java, String::class.java, String::class.java,
        String::class.java, Bundle::class.java,
    )
    private val runningProcesses = activityManagerApi.getMethod("getRunningAppProcesses")
    private val forceStop = activityManagerApi.getMethod(
        "forceStopPackage", String::class.java, Int::class.javaPrimitiveType,
    )

    fun call(authority: String, user: Int, method: String, arg: String?, extras: Bundle): Bundle? {
        val token = Binder()
        val holder = getProvider.invoke(activityManager, authority, user, token, authority) ?: return null
        try {
            val provider = holder.javaClass.getField("provider").get(holder) ?: return null
            val shell = AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build()
            return callProvider.invoke(provider, shell, authority, method, arg, extras) as? Bundle
        } finally {
            removeProvider.invoke(activityManager, authority, token)
        }
    }

    fun processes(): List<RunningAppProcessInfo> {
        @Suppress("UNCHECKED_CAST")
        return (runningProcesses.invoke(activityManager) as? List<RunningAppProcessInfo>).orEmpty()
    }

    fun stopPackage(packageName: String, user: Int) {
        forceStop.invoke(activityManager, packageName, user)
    }

    fun packageManager(user: Int): android.content.pm.PackageManager {
        val handle = UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType).invoke(null, user)
        val userContext = Context::class.java.getMethod(
            "createContextAsUser", UserHandle::class.java, Int::class.javaPrimitiveType,
        ).invoke(context, handle, 0) as Context
        return userContext.packageManager
    }

    fun selinuxContext(): String = Class.forName("android.os.SELinux")
        .getMethod("getContext").invoke(null) as String
}
