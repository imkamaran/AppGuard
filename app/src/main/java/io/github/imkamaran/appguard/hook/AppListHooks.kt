package io.github.imkamaran.appguard.hook

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import io.github.imkamaran.appguard.policy.Redact
import java.util.concurrent.ConcurrentHashMap

/**
 * Installed-app list filtering. PackageManager in an app is android.app.ApplicationPackageManager,
 * which answers in the app process from binder replies, so results can be filtered after the call.
 *
 * Hidden: apps the user installed (not system or updated-system apps), except the app itself and
 * the packages the user allowed. Lists lose those entries; a direct lookup of a hidden package
 * fails exactly as for an uninstalled one (NameNotFoundException, null launch intent).
 */
internal object AppListHooks {
    private val depth = ThreadLocal<IntArray>()
    private const val PM = "android.app.ApplicationPackageManager"

    private val LISTS = listOf(
        "getInstalledPackages", "getInstalledPackagesAsUser", "getInstalledApplications", "getInstalledApplicationsAsUser",
        "queryIntentActivities", "queryIntentActivitiesAsUser", "queryIntentActivityOptions",
        "queryIntentServices", "queryIntentServicesAsUser", "queryBroadcastReceivers", "queryBroadcastReceiversAsUser",
        "queryIntentContentProviders", "queryIntentContentProvidersAsUser", "getPackagesForUid",
    )

    /** Lookups by name that throw NameNotFoundException for an unknown package. */
    private val THROWING = listOf(
        "getPackageInfo", "getPackageInfoAsUser", "getApplicationInfo", "getApplicationInfoAsUser",
        "getPackageUid", "getPackageUidAsUser", "getInstallSourceInfo",
    )

    /** Lookups that return null for an unknown package or an unresolvable intent. */
    private val NULLABLE = listOf("getLaunchIntentForPackage", "getLeanbackLaunchIntentForPackage", "resolveActivity", "resolveActivityAsUser", "resolveService", "resolveServiceAsUser")

    /** package name -> true when it is a user-installed (non-system) app; filled lazily. */
    private val userApp = ConcurrentHashMap<String, Boolean>()

    fun install(rt: HookRuntime): String {
        val cls = Class.forName(PM)
        val counts = linkedMapOf<String, Int>()
        val list = ListFilter(rt)
        val lookup = Lookup(rt)
        for (n in LISTS) counts[n] = hookAllDeclared(rt.xposed, cls, n, list)
        for (n in THROWING + NULLABLE) counts[n] = hookAllDeclared(rt.xposed, cls, n, lookup)
        check(counts.getValue("getInstalledPackages") > 0) { "ApplicationPackageManager.getInstalledPackages not accessible" }
        return "hooked: " + counts.entries.filter { it.value > 0 }.joinToString { "${it.key}=${it.value}" }
    }

    private fun isSystem(info: ApplicationInfo): Boolean =
        info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    private fun packageOf(item: Any?): Pair<String?, ApplicationInfo?> = when (item) {
        is PackageInfo -> item.packageName to item.applicationInfo
        is ApplicationInfo -> item.packageName to item
        is ResolveInfo -> {
            val ci = item.activityInfo ?: item.serviceInfo ?: item.providerInfo
            ci?.packageName to ci?.applicationInfo
        }
        is String -> item to null
        else -> null to null
    }

    /** True when [pkg] must be hidden from this app. Looks the package up (unhooked) when [info] is unknown. */
    private fun hidden(rt: HookRuntime, policy: EffectivePolicy, pkg: String?, info: ApplicationInfo?): Boolean {
        if (pkg == null || pkg == rt.packageName || pkg in policy.visiblePackages) return false
        if (info != null) return !isSystem(info).also { userApp[pkg] = !it }
        userApp[pkg]?.let { return it }
        // Runs inside a hook, so this nested call passes through AppGuard's own hooks.
        val looked = try {
            AppContext.currentApplication()?.packageManager?.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } ?: return false
        return (!isSystem(looked)).also { userApp[pkg] = it }
    }

    private class ListFilter(rt: HookRuntime) : GuardedHook(rt, Feature.APP_LIST, depth) {
        override val hasAfter: Boolean get() = true

        override fun after(call: MethodCall, policy: EffectivePolicy) {
            if (call.hasThrowable) return
            val api = "PackageManager.${call.method.name}"
            val result = call.result
            if (policy.appList != Mode.RESTRICT) {
                if (call.method.name.startsWith("getInstalled")) {
                    runtime.record(policy, Category.APPS, api, policy.appList, AuditAction.OBSERVED, Outcome.SUCCEEDED, "listed ${(result as? List<*>)?.size ?: 0}")
                }
                return
            }
            when (result) {
                is List<*> -> {
                    val kept = result.filterNot { val (p, i) = packageOf(it); hidden(runtime, policy, p, i) }
                    if (kept.size == result.size) return
                    call.result = ArrayList(kept)
                    runtime.record(policy, Category.APPS, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "hid ${result.size - kept.size} apps")
                }
                is Array<*> -> { // getPackagesForUid
                    val kept = result.filterNot { hidden(runtime, policy, it as? String, null) }
                    if (kept.size == result.size) return
                    call.result = if (kept.isEmpty()) null else kept.map { it as String }.toTypedArray()
                    runtime.record(policy, Category.APPS, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "hid ${result.size - kept.size} apps")
                }
            }
        }
    }

    private class Lookup(rt: HookRuntime) : GuardedHook(rt, Feature.APP_LIST, depth) {
        override val hasAfter: Boolean get() = true
        override val propagatesExceptions: Boolean get() = true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            if (policy.appList != Mode.RESTRICT) return
            val name = call.args.firstOrNull() as? String ?: return
            if (call.method.name in NULLABLE && hidden(runtime, policy, name, null)) {
                call.result = null
                record(call, policy, name)
            }
        }

        override fun after(call: MethodCall, policy: EffectivePolicy) {
            if (policy.appList != Mode.RESTRICT || call.hasThrowable) return
            val method = call.method.name
            val name = call.args.firstOrNull() as? String
            when {
                method in THROWING && name != null -> {
                    val info = when (val r = call.result) {
                        is PackageInfo -> r.applicationInfo
                        is ApplicationInfo -> r
                        else -> null
                    }
                    if (hidden(runtime, policy, name, info)) {
                        call.throwToCaller(PackageManager.NameNotFoundException(name))
                        record(call, policy, name)
                    }
                }
                method.startsWith("resolve") -> {
                    val (pkg, info) = packageOf(call.result)
                    if (hidden(runtime, policy, pkg, info)) {
                        call.result = null
                        record(call, policy, pkg)
                    }
                }
            }
        }

        private fun record(call: MethodCall, policy: EffectivePolicy, pkg: String?) {
            runtime.record(
                policy, Category.APPS, "PackageManager.${call.method.name}", Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED,
                "hid " + Redact.value(pkg, policy.redact),
            )
        }
    }
}
