package com.whale.ime.ui.guard

import android.content.Context
import com.whale.ime.ui.guard.adb.WirelessAdbAccess

internal object ImeGuardRecovery {
    fun canRestore(context: Context): Boolean =
        WirelessAdbAccess.isPaired(context) || ImeGuardShizuku.canRestore()

    suspend fun restore(context: Context, authorize: () -> Boolean?): Boolean =
        if (WirelessAdbAccess.isPaired(context)) WirelessAdbAccess.restoreOwnIme(context, authorize)
        else ImeGuardShizuku.restore(context, authorize)
}
