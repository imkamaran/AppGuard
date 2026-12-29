package io.github.imkamaran.appguard.hook

import android.content.SharedPreferences
import io.github.imkamaran.appguard.policy.PolicyResolver
import io.github.imkamaran.appguard.policy.PolicySchema
import io.github.imkamaran.appguard.policy.Resolution
import io.github.libxposed.api.XposedInterface

/**
 * Reads this process's policy from libxposed RemotePreferences. Only the record keyed by the
 * process's own package is ever decoded. Any read or parse failure yields null, which every hook
 * treats as "pass through" (fail open).
 *
 * Updates pushed by the companion app arrive through [SharedPreferences.OnSharedPreferenceChangeListener]
 * without polling or restarting the target process.
 */
internal class RemotePolicySource private constructor(
    private val packageName: String,
    private val prefs: SharedPreferences,
) {
    private val lock = Any()

    @Volatile
    private var cached: Resolution? = null

    /** Why the last load produced no policy, for diagnostics. */
    @Volatile
    var lastProblem: String? = null
        private set

    // Strong reference required: SharedPreferences stores listeners in a WeakHashMap.
    private val changeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        refresh()
    }

    /** Current resolution cached in memory and kept fresh by framework push callbacks. */
    fun current(): Resolution? = cached

    private fun refresh() {
        synchronized(lock) {
            cached = load()
        }
    }

    private fun load(): Resolution? {
        return try {
            val schema = prefs.getInt(PolicySchema.KEY_SCHEMA, 0)
            if (!PolicySchema.isSupportedSchema(schema)) {
                lastProblem = "unsupported schema $schema"
                return null
            }
            val global = PolicySchema.decodeGlobal(prefs.getString(PolicySchema.KEY_GLOBAL, null))
            if (global == null) {
                lastProblem = "corrupt global settings"
                return null
            }
            val raw = prefs.getString(PolicySchema.policyKey(packageName), null)
            val policy = PolicySchema.decodePolicy(packageName, raw)
            lastProblem = if (raw != null && policy == null) "corrupt policy record" else null
            PolicyResolver.resolve(packageName, policy, global)
        } catch (t: Throwable) {
            lastProblem = "load failed: $t"
            null
        }
    }

    companion object {
        /** @return null when RemotePreferences are not supported or cannot be opened */
        fun open(xposed: XposedInterface, packageName: String): RemotePolicySource? {
            if ((xposed.frameworkProperties and XposedInterface.PROP_CAP_REMOTE) == 0L) {
                HookLog.w("framework does not support RemotePreferences; $packageName left unmodified")
                return null
            }
            val prefs = try {
                xposed.getRemotePreferences(PolicySchema.PREFS_NAME)
            } catch (t: Throwable) {
                HookLog.w("cannot open remote preferences in $packageName; open AppGuard once so it publishes its configuration", t)
                return null
            }
            return RemotePolicySource(packageName, prefs).apply {
                refresh()
                prefs.registerOnSharedPreferenceChangeListener(changeListener)
            }
        }
    }
}
