package io.github.imkamaran.appguard.hook

import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import io.github.imkamaran.appguard.policy.Redact

/**
 * Google Advertising ID and App Set ID.
 *
 * The advertising ID is answered at the service binding ([ServiceBindHooks]), which every client
 * library goes through. The App Set ID travels inside a Play services SafeParcelable over the
 * shared Play services connection, so it is replaced where the app reads it instead:
 * AppSetIdInfo.getId(), resolved by name in the app's class loader (absent when the app does not
 * use the library or its build renamed the class).
 */
internal object AdvertisingHooks {
    private const val APP_SET_ID_INFO = "com.google.android.gms.appset.AppSetIdInfo"

    fun install(rt: HookRuntime): String {
        val binds = ServiceBindHooks.ensureInstalled(rt)
        val appSet = hookAllDeclaredIfPresent(rt.xposed, APP_SET_ID_INFO, rt.classLoader, "getId", AppSetId(rt))
        return "$binds; AppSetIdInfo.getId=" + if (appSet > 0) "$appSet" else "not in app"
    }

    private class AppSetId(rt: HookRuntime) : GuardedHook(rt, Feature.ADVERTISING_ID) {
        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val api = "AppSetIdInfo.getId"
            val id = policy.syntheticAppSetId
            if (policy.advertising == Mode.ALLOW || id == null) {
                runtime.record(policy, Category.ADVERTISING, api, policy.advertising, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                return
            }
            call.result = id
            val restricted = policy.advertising == Mode.RESTRICT
            runtime.record(
                policy, Category.ADVERTISING, api, policy.advertising,
                if (restricted) AuditAction.RESTRICTED else AuditAction.SIMULATED, Outcome.SUCCEEDED,
                if (restricted) "zeroed ID" else Redact.value(id, policy.redact),
            )
        }
    }
}
