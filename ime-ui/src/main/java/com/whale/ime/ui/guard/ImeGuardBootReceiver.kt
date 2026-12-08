package com.whale.ime.ui.guard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ImeGuardBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val guard = ImeGuard(context)
        if (!guard.enabled || !guard.resumeOnBoot) return
        runCatching { ImeGuardService.start(context, afterBoot = true) }.onFailure {
            guard.record(GuardEvent.BOOT_UNAVAILABLE)
        }
    }
}
