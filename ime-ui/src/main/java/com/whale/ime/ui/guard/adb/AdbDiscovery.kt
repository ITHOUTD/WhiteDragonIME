// Same-device DNS-SD selection follows Shizuku's AdbMdns. Apache-2.0.
package com.whale.ime.ui.guard.adb

import android.content.Context
import android.net.Network
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.NetworkInterface
import kotlin.coroutines.resume

internal enum class AdbEndpoint(val serviceType: String) {
    PAIRING("_adb-tls-pairing._tcp"),
    CONNECT("_adb-tls-connect._tcp"),
}

internal suspend fun findAdbPort(context: Context, endpoint: AdbEndpoint): Int? =
    withTimeoutOrNull(4_500L) {
        withContext(Dispatchers.Main.immediate) { discover(context, endpoint.serviceType) }
    }

@Suppress("DEPRECATION")
private suspend fun discover(context: Context, type: String): Int? = suspendCancellableCoroutine { result ->
    val manager = context.getSystemService(NsdManager::class.java)
    val executor = context.mainExecutor
    val pending = ArrayDeque<NsdServiceInfo>()
    val seen = mutableSetOf<String>()
    var resolving = false
    val ourAddresses = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { network -> network.inetAddresses.toList() }
    }.getOrDefault(emptyList())

    lateinit var listener: NsdManager.DiscoveryListener
    fun stop() { runCatching { manager.stopServiceDiscovery(listener) } }
    fun finish(port: Int?) {
        if (!result.isActive) return
        stop()
        result.resume(port)
    }

    fun resolveNext() {
        if (resolving || !result.isActive) return
        val service = pending.removeFirstOrNull() ?: return
        resolving = true
        try {
            manager.resolveService(service, executor, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    resolving = false
                    resolveNext()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    resolving = false
                    if (!result.isActive) return
                    val local = serviceInfo.host in ourAddresses
                    if (local && serviceInfo.port in 1..65535) finish(serviceInfo.port)
                    else resolveNext()
                }
            })
        } catch (_: RuntimeException) {
            resolving = false
            resolveNext()
        }
    }

    listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) = Unit
        override fun onDiscoveryStopped(serviceType: String) = Unit
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            finish(null)
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            if (result.isActive && seen.add(serviceInfo.serviceName)) {
                pending.addLast(serviceInfo)
                resolveNext()
            }
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
    }
    result.invokeOnCancellation { executor.execute { stop() } }
    try {
        manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, null as Network?, executor, listener)
    } catch (_: RuntimeException) {
        finish(null)
    }
}
