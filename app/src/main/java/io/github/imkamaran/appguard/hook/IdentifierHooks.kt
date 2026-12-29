package io.github.imkamaran.appguard.hook

import android.content.ContentResolver
import android.os.Build
import android.provider.Settings
import android.webkit.WebSettings
import android.webkit.WebView
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.DeviceProfile
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import io.github.imkamaran.appguard.policy.Redact
import java.util.Collections

/**
 * Device identifier controls.
 *
 * ANDROID_ID: apps read it through the public static Settings.Secure.getString(ContentResolver,
 * String), which runs in the app process and asks the settings provider over binder. Answering in
 * a before-hook means the real value is never fetched into the process. The hidden
 * getStringForUser (reached by reflection, and by Settings.System for keys moved to Secure) and the
 * raw provider paths in [ProviderHooks] answer the same way.
 *
 * Build fields: android.os.Build.* are static fields initialized from system properties when the
 * class loads in each process. Overwriting them in this process changes what app code reads; it
 * does not change system properties or other processes. With the full build profile, the
 * SystemProperties getters and the WebView user agent are aligned with the same profile.
 */
internal object IdentifierHooks {
    private const val ANDROID_ID_API = "Settings.Secure.getString(android_id)"
    private const val BUILD_API = "android.os.Build fields"

    /** getString delegates to getStringForUser: one family, so one app call is one decision. */
    private val secureDepth = ThreadLocal<IntArray>()

    fun installAndroidId(rt: HookRuntime): String {
        val secure = Settings.Secure::class.java
        val hook = AndroidId(rt)
        hookMethod(rt.xposed, secure.getDeclaredMethod("getString", ContentResolver::class.java, String::class.java), "Settings.Secure.getString", hook)
        val forUser = runCatching {
            secure.getDeclaredMethod("getStringForUser", ContentResolver::class.java, String::class.java, Int::class.javaPrimitiveType)
        }.getOrNull()
        if (forUser != null) hookMethod(rt.xposed, forUser, "Settings.Secure.getStringForUser", hook)
        val provider = ProviderHooks.ensureInstalled(rt)
        return "hooked Settings.Secure.getString" + (if (forUser != null) ", getStringForUser" else " (getStringForUser not accessible)") + "; provider paths: $provider"
    }

    private class AndroidId(rt: HookRuntime) : GuardedHook(rt, Feature.ANDROID_ID, secureDepth) {
        override fun accepts(call: MethodCall) = call.args.getOrNull(1) == Settings.Secure.ANDROID_ID

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val api = if (call.method.name == "getString") ANDROID_ID_API else "Settings.Secure.getStringForUser(android_id)"
            if (policy.androidId == Mode.SIMULATE) {
                val value = policy.syntheticAndroidId ?: return
                call.result = value
                runtime.record(policy, Category.IDENTIFIERS, api, Mode.SIMULATE, AuditAction.SIMULATED, Outcome.SUCCEEDED, Redact.value(value, policy.redact))
            } else {
                runtime.record(policy, Category.IDENTIFIERS, api, policy.androidId, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
            }
        }
    }

    /**
     * Applied once at process start; Build fields are cached by apps and libraries, so changing them
     * mid-run would produce an inconsistent identity. Returns a status description.
     */
    fun applyDeviceInfo(rt: HookRuntime, policy: EffectivePolicy): String {
        if (policy.deviceInfo != Mode.SIMULATE) return "inactive (mode ${policy.deviceInfo}); takes effect on next app start"
        val profile = policy.deviceProfile ?: return "inactive (no profile)"
        val realModel = Build.MODEL
        val realId = Build.ID
        val wanted = linkedMapOf<Pair<Class<*>, String>, String>(
            (Build::class.java to "MANUFACTURER") to profile.manufacturer,
            (Build::class.java to "BRAND") to profile.brand,
            (Build::class.java to "MODEL") to profile.model,
            (Build::class.java to "DEVICE") to profile.device,
            (Build::class.java to "PRODUCT") to profile.product,
        )
        if (policy.fullBuildProfile) {
            wanted += extendedFields(profile)
        }
        for ((key, value) in wanted) {
            val (cls, field) = key
            val f = runCatching { cls.getDeclaredField(field) }.getOrNull() ?: continue // e.g. SOC_* before API 31
            f.isAccessible = true
            f.set(null, value)
        }

        // Read back through reflection (not the compiled constant) to confirm what apps will see.
        val mismatched = wanted.filter { (key, value) ->
            val f = runCatching { key.first.getField(key.second) }.getOrNull()
            f != null && f.get(null) != value
        }.keys.map { it.second }
        val outcome = if (mismatched.isEmpty()) Outcome.SUCCEEDED else Outcome.FAILED
        val scope = if (policy.fullBuildProfile) "full profile" else "profile"
        val detail = if (mismatched.isEmpty()) "$scope ${profile.id}" else "$scope ${profile.id}; not applied: ${mismatched.joinToString()}"
        rt.record(policy, Category.IDENTIFIERS, BUILD_API, Mode.SIMULATE, AuditAction.SIMULATED, outcome, detail)
        if (mismatched.isNotEmpty()) error("Build fields not writable: ${mismatched.joinToString()}")

        if (!policy.fullBuildProfile) return "applied profile ${profile.id}"
        val ua = UserAgent(realModel, realId, profile)
        System.getProperty("http.agent")?.let { System.setProperty("http.agent", ua.rewrite(it)) }
        val props = SystemPropertiesHooks.add(rt, buildProperties(profile), Category.IDENTIFIERS)
        val webView = installWebViewUserAgent(rt, ua)
        return "applied full profile ${profile.id}; $props; $webView"
    }

    private fun extendedFields(p: DeviceProfile): Map<Pair<Class<*>, String>, String> {
        val b = Build::class.java
        val v = Build.VERSION::class.java
        return linkedMapOf(
            (b to "ID") to p.buildId,
            (b to "DISPLAY") to p.display,
            (b to "FINGERPRINT") to p.fingerprint(Build.VERSION.RELEASE),
            (b to "HARDWARE") to p.hardware,
            (b to "BOARD") to p.board,
            (b to "TYPE") to "user",
            (b to "TAGS") to "release-keys",
            (b to "SOC_MANUFACTURER") to p.socManufacturer.ifEmpty { Build.MANUFACTURER },
            (b to "SOC_MODEL") to p.socModel.ifEmpty { p.hardware },
            (v to "INCREMENTAL") to p.incremental,
        )
    }

    /** ro.* properties that describe the device, including the per-partition variants. */
    private fun buildProperties(p: DeviceProfile): Map<String, String> {
        val fingerprint = p.fingerprint(Build.VERSION.RELEASE)
        val m = linkedMapOf(
            "ro.product.manufacturer" to p.manufacturer,
            "ro.product.brand" to p.brand,
            "ro.product.model" to p.model,
            "ro.product.device" to p.device,
            "ro.product.name" to p.product,
            "ro.product.board" to p.board,
            "ro.build.product" to p.device,
            "ro.hardware" to p.hardware,
            "ro.boot.hardware" to p.hardware,
            "ro.build.id" to p.buildId,
            "ro.build.display.id" to p.display,
            "ro.build.version.incremental" to p.incremental,
            "ro.build.type" to "user",
            "ro.build.tags" to "release-keys",
            "ro.build.fingerprint" to fingerprint,
            "ro.soc.manufacturer" to p.socManufacturer,
            "ro.soc.model" to p.socModel,
        )
        for (part in listOf("system", "vendor", "odm", "product", "system_ext")) {
            m["ro.product.$part.manufacturer"] = p.manufacturer
            m["ro.product.$part.brand"] = p.brand
            m["ro.product.$part.model"] = p.model
            m["ro.product.$part.device"] = p.device
            m["ro.product.$part.name"] = p.product
            m["ro.$part.build.fingerprint"] = fingerprint
            m["ro.$part.build.id"] = p.buildId
            m["ro.$part.build.version.incremental"] = p.incremental
        }
        m["ro.bootimage.build.fingerprint"] = fingerprint
        return m.filterValues { it.isNotEmpty() }
    }

    /** Replaces the real model and build id in a user-agent string. */
    private class UserAgent(private val realModel: String, private val realId: String, private val profile: DeviceProfile) {
        fun rewrite(ua: String): String {
            var out = ua
            if (realId.isNotEmpty()) out = out.replace("Build/$realId", "Build/${profile.buildId}")
            if (realModel.isNotEmpty()) out = out.replace("; $realModel ", "; ${profile.model} ").replace("; $realModel)", "; ${profile.model})")
            return out
        }
    }

    /**
     * WebView builds its user agent in native code from ro.product.model, which the Java-level
     * property hook cannot reach, so the resulting strings are rewritten instead: the static
     * default and, lazily, the getter of whichever WebSettings implementation the WebView provider
     * returns.
     */
    private fun installWebViewUserAgent(rt: HookRuntime, ua: UserAgent): String {
        val rewrite = object : GuardedHook(rt, Feature.DEVICE_INFO) {
            override val hasAfter: Boolean get() = true

            override fun after(call: MethodCall, policy: EffectivePolicy) {
                if (policy.deviceInfo != Mode.SIMULATE || !policy.fullBuildProfile) return
                val real = call.result as? String ?: return
                val fake = ua.rewrite(real)
                if (fake == real) return
                call.result = fake
                runtime.record(policy, Category.IDENTIFIERS, "WebSettings.${call.method.name}", Mode.SIMULATE, AuditAction.SIMULATED, Outcome.SUCCEEDED, "model and build id replaced")
            }
        }
        val static = hookAllDeclared(rt.xposed, WebSettings::class.java, "getDefaultUserAgent", rewrite)
        val hookedImpls = Collections.synchronizedSet(HashSet<Class<*>>())
        val settings = hookAllDeclared(rt.xposed, WebView::class.java, "getSettings", object : GuardedHook(rt, Feature.DEVICE_INFO) {
            override val hasAfter: Boolean get() = true

            override fun after(call: MethodCall, policy: EffectivePolicy) {
                val impl = call.result?.javaClass ?: return
                if (!hookedImpls.add(impl)) return
                val getter = runCatching { impl.getMethod("getUserAgentString") }.getOrNull() ?: return
                hookMethod(runtime.xposed, getter, "WebSettings.getUserAgentString", rewrite)
            }
        })
        return "WebView user agent hooks: getDefaultUserAgent=$static getSettings=$settings"
    }
}

/**
 * android.os.SystemProperties.get overrides shared by the full build profile and the locale
 * simulation. Only keys registered through [add] are answered; every other property passes
 * through after a single map lookup.
 */
internal object SystemPropertiesHooks {
    private class Override(val value: String, val category: Category)

    private val overrides = java.util.concurrent.ConcurrentHashMap<String, Override>()

    @Volatile
    private var hooked = 0

    @Synchronized
    fun add(rt: HookRuntime, values: Map<String, String>, category: Category): String {
        for ((k, v) in values) overrides[k] = Override(v, category)
        if (hooked == 0) {
            val cls = Class.forName("android.os.SystemProperties")
            hooked = hookAllDeclared(rt.xposed, cls, "get", Get(rt))
            check(hooked > 0) { "SystemProperties.get not accessible" }
        }
        return "SystemProperties.get overloads=$hooked, ${overrides.size} keys"
    }

    private class Get(rt: HookRuntime) : GuardedHook(rt, Feature.DEVICE_INFO) {
        override fun accepts(call: MethodCall): Boolean = (call.args.getOrNull(0) as? String)?.let { overrides.containsKey(it) } == true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val key = call.args[0] as String
            val o = overrides[key] ?: return
            call.result = o.value
            runtime.record(policy, o.category, "SystemProperties.get", Mode.SIMULATE, AuditAction.SIMULATED, Outcome.SUCCEEDED, key)
        }
    }
}
