// Binder forwarding follows the Shizuku-API wire protocol. See assets/licenses/wireless-adb/Shizuku-API-MIT.txt.
package com.whale.ime.ui.guard.adb

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import android.util.Log
import com.whale.ime.ui.guard.adb.ThirdPartyAdb.ALLOWED
import com.whale.ime.ui.guard.adb.ThirdPartyAdb.AVAILABLE
import com.whale.ime.ui.guard.adb.ThirdPartyAdb.DENIED
import com.whale.ime.ui.guard.adb.ThirdPartyAdb.PENDING
import com.whale.ime.ui.guard.adb.ThirdPartyAdb.PER_USER_RANGE
import com.whale.ime.ui.guard.adb.ThirdPartyAdb.REVOKE
import moe.shizuku.api.BinderContainer
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService
import moe.shizuku.server.IShizukuServiceConnection
import rikka.shizuku.ShizukuApiConstants.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Local ADB permission broker. The Shizuku API types define the client wire protocol. */
internal class ThirdPartyAdbServer private constructor(
    private val framework: AdbShellAndroid,
    private val managerPackage: String,
    private val user: Int,
    private val managerUid: Int,
    private val pm: PackageManager,
) : IShizukuService.Stub() {
    private data class Identity(val uid: Int, val installed: Long, val updated: Long, val signatures: Set<String>)
    private data class Client(
        val name: String, val identity: Identity, val apiVersion: Int, val callback: IShizukuApplication,
        var request: Int? = null,
    )
    private data class Grant(val identity: Identity, val label: String, val id: Long, val decision: Int)
    private data class ProcessKey(val uid: Int, val pid: Int, val name: String)

    private val handler = Handler(Looper.getMainLooper())
    // Provider delivery can block in another app. Keep shutdown on the service's main thread.
    private val discovery = Executors.newSingleThreadScheduledExecutor()
    private val lock = Any()
    private val clients = mutableMapOf<Pair<Int, Int>, Client>()
    private val grants = mutableMapOf<String, Grant>()
    private var nextRequestId = 0L
    private var observed = emptySet<ProcessKey>()
    private var stopped = false
    private val shellContext = framework.selinuxContext()

    private val management = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (getCallingUid() != managerUid) throw SecurityException("Requires the XiaoBaiLong app UID")
            data.enforceInterface(ThirdPartyAdb.DESCRIPTOR)
            val response = reply ?: return false
            when (code) {
                ThirdPartyAdb.LIST -> {
                    val rows = synchronized(lock) {
                        grants.entries.sortedWith(compareBy({ it.value.decision }, { it.key }))
                            .map { it.key to it.value }
                    }
                    response.writeNoException()
                    response.writeInt(rows.size)
                    for ((name, grant) in rows) {
                        response.writeString(name)
                        response.writeString(grant.label)
                        response.writeLong(grant.id)
                        response.writeInt(grant.decision)
                    }
                }
                ThirdPartyAdb.DECIDE -> {
                    val name = requireNotNull(data.readString())
                    val id = data.readLong()
                    val decision = data.readInt()
                    val changed = decide(name, id, decision)
                    response.writeNoException()
                    response.writeBoolean(changed)
                }
                ThirdPartyAdb.STOP -> {
                    synchronized(lock) { stopped = true }
                    handler.postDelayed({ Process.killProcess(Process.myPid()) }, 100)
                    response.writeNoException()
                }
                ThirdPartyAdb.DISCOVER -> {
                    enqueueDiscovery()
                    response.writeNoException()
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    private fun register(token: String) {
        val registration = Bundle().apply { putBinder(ThirdPartyAdb.CONTROL, management) }
        val result = framework.call("$managerPackage.shizuku", user,
            ThirdPartyAdb.REGISTER, token, registration)
        val lifetime = requireNotNull(result?.getBinder(ThirdPartyAdb.LIFETIME)) {
            "XiaoBaiLong did not accept the local authorization registration"
        }
        lifetime.linkToDeath({ Process.killProcess(Process.myPid()) }, 0)
        enqueueDiscovery()
        discovery.scheduleWithFixedDelay(discoverRunning, 4, 4, TimeUnit.SECONDS)
    }

    private var discoveryPending = false

    private fun enqueueDiscovery() = synchronized(lock) {
        if (stopped || discoveryPending) return@synchronized
        discoveryPending = true
        discovery.execute {
            try {
                discoverInstalled()
                discoverRunningClients(refresh = true)
            } catch (error: Exception) {
                Log.w(TAG, "Client discovery failed", error)
            } finally {
                synchronized(lock) { discoveryPending = false }
            }
        }
    }

    private val discoverRunning = Runnable {
        runCatching {
            discoverRunningClients(refresh = false)
            synchronized(lock) {
                grants.entries.removeAll { (name, grant) ->
                    grant.decision != AVAILABLE && identity(name, grant.identity.uid) != grant.identity
                }
            }
        }
    }

    private fun discoverInstalled() {
        val installed = pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_PROVIDERS.toLong()))
        val compatible = installed.mapNotNull { info ->
            val name = info.packageName
            val app = info.applicationInfo ?: return@mapNotNull null
            if (info.providers.orEmpty().none { isClientProvider(name, it) }) return@mapNotNull null
            val current = identity(name, app.uid) ?: return@mapNotNull null
            name to (current to displayLabel(info, name))
        }
        synchronized(lock) {
            val discoveredNames = compatible.mapTo(mutableSetOf()) { it.first }
            grants.entries.removeAll { (name, grant) -> grant.decision == AVAILABLE && name !in discoveredNames }
            for ((name, candidate) in compatible) {
                val (current, label) = candidate
                val previous = grants[name]
                if (previous == null || (previous.identity != current && identity(name, current.uid) == current)) {
                    grants[name] = Grant(current, label, ++nextRequestId, AVAILABLE)
                }
            }
        }
    }

    private fun discoverRunningClients(refresh: Boolean) {
        val running = framework.processes().flatMap { process ->
            process.pkgList.orEmpty().map { ProcessKey(process.uid, process.pid, it) }
        }.filter { it.uid / PER_USER_RANGE == user }.toSet()
        val changed = if (refresh) running else running - observed
        changed.map { it.name }.distinct().forEach { name ->
            val provider = clientProvider(name) ?: return@forEach
            val current = identity(name, provider.applicationInfo.uid) ?: return@forEach
            synchronized(lock) {
                if (grants[name]?.identity != current) {
                    grants[name] = Grant(current, displayLabel(packageInfo(name), name), ++nextRequestId, AVAILABLE)
                }
            }
            publish(name)
        }
        observed = running
    }

    private fun publish(name: String) {
        val authority = "$name.shizuku"
        val extras = Bundle().apply {
            putParcelable("moe.shizuku.privileged.api.intent.extra.BINDER", BinderContainer(this@ThirdPartyAdbServer))
        }
        runCatching { framework.call(authority, user, "sendBinder", null, extras) }
            .onFailure { Log.w(TAG, "Could not publish the authorization Binder to $name") }
    }

    private fun isClientProvider(name: String, provider: ProviderInfo): Boolean =
        name != managerPackage && name != "moe.shizuku.privileged.api" &&
            provider.packageName == name && "$name.shizuku" in provider.authority.orEmpty().split(';') &&
            provider.exported && provider.enabled &&
            provider.readPermission == PROVIDER_PERMISSION && provider.writePermission == PROVIDER_PERMISSION

    private fun clientProvider(name: String) =
        pm.resolveContentProvider("$name.shizuku", PackageManager.ComponentInfoFlags.of(0))
            ?.takeIf { isClientProvider(name, it) }

    private fun displayLabel(info: PackageInfo?, name: String): String =
        info?.applicationInfo?.loadLabel(pm)?.toString()
            ?.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
            ?.take(100).orEmpty().ifBlank { name }

    private fun packageInfo(name: String): PackageInfo? = try {
        pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun identity(name: String, uid: Int): Identity? {
        if (uid < FIRST_APP_UID || uid / PER_USER_RANGE != user) return null
        val packages = pm.getPackagesForUid(uid)
        if (packages?.singleOrNull() != name || clientProvider(name)?.applicationInfo?.uid != uid) return null
        val info = packageInfo(name) ?: return null
        if (info.applicationInfo?.uid != uid) return null
        val signatures = info.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
        if (signatures.isEmpty()) return null
        return Identity(uid, info.firstInstallTime, info.lastUpdateTime, signatures)
    }

    private fun attachedClient(): Client {
        val uid = Binder.getCallingUid()
        val key = uid to Binder.getCallingPid()
        val client = clients[key] ?: throw SecurityException("Unregistered client")
        if (stopped || identity(client.name, uid) != client.identity) {
            throw SecurityException("Client installation changed or service stopped")
        }
        return client
    }

    private fun isAllowed(client: Client) = grants[client.name]?.let {
        it.identity == client.identity && it.decision == ALLOWED
    } == true

    private fun requireAllowed(): Client = synchronized(lock) {
        attachedClient().also { if (!isAllowed(it)) throw SecurityException("ADB authorization required") }
    }

    override fun attachApplication(application: IShizukuApplication?, args: Bundle?) {
        val callback = requireNotNull(application)
        val name = requireNotNull(args?.getString(ATTACH_APPLICATION_PACKAGE_NAME))
        val uid = Binder.getCallingUid()
        val key = uid to Binder.getCallingPid()
        val identity = identity(name, uid) ?: throw SecurityException("Client does not own the provider")
        val version = args?.getInt(ATTACH_APPLICATION_API_VERSION, -1) ?: -1
        synchronized(lock) {
            if (stopped) throw SecurityException("Service stopped")
            val client = clients[key]?.takeIf { it.identity == identity && it.callback.asBinder() == callback.asBinder() }
                ?: Client(name, identity, version, callback).also { newlyAttached ->
                    callback.asBinder().linkToDeath({
                        synchronized(lock) {
                            if (clients[key] === newlyAttached) {
                                clients.remove(key)
                                val grant = grants[name]
                                if (grant?.decision == PENDING && clients.values.none {
                                        it.name == name && it.request != null
                                    }) grants[name] = grant.copy(id = ++nextRequestId, decision = AVAILABLE)
                            }
                        }
                    }, 0)
                    clients[key] = newlyAttached
                }
            callback.bindApplication(Bundle().apply {
                putInt(BIND_APPLICATION_SERVER_UID, ThirdPartyAdb.SHELL_UID)
                putInt(BIND_APPLICATION_SERVER_VERSION, if (version >= 13) SERVER_VERSION else 12)
                putInt(BIND_APPLICATION_SERVER_PATCH_VERSION, 0)
                putString(BIND_APPLICATION_SERVER_SECONTEXT, shellContext)
                putBoolean(BIND_APPLICATION_PERMISSION_GRANTED, isAllowed(client))
            })
        }
    }

    override fun requestPermission(requestCode: Int) = synchronized(lock) {
        val client = attachedClient()
        if (isAllowed(client)) {
            replyTo(client, requestCode, true)
            return@synchronized
        }
        if (client.request != null) return@synchronized
        client.request = requestCode
        val existing = grants[client.name]
        if (existing?.identity == client.identity && existing.decision == PENDING) return@synchronized
        val label = existing?.label ?: displayLabel(packageInfo(client.name), client.name)
        grants[client.name] = Grant(client.identity, label, ++nextRequestId, PENDING)
    }

    private fun decide(name: String, id: Long, decision: Int): Boolean = synchronized(lock) {
        val grant = grants[name] ?: return false
        if (stopped || grant.id != id || identity(name, grant.identity.uid) != grant.identity) return false
        when {
            decision == REVOKE && grant.decision == ALLOWED -> {
                grants[name] = grant.copy(id = ++nextRequestId, decision = AVAILABLE)
                // The library may cache a positive permission check for the lifetime of a process.
                // Force-stop the approved installation after dropping the server-side grant.
                runCatching { framework.stopPackage(name, user) }
                    .onFailure { Log.w(TAG, "Could not stop revoked application $name") }
            }
            decision == ALLOWED && grant.decision in setOf(AVAILABLE, PENDING, DENIED) ||
                decision == DENIED && grant.decision == PENDING -> {
                grants[name] = grant.copy(id = ++nextRequestId, decision = decision)
                clients.values.filter { it.name == name && it.identity == grant.identity }.forEach { client ->
                    client.request?.let { replyTo(client, it, decision == ALLOWED) }
                    client.request = null
                }
            }
            else -> return false
        }
        true
    }

    private fun replyTo(client: Client, request: Int, allowed: Boolean) {
        try {
            client.callback.dispatchRequestPermissionResult(request, Bundle().apply {
                putBoolean(REQUEST_PERMISSION_REPLY_ALLOWED, allowed)
            })
        } catch (_: RemoteException) {
            // A dead application will be removed by its death recipient.
        }
    }

    override fun checkSelfPermission() = synchronized(lock) { isAllowed(attachedClient()) }
    override fun shouldShowRequestPermissionRationale() = synchronized(lock) { attachedClient(); false }
    override fun getVersion() = synchronized(lock) { attachedClient(); SERVER_VERSION }
    override fun getUid(): Int { requireAllowed(); return ThirdPartyAdb.SHELL_UID }
    override fun getSELinuxContext(): String { requireAllowed(); return shellContext }
    override fun checkPermission(permission: String): Int {
        requireAllowed()
        return pm.checkPermission(permission, "com.android.shell")
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != BINDER_TRANSACTION_transact) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(BINDER_DESCRIPTOR)
        val client = requireAllowed()
        val target = requireNotNull(data.readStrongBinder())
        val targetCode = data.readInt()
        val targetFlags = if (client.apiVersion >= 13) data.readInt() else flags
        val payload = Parcel.obtain()
        val caller = Binder.clearCallingIdentity()
        try {
            payload.appendFrom(data, data.dataPosition(), data.dataAvail())
            check(target.transact(targetCode, payload, reply, targetFlags)) { "Target Binder rejected the transaction" }
        } finally {
            Binder.restoreCallingIdentity(caller)
            payload.recycle()
        }
        return true
    }

    override fun getSystemProperty(name: String?, defaultValue: String?): String = unsupported()
    override fun setSystemProperty(name: String?, value: String?) = unsupported()
    override fun newProcess(cmd: Array<out String>?, env: Array<out String>?, dir: String?): IRemoteProcess = unsupported()
    override fun addUserService(conn: IShizukuServiceConnection?, args: Bundle?): Int = unsupported()
    override fun removeUserService(conn: IShizukuServiceConnection?, args: Bundle?): Int = unsupported()
    override fun exit() = unsupported()
    override fun attachUserService(binder: IBinder?, options: Bundle?) = unsupported()
    override fun dispatchPackageChanged(intent: Intent?) = unsupported()
    override fun isHidden(uid: Int): Boolean = unsupported()
    override fun dispatchPermissionConfirmationResult(uid: Int, pid: Int, request: Int, data: Bundle?) = unsupported()
    override fun getFlagsForUid(uid: Int, mask: Int): Int = unsupported()
    override fun updateFlagsForUid(uid: Int, mask: Int, value: Int) = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Not provided by XiaoBaiLong ADB authorization")

    companion object {
        private const val TAG = "XblAdbAuthorization"
        private const val PROVIDER_PERMISSION = "android.permission.INTERACT_ACROSS_USERS_FULL"
        private const val FIRST_APP_UID = 10_000

        @JvmStatic
        fun main(args: Array<String>) {
            if (args.size != 3 || Process.myUid() != ThirdPartyAdb.SHELL_UID) return
            val user = args[1].toIntOrNull()?.takeIf { it >= 0 } ?: return
            try {
                Looper.prepareMainLooper()
                val framework = AdbShellAndroid()
                val pm = framework.packageManager(user)
                val managerUid = pm.getPackageUid(args[0], PackageManager.PackageInfoFlags.of(0))
                check(managerUid / PER_USER_RANGE == user) { "Manager installed under a different Android user" }
                ThirdPartyAdbServer(framework, args[0], user, managerUid, pm).register(args[2])
                Log.i(TAG, "Authorization service registered under shell UID")
                Looper.loop()
            } catch (error: Exception) {
                Log.e(TAG, "Authorization service could not start", error)
            }
        }
    }
}
