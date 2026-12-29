package io.github.imkamaran.appguard.hook

import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import io.github.imkamaran.appguard.policy.Redact
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executor

/**
 * Context.bindService for the Google Play services endpoints AppGuard answers itself. Every
 * bindService/bindIsolatedService/bindServiceAsUser overload of ContextWrapper and ContextImpl
 * is one family, so a call that delegates from one to the other is decided once.
 *
 * - Advertising ID (`com.google.android.gms.ads.identifier.service.START`): when Restrict or
 *   Simulate applies, the binding never reaches Play services. The connection receives a local
 *   binder speaking the advertising ID service protocol, which covers AdvertisingIdClient and the
 *   many ad/attribution SDKs that bind the service themselves.
 * - Fused location (`com.google.android.location.internal.GoogleLocationManagerService.START`):
 *   in Restrict the binding is refused, so FusedLocationProviderClient tasks fail as if location
 *   services were unavailable.
 */
internal object ServiceBindHooks {
    const val AD_ID_ACTION = "com.google.android.gms.ads.identifier.service.START"
    const val LOCATION_ACTION = "com.google.android.location.internal.GoogleLocationManagerService.START"
    private const val GMS = "com.google.android.gms"
    private const val AD_ID_SERVICE = "com.google.android.gms.ads.identifier.service.AdvertisingIdService"
    private val WATCHED = setOf(AD_ID_ACTION, LOCATION_ACTION)
    private val BIND_METHODS = listOf("bindService", "bindIsolatedService", "bindServiceAsUser")

    private val bindDepth = ThreadLocal<IntArray>()
    private val unbindDepth = ThreadLocal<IntArray>()

    /** Connections that got a local binder: the system never saw them, so unbinding must not reach it. */
    private val local: MutableSet<ServiceConnection> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    @Volatile
    private var summary: String? = null

    @Synchronized
    fun ensureInstalled(rt: HookRuntime): String {
        summary?.let { return it }
        val bind = Bind(rt)
        val unbind = Unbind(rt)
        var binds = 0
        var unbinds = 0
        val classes = listOfNotNull(ContextWrapper::class.java, runCatching { Class.forName("android.app.ContextImpl") }.getOrNull())
        for (cls in classes) {
            for (name in BIND_METHODS) binds += hookAllDeclared(rt.xposed, cls, name, bind)
            unbinds += hookAllDeclared(rt.xposed, cls, "unbindService", unbind)
        }
        check(binds > 0) { "bindService not found" }
        return "bindService hooks: ${classes.joinToString { it.simpleName }} bind=$binds unbind=$unbinds".also { summary = it }
    }

    private class Bind(rt: HookRuntime) : GuardedHook(rt, Feature.ADVERTISING_ID, bindDepth) {
        override fun accepts(call: MethodCall): Boolean =
            (call.args.firstOrNull { it is Intent } as? Intent)?.action in WATCHED

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val intent = call.args.first { it is Intent } as Intent
            when (intent.action) {
                AD_ID_ACTION -> advertisingId(call, policy)
                LOCATION_ACTION -> location(call, policy)
            }
        }

        private fun advertisingId(call: MethodCall, policy: EffectivePolicy) {
            val api = "bindService(advertising ID service)"
            val id = policy.syntheticAdId
            if (policy.advertising == Mode.ALLOW || id == null) {
                runtime.record(policy, Category.ADVERTISING, api, policy.advertising, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                return
            }
            val conn = call.args.firstOrNull { it is ServiceConnection } as? ServiceConnection ?: return
            val executor = call.args.firstOrNull { it is Executor } as? Executor
            val handler = call.args.firstOrNull { it is Handler } as? Handler
            val restricted = policy.advertising == Mode.RESTRICT
            val binder = AdvertisingIdBinder(id, limitTracking = restricted)
            local += conn
            val connect = Runnable { conn.onServiceConnected(ComponentName(GMS, AD_ID_SERVICE), binder) }
            if (executor != null) executor.execute(connect) else (handler ?: Handler(Looper.getMainLooper())).post(connect)
            call.result = true
            val action = if (restricted) AuditAction.RESTRICTED else AuditAction.SIMULATED
            val detail = if (restricted) "zeroed ID, limit ad tracking on" else "ID " + Redact.value(id, policy.redact)
            runtime.record(policy, Category.ADVERTISING, api, policy.advertising, action, Outcome.SUCCEEDED, detail)
        }

        private fun location(call: MethodCall, policy: EffectivePolicy) {
            val api = "bindService(Play services location)"
            if (policy.location != Mode.RESTRICT) {
                runtime.record(policy, Category.LOCATION, api, policy.location, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                return
            }
            call.result = false
            runtime.record(policy, Category.LOCATION, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "connection refused")
        }
    }

    private class Unbind(rt: HookRuntime) : GuardedHook(rt, Feature.ADVERTISING_ID, unbindDepth) {
        override fun accepts(call: MethodCall): Boolean = call.args.firstOrNull() in local

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            local.remove(call.args.first())
            call.result = null
        }
    }

    /**
     * Local stand-in for Play services' IAdvertisingIdService. The client's AIDL proxy finds no
     * local interface on it and transacts as with the real service; a local Binder's transact()
     * calls onTransact() directly, in the calling thread.
     */
    private class AdvertisingIdBinder(private val id: String, private val limitTracking: Boolean) : Binder() {
        override fun getInterfaceDescriptor(): String = DESCRIPTOR

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                // getId(), resetAdvertisingId(packageName)
                FIRST_CALL_TRANSACTION, FIRST_CALL_TRANSACTION + 2 -> {
                    reply?.writeNoException()
                    reply?.writeString(id)
                }
                // isLimitAdTrackingEnabled(defaultHint)
                FIRST_CALL_TRANSACTION + 1 -> {
                    reply?.writeNoException()
                    reply?.writeInt(if (limitTracking) 1 else 0)
                }
                // setAdTrackingLimited(packageName, limited)
                FIRST_CALL_TRANSACTION + 3 -> reply?.writeNoException()
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }

        companion object {
            const val DESCRIPTOR = "com.google.android.gms.ads.identifier.internal.IAdvertisingIdService"
        }
    }
}
