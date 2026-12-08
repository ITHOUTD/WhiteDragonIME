package com.whale.ime.ui.guard.adb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.whale.ime.compose.settings.SettingsDest
import com.whale.ime.ui.R
import com.whale.ime.ui.activity.LauncherActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the system pairing dialog open while the user replies from the notification. */
class AdbPairingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var expiry: Job? = null
    private var pairing: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            BEGIN -> begin()
            REPLY -> {
                if (expiry?.isActive != true || pairing?.isActive == true) return START_NOT_STICKY
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE)?.toString()?.trim()
                if (code?.length != 6 || code.any { it !in '0'..'9' }) {
                    notify("请输入系统显示的六位数字")
                    return START_NOT_STICKY
                }
                pairing = scope.launch {
                    notify("正在配对", acceptCode = false)
                    WirelessAdbAccess.pair(applicationContext, code, null)
                    if (WirelessAdbAccess.isPaired(this@AdbPairingService) &&
                        WirelessAdbAccess.state.value in setOf(AdbAccessStatus.CONNECTED, AdbAccessStatus.PAIRED)) {
                        stopSelf()
                    } else {
                        notify(WirelessAdbAccess.state.value.label)
                    }
                }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (expiry?.isActive == true) return
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "无线调试配对", NotificationManager.IMPORTANCE_DEFAULT),
        )
        try {
            ServiceCompat.startForeground(
                this, ID, notification("在系统无线调试中点「使用配对码配对设备」"),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0,
            )
        } catch (_: RuntimeException) {
            stopSelf()
            return
        }
        expiry = scope.launch {
            delay(120_000L)
            stopSelf()
        }
    }

    private fun notify(message: String, acceptCode: Boolean = true) {
        getSystemService(NotificationManager::class.java).notify(ID, notification(message, acceptCode))
    }

    private fun notification(message: String, acceptCode: Boolean = true): Notification {
        val open = PendingIntent.getActivity(
            this, ID, Intent(this, LauncherActivity::class.java)
                .putExtra(SettingsDest.EXTRA_DEST, SettingsDest.AdbAccess.route),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name) + " · 无线配对")
            .setSmallIcon(R.drawable.ic_app_notification)
            .setLargeIcon(Icon.createWithResource(this, R.drawable.app_icon_art))
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .apply {
                if (acceptCode) {
                    val reply = PendingIntent.getService(
                        this@AdbPairingService, ID,
                        Intent(this@AdbPairingService, AdbPairingService::class.java).setAction(REPLY),
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    addAction(Notification.Action.Builder(null, "输入配对码", reply)
                        .addRemoteInput(RemoteInput.Builder(CODE).setLabel("六位配对码").build())
                        .setAuthenticationRequired(true)
                        .build())
                }
            }
            .build()
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "wireless_adb_pairing"
        private const val ID = 4280
        private const val BEGIN = "com.whale.ime.action.BEGIN_ADB_PAIRING"
        private const val REPLY = "com.whale.ime.action.REPLY_ADB_PAIRING"
        private const val CODE = "wireless_adb_code"

        internal fun start(context: Context) =
            context.startForegroundService(Intent(context, AdbPairingService::class.java).setAction(BEGIN))

        internal fun stop(context: Context) =
            context.stopService(Intent(context, AdbPairingService::class.java))
    }
}
