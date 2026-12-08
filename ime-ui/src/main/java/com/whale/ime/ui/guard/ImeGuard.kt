package com.whale.ime.ui.guard

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.whale.ime.ui.service.ImeService
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class ImeGuardStatus(
    val selected: ComponentName?,
    val selectedLabel: String,
    val enabledNames: List<String>?,
    val ownEnabled: Boolean?,
    val ownSelected: Boolean,
    val notificationsAllowed: Boolean,
)

internal class ImeGuard(private val context: Context) {
    val prefs = preferences(context)
    private val resolver = context.contentResolver
    private val own = ComponentName(context, ImeService::class.java)
    private val manager = context.getSystemService(InputMethodManager::class.java)

    var standardEnabled: Boolean
        get() = prefs.getBoolean(STANDARD, false)
        set(value) {
            prefs.edit().putBoolean(STANDARD, value).apply()
            if (!value) ImeGuardLifecycle.clear()
        }
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) {
            prefs.edit().putBoolean("enabled", value).apply {
                if (!value) putBoolean(LOCK_DEFAULT, false)
            }.apply()
            updateBootReceiver()
        }
    var resumeOnBoot: Boolean
        get() = prefs.getBoolean("resume_on_boot", false)
        set(value) {
            prefs.edit().putBoolean("resume_on_boot", value).apply()
            updateBootReceiver()
        }
    var alerts: Boolean
        get() = prefs.getBoolean("alerts", true)
        set(value) { prefs.edit().putBoolean("alerts", value).apply() }
    var lockDefault: Boolean
        get() = prefs.getBoolean(LOCK_DEFAULT, false)
        set(value) { prefs.edit().putBoolean(LOCK_DEFAULT, value).apply() }
    val monitorRequested: Boolean
        get() = enabled || lockDefault

    fun setAutoRestore(value: Boolean) {
        lockDefault = value
        if (value) {
            runCatching { ImeGuardService.start(context) }.onFailure { record(GuardEvent.MONITOR_UNAVAILABLE) }
        } else {
            record(GuardEvent.LOCK_PAUSED)
            if (!enabled) ImeGuardService.stop(context)
        }
    }
    var reenableOwnIme: Boolean
        get() = prefs.getBoolean(REENABLE_OWN_IME, false)
        set(value) { prefs.edit().putBoolean(REENABLE_OWN_IME, value).apply() }
    var adbDiagnostics: Boolean
        get() = prefs.getBoolean("adb_diagnostics", false)
        set(value) { prefs.edit().putBoolean("adb_diagnostics", value).apply() }
    val legacyWriteGrant: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    private fun updateBootReceiver() {
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, ImeGuardBootReceiver::class.java),
            if (enabled && resumeOnBoot) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    fun record(event: GuardEvent) = appendEvent(context, event)

    fun events(): List<GuardEventEntry> = decodeEvents(prefs.getString(EVENTS, null))

    fun clearEvents() = synchronized(logLock) {
        prefs.edit().remove(EVENTS).remove("last_event").remove("last_event_at").apply()
    }

    fun status(): ImeGuardStatus {
        val enabledMethods = runCatching { manager.enabledInputMethodList }.getOrNull()
        val nativeSelected = if (Build.VERSION.SDK_INT >= 34) {
            runCatching { manager.currentInputMethodInfo?.component }.getOrNull()
        } else null
        val selected = nativeSelected ?: runCatching {
            Settings.Secure.getString(resolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.let(ComponentName::unflattenFromString)
        }.getOrNull()
        val selectedMethod = enabledMethods?.firstOrNull { it.component == selected }
        val label = runCatching { selectedMethod?.loadLabel(context.packageManager)?.toString() }.getOrNull()
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        return ImeGuardStatus(
            selected = selected,
            selectedLabel = label ?: selected?.packageName ?: "暂时无法读取",
            enabledNames = enabledMethods?.map {
                runCatching { it.loadLabel(context.packageManager).toString() }.getOrDefault(it.packageName)
            },
            ownEnabled = enabledMethods?.any { it.component == own },
            ownSelected = selected == own,
            notificationsAllowed = notificationManager.areNotificationsEnabled() &&
                notificationManager.getNotificationChannel(ImeGuardService.ALERT_CHANNEL)?.importance !=
                NotificationManager.IMPORTANCE_NONE,
        )
    }

    fun observeSelection(onChanged: () -> Unit): ContentObserver {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChanged()
        }
        resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, observer)
        return observer
    }

    fun stopObserving(observer: ContentObserver) {
        resolver.unregisterContentObserver(observer)
    }

    fun showPicker() = manager.showInputMethodPicker()

    companion object {
        const val LOCK_DEFAULT = "lock_default"
        const val REENABLE_OWN_IME = "reenable_own_ime"
        private const val STANDARD = "standard_diagnostics"
        private const val EVENTS = "events"
        private val logLock = Any()

        private fun preferences(context: Context) = context.getSharedPreferences("ime_guard", Context.MODE_PRIVATE)

        internal fun standardEnabled(context: Context): Boolean = preferences(context).getBoolean(STANDARD, false)

        internal fun appendEvent(context: Context, event: GuardEvent) = synchronized(logLock) {
            val prefs = preferences(context)
            val old = decodeEvents(prefs.getString(EVENTS, null))
            val now = System.currentTimeMillis()
            if (old.lastOrNull()?.let { it.kind == event && now - it.timeMs in 0..1_500 } == true) return@synchronized
            val entries = (old + GuardEventEntry(now, event)).takeLast(32)
            prefs.edit().putString(EVENTS, Json.encodeToString(entries)).apply()
        }

        private fun decodeEvents(value: String?): List<GuardEventEntry> =
            runCatching { value?.let { Json.decodeFromString<List<GuardEventEntry>>(it) } }
                .getOrNull().orEmpty()
    }
}
