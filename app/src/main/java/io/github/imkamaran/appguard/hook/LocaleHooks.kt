package io.github.imkamaran.appguard.hook

import android.os.LocaleList
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import java.util.Locale
import java.util.TimeZone

/**
 * Locale and time zone. Apps compare Locale.getDefault() and TimeZone.getDefault() with the SIM
 * country and the location, so a simulated carrier or position is only convincing with a matching
 * locale and zone.
 *
 * The process defaults are replaced once at start-up (Locale, LocaleList and TimeZone setDefault),
 * which covers every reader, including framework code and java.time/ICU that derive from them,
 * without hooking the very hot getters. The framework resets the defaults to the system values on
 * configuration and time zone changes; those resets (the captured real values, or a null time zone
 * meaning "re-read the system zone") are ignored while the policy applies. An app that sets its own
 * locale (in-app language pickers) still can.
 */
internal object LocaleHooks {
    private val depth = ThreadLocal<IntArray>()

    @Volatile
    private var realLocales: LocaleList? = null

    @Volatile
    private var realTimeZone: String? = null

    fun apply(rt: HookRuntime, policy: EffectivePolicy): String {
        if (policy.locale != Mode.SIMULATE) return "inactive (mode ${policy.locale}); takes effect on next app start"
        val tag = policy.localeTag ?: return "inactive (no locale)"
        val tzId = policy.timeZoneId ?: return "inactive (no time zone)"
        val locale = Locale.forLanguageTag(tag)
        val zone = TimeZone.getTimeZone(tzId)

        realLocales = LocaleList.getDefault()
        realTimeZone = TimeZone.getDefault().id
        val sticky = Sticky(rt)
        val counts = linkedMapOf(
            "TimeZone.setDefault" to hookAllDeclared(rt.xposed, TimeZone::class.java, "setDefault", sticky),
            "LocaleList.setDefault" to hookAllDeclared(rt.xposed, LocaleList::class.java, "setDefault", sticky),
            "Locale.setDefault" to hookAllDeclared(rt.xposed, Locale::class.java, "setDefault", sticky),
        )

        LocaleList.setDefault(LocaleList(locale))
        Locale.setDefault(locale)
        TimeZone.setDefault(zone)

        val props = SystemPropertiesHooks.add(
            rt,
            mapOf("persist.sys.timezone" to zone.id, "persist.sys.locale" to locale.toLanguageTag(), "ro.product.locale" to locale.toLanguageTag()),
            Category.ENVIRONMENT,
        )
        val applied = Locale.getDefault() == locale && TimeZone.getDefault().id == zone.id
        rt.record(
            policy, Category.ENVIRONMENT, "Locale/TimeZone defaults", Mode.SIMULATE, AuditAction.SIMULATED,
            if (applied) Outcome.SUCCEEDED else Outcome.FAILED, "${locale.toLanguageTag()}, ${zone.id}",
        )
        check(applied) { "defaults not applied: ${Locale.getDefault()} ${TimeZone.getDefault().id}" }
        return "applied ${locale.toLanguageTag()} / ${zone.id}; " + counts.entries.joinToString { "${it.key}=${it.value}" } + "; $props"
    }

    /** Ignores the framework putting the system values back. */
    private class Sticky(rt: HookRuntime) : GuardedHook(rt, Feature.LOCALE, depth) {
        override fun before(call: MethodCall, policy: EffectivePolicy) {
            if (policy.locale != Mode.SIMULATE) return
            val revert = when (val arg = call.args.lastOrNull { it !is Int && it !is Locale.Category } ?: call.args.firstOrNull()) {
                null -> call.method.declaringClass == TimeZone::class.java
                is TimeZone -> arg.id == realTimeZone
                is LocaleList -> arg == realLocales
                is Locale -> realLocales?.let { arg == it[0] } == true
                else -> false
            }
            if (!revert) return
            call.result = null
            runtime.record(
                policy, Category.ENVIRONMENT, "${call.method.declaringClass.simpleName}.setDefault", Mode.SIMULATE,
                AuditAction.SIMULATED, Outcome.SUCCEEDED, "kept simulated default",
            )
        }
    }
}
