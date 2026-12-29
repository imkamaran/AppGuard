package io.github.imkamaran.appguard.hook

import android.Manifest
import android.content.pm.PackageManager
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.AuditLevel
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.LocationJitter
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import io.github.imkamaran.appguard.policy.Resolution
import io.github.libxposed.api.XposedInterface

/** Per-process state shared by all hooks of one target app. */
internal class HookRuntime(
    val xposed: XposedInterface,
    val packageName: String,
    private val source: RemotePolicySource,
    val audit: AuditClient,
    /** The app's own class loader, for library classes such as Google Play services. */
    val classLoader: ClassLoader?,
) {
    /** The policy in force right now, or null when it was disabled after the process started. */
    fun policy(): EffectivePolicy? = source.current()?.effective

    /** One drift state per process, so consecutive synthetic fixes move smoothly. */
    val jitter = LocationJitter()

    fun installAll(initial: Resolution) {
        for (issue in initial.issues) {
            audit.record(AuditLevel.VERBOSE, Category.SYSTEM, "policy.issue", Mode.ALLOW, AuditAction.OBSERVED, Outcome.SUCCEEDED, issue)
        }
        val e = initial.effective
        install(Feature.ANDROID_ID) { IdentifierHooks.installAndroidId(this) }
        install(Feature.DEVICE_INFO) { IdentifierHooks.applyDeviceInfo(this, e) }
        install(Feature.LOCALE) { LocaleHooks.apply(this, e) }
        install(Feature.LOCATION) { LocationHooks.install(this) }
        install(Feature.FUSED_LOCATION) { FusedLocationHooks.install(this) }
        install(Feature.GEOCODER) { GeocoderHooks.install(this) }
        install(Feature.CLIPBOARD) { ClipboardHooks.install(this) }
        install(Feature.SENSORS) { SensorHooks.install(this) }
        install(Feature.NETWORK) { NetworkHooks.install(this) }
        install(Feature.CONTACTS) { ProviderHooks.installContacts(this) }
        install(Feature.MEDIA_STORE) { ProviderHooks.installMediaStore(this) }
        install(Feature.TELEPHONY) { TelephonyHooks.install(this) }
        install(Feature.ADVERTISING_ID) { AdvertisingHooks.install(this) }
        install(Feature.APP_LIST) { AppListHooks.install(this) }
        install(Feature.CAMERA) { MediaCaptureHooks.installCamera(this) }
        install(Feature.MICROPHONE) { MediaCaptureHooks.installMicrophone(this) }
    }

    /**
     * Level for "audit only" events (Allow for camera, microphone and sensors): kept whenever
     * auditing is on for the app, even at the Modifications level, so the privacy report shows them.
     */
    fun observeLevel(policy: EffectivePolicy): AuditLevel = if (policy.auditLevel == AuditLevel.OFF) AuditLevel.OFF else AuditLevel.VERBOSE

    /** Reports that the crash guard suspended this app's policy (no hooks were installed). */
    fun reportCrashGuardTripped() {
        audit.record(
            AuditLevel.OFF, Category.SYSTEM, "hook:${Feature.CRASH_GUARD.name}", Mode.ALLOW, AuditAction.HOOK_FAILED, Outcome.SUCCEEDED,
            "policy suspended after ${CrashGuard.MAX_EARLY_CRASHES} crashes at start-up; save the policy again to retry",
        )
    }

    fun reportCrashGuardArmed() {
        audit.record(AuditLevel.OFF, Category.SYSTEM, "hook:${Feature.CRASH_GUARD.name}", Mode.ALLOW, AuditAction.HOOK_INSTALLED, Outcome.SUCCEEDED, "armed")
    }

    private inline fun install(feature: Feature, block: () -> String) {
        try {
            val detail = block()
            audit.record(AuditLevel.OFF, Category.SYSTEM, "hook:${feature.name}", Mode.ALLOW, AuditAction.HOOK_INSTALLED, Outcome.SUCCEEDED, detail)
        } catch (t: Throwable) {
            HookLog.w("${feature.name} hooks unavailable in $packageName", t)
            audit.record(AuditLevel.OFF, Category.SYSTEM, "hook:${feature.name}", Mode.ALLOW, AuditAction.HOOK_FAILED, Outcome.FAILED, t.toString().take(200))
        }
    }

    fun record(policy: EffectivePolicy, category: Category, api: String, mode: Mode, action: AuditAction, outcome: Outcome, detail: String = "") {
        audit.record(policy.auditLevel, category, api, mode, action, outcome, detail)
    }

    fun onHookError(feature: Feature, api: String, t: Throwable) {
        HookLog.limited("${feature.name}:$api", "$api hook failed in $packageName; original behavior kept", t)
        audit.record(AuditLevel.OFF, feature.category, api, Mode.ALLOW, AuditAction.HOOK_ERROR, Outcome.FAILED, t.javaClass.simpleName)
    }

    /** True unless the app is known to lack both location permissions. */
    fun hasLocationPermission(): Boolean {
        val app = AppContext.currentApplication() ?: return true
        return app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
