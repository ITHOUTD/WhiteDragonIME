package com.whale.ime.ui.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.whale.ime.agent.phone.PhoneAgent
import com.whale.ime.compose.settings.SettingsDest
import com.whale.ime.ui.R
import com.whale.ime.ui.activity.LauncherActivity
import com.whale.ime.ui.guard.adb.AdbAccessStatus
import com.whale.ime.ui.guard.adb.WirelessAdbAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class ImeGuardService : Service() {
    private lateinit var guard: ImeGuard
    private lateinit var notifications: NotificationManager
    private var observer: ContentObserver? = null
    private var wirelessObserver: ContentObserver? = null
    private var listeningForBroadcasts = false
    private var lastSelected: ComponentName? = null
    private var wasOwn = false
    private var checkWhenSelectionKnown = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val attempts = ArrayDeque<Long>()
    private var recovery: Job? = null
    private var recoveryObservers: Job? = null
    private var recheckAfterRecovery = false
    private val shizukuConnected = Shizuku.OnBinderReceivedListener { selectionChanged() }
    private val shizukuDisconnected = Shizuku.OnBinderDeadListener {
        if (!WirelessAdbAccess.isPaired(this)) {
            recovery?.cancel()
            if (guard.lockDefault) guard.record(GuardEvent.LOCK_UNAVAILABLE)
        }
    }
    private val systemChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            selectionChanged()
        }
    }
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!guard.monitorRequested) {
            recovery?.cancel()
            stopSelf()
            return@OnSharedPreferenceChangeListener
        }
        if (!guard.alerts) notifications.cancel(ALERT_ID)
        if (key == ImeGuard.LOCK_DEFAULT) {
            if (guard.lockDefault) startRecoveryObservers() else stopRecoveryObservers()
            notifications.notify(STATUS_ID, statusNotification(guard.status()))
            selectionChanged()
        } else if (key == ImeGuard.REENABLE_OWN_IME) selectionChanged()
    }

    override fun onCreate() {
        super.onCreate()
        guard = ImeGuard(this)
        notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannels(listOf(
            NotificationChannel(STATUS_CHANNEL, "输入法守护状态", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(ALERT_CHANNEL, "输入法切换提醒", NotificationManager.IMPORTANCE_DEFAULT),
        ))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            guard.enabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == PAUSE_LOCK) {
            guard.lockDefault = false
            guard.record(GuardEvent.LOCK_PAUSED)
        }
        if (!guard.monitorRequested) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (observer == null) {
            try {
                val status = guard.status()
                ServiceCompat.startForeground(this, STATUS_ID, statusNotification(status),
                    if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
                lastSelected = status.selected
                wasOwn = status.ownSelected
                observer = guard.observeSelection(::selectionChanged)
                ContextCompat.registerReceiver(this, systemChanges, IntentFilter().apply {
                    addAction(Intent.ACTION_INPUT_METHOD_CHANGED)
                    addAction(Intent.ACTION_USER_PRESENT)
                }, ContextCompat.RECEIVER_NOT_EXPORTED)
                listeningForBroadcasts = true
                guard.prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
                if (guard.lockDefault) startRecoveryObservers()
                active.value = GuardMonitorState.RUNNING
                guard.record(GuardEvent.MONITOR_STARTED)
                val resuming = intent == null || (intent.action == BOOT_RESUME && guard.resumeOnBoot)
                if (resuming && !status.ownSelected) {
                    if (status.selected == null) checkWhenSelectionKnown = true
                    else reportChanged(status, GuardEvent.RESUMED_OTHER_DEFAULT)
                }
                selectionChanged()
            } catch (_: RuntimeException) {
                active.value = GuardMonitorState.UNAVAILABLE
                guard.record(GuardEvent.MONITOR_UNAVAILABLE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun startRecoveryObservers() {
        if (recoveryObservers != null) return
        Shizuku.addBinderReceivedListener(shizukuConnected)
        Shizuku.addBinderDeadListener(shizukuDisconnected)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                WirelessAdbAccess.onWirelessSettingChanged(this@ImeGuardService)
                if (guard.lockDefault && WirelessAdbAccess.isPaired(this@ImeGuardService)) selectionChanged()
            }
        }
        runCatching {
            contentResolver.registerContentObserver(Settings.Global.getUriFor(WirelessAdbAccess.WIFI_SETTING), false, observer)
            wirelessObserver = observer
        }
        recoveryObservers = scope.launch {
            launch { WirelessAdbAccess.state.collect { if (it == AdbAccessStatus.CONNECTED) selectionChanged() } }
            PhoneAgent.state.map { it.running }.distinctUntilChanged().drop(1).collect { running ->
                if (running) recovery?.cancel()
                else selectionChanged()
            }
        }
    }

    private fun stopRecoveryObservers() {
        recoveryObservers?.let {
            it.cancel()
            recoveryObservers = null
            Shizuku.removeBinderReceivedListener(shizukuConnected)
            Shizuku.removeBinderDeadListener(shizukuDisconnected)
            wirelessObserver?.let(contentResolver::unregisterContentObserver)
            wirelessObserver = null
        }
        attempts.clear()
        recheckAfterRecovery = false
        recovery?.cancel()
    }

    private fun selectionChanged() {
        if (!guard.monitorRequested) {
            stopSelf()
            return
        }
        val status = guard.status()
        val selected = status.selected ?: return
        if (lastSelected == selected) {
            scheduleRecovery(status)
            return
        }
        val checkingResumedState = checkWhenSelectionKnown
        checkWhenSelectionKnown = false
        val switchedAway = wasOwn && !status.ownSelected
        wasOwn = status.ownSelected
        lastSelected = selected
        if (!status.ownSelected && recovery?.isActive == true) recheckAfterRecovery = true
        notifications.notify(STATUS_ID, statusNotification(status))
        if (status.ownSelected) {
            notifications.cancel(ALERT_ID)
            guard.record(GuardEvent.DEFAULT_RETURNED)
        } else if (checkingResumedState) {
            reportChanged(status, GuardEvent.RESUMED_OTHER_DEFAULT)
        } else if (switchedAway) {
            reportChanged(status, GuardEvent.DEFAULT_CHANGED)
        }
        scheduleRecovery(status)
    }

    private fun scheduleRecovery(status: ImeGuardStatus) {
        if (!guard.lockDefault || status.selected == null || status.ownSelected ||
            recovery?.isActive == true) return
        if (PhoneAgent.state.value.running) return
        if (!ImeGuardRecovery.canRestore(this) ||
            (status.ownEnabled == false && !guard.reenableOwnIme)) {
            guard.record(GuardEvent.LOCK_UNAVAILABLE)
            return
        }
        val now = SystemClock.elapsedRealtime()
        while (attempts.firstOrNull()?.let { now - it >= RECOVERY_WINDOW } == true) attempts.removeFirst()
        val cooldown = if (attempts.size >= MAX_RECOVERIES) {
            guard.record(GuardEvent.LOCK_RETRY_LATER)
            RECOVERY_WINDOW - (now - attempts.first())
        } else 0L
        recovery = scope.launch {
            var accepted = false
            try {
                delay(maxOf(650L, cooldown))
                if (authorizeRestore() == null) return@launch
                attempts.addLast(SystemClock.elapsedRealtime())
                accepted = ImeGuardRecovery.restore(this@ImeGuardService, ::authorizeRestore)
                delay(500)
                if (guard.lockDefault) {
                    if (guard.status().ownSelected && accepted) guard.record(GuardEvent.LOCK_RESTORED)
                    else if (!guard.status().ownSelected) guard.record(GuardEvent.LOCK_UNAVAILABLE)
                }
            } catch (_: TimeoutCancellationException) {
                if (guard.lockDefault) guard.record(GuardEvent.LOCK_UNAVAILABLE)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (guard.lockDefault) guard.record(GuardEvent.LOCK_UNAVAILABLE)
            } finally {
                if (recovery === coroutineContext[Job]) {
                    recovery = null
                    val shouldRecheck = guard.lockDefault && (recheckAfterRecovery || accepted)
                    recheckAfterRecovery = false
                    if (shouldRecheck) scheduleRecovery(guard.status())
                }
            }
        }
    }

    /** Null means the switch was turned off, the selection is unknown, or no write is needed. */
    private fun authorizeRestore(): Boolean? {
        if (!guard.lockDefault || PhoneAgent.state.value.running || !ImeGuardRecovery.canRestore(this)) return null
        val current = guard.status()
        if (current.selected == null || current.ownSelected) return null
        return when (current.ownEnabled) {
            true -> false
            false -> if (guard.reenableOwnIme) true else null
            null -> null
        }
    }

    private fun reportChanged(status: ImeGuardStatus, event: GuardEvent) {
        guard.record(event)
        if (guard.enabled && guard.alerts && status.notificationsAllowed) {
            notifications.notify(ALERT_ID, notification(ALERT_CHANNEL,
                "默认输入法状态有变化", "${event.label}。点按查看或恢复。").setAutoCancel(true).build())
        }
    }

    private fun statusNotification(status: ImeGuardStatus): Notification {
        val stop = PendingIntent.getService(this, 2, Intent(this, ImeGuardService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val detail = if (status.ownSelected) "本输入法当前为默认" else "点按查看默认输入法状态"
        val title = if (guard.lockDefault) "防抢占锁定已开启" else "输入法守护运行中"
        val builder = notification(STATUS_CHANNEL, title, detail)
            .setOngoing(true)
        if (guard.lockDefault) {
            val pause = PendingIntent.getService(this, 3,
                Intent(this, ImeGuardService::class.java).setAction(PAUSE_LOCK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_ui_keyboard),
                "暂停锁定", pause).build())
        }
        return builder.addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_ui_keyboard),
                "关闭守护", stop).build())
            .build()
    }

    private fun notification(channel: String, title: String, description: String): Notification.Builder {
        val open = PendingIntent.getActivity(this, 1, Intent(this, LauncherActivity::class.java)
            .putExtra(SettingsDest.EXTRA_DEST, SettingsDest.ImeGuard.route),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_app_notification)
            .setLargeIcon(Icon.createWithResource(this, R.drawable.app_icon_art))
            .setContentTitle(title)
            .setContentText(description)
            .setStyle(Notification.BigTextStyle().bigText(description))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(open)
    }

    override fun onDestroy() {
        stopRecoveryObservers()
        scope.cancel()
        observer?.let(guard::stopObserving)
        if (listeningForBroadcasts) unregisterReceiver(systemChanges)
        guard.prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        notifications.cancel(ALERT_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (listeningForBroadcasts) guard.record(GuardEvent.MONITOR_STOPPED)
        if (active.value != GuardMonitorState.UNAVAILABLE || !guard.monitorRequested) active.value = GuardMonitorState.STOPPED
        super.onDestroy()
    }

    companion object {
        internal const val ALERT_CHANNEL = "ime_guard_alerts"
        private const val STATUS_CHANNEL = "ime_guard_status"
        private const val STATUS_ID = 4201
        private const val ALERT_ID = 4202
        private const val STOP = "com.whale.ime.action.STOP_GUARD"
        private const val PAUSE_LOCK = "com.whale.ime.action.PAUSE_IME_LOCK"
        private const val BOOT_RESUME = "com.whale.ime.action.RESUME_GUARD_AFTER_BOOT"
        private const val RECOVERY_WINDOW = 30_000L
        private const val MAX_RECOVERIES = 3
        private val active = MutableStateFlow(GuardMonitorState.STOPPED)
        internal val state = active.asStateFlow()

        internal fun start(context: Context, afterBoot: Boolean = false) {
            if (active.value == GuardMonitorState.STARTING || active.value == GuardMonitorState.RUNNING) return
            active.value = GuardMonitorState.STARTING
            try {
                val intent = Intent(context, ImeGuardService::class.java)
                if (afterBoot) intent.action = BOOT_RESUME
                context.startForegroundService(intent)
            } catch (error: RuntimeException) {
                active.value = GuardMonitorState.UNAVAILABLE
                throw error
            }
        }

        internal fun stop(context: Context) {
            context.stopService(Intent(context, ImeGuardService::class.java))
            active.value = GuardMonitorState.STOPPED
        }
    }
}

internal enum class GuardMonitorState(val label: String) {
    STOPPED("已停止"), STARTING("启动中"), RUNNING("运行中"), UNAVAILABLE("系统限制或启动失败"),
}
