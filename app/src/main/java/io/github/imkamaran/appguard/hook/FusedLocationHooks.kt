package io.github.imkamaran.appguard.hook

import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import android.os.Parcel
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import io.github.imkamaran.appguard.policy.Redact
import java.lang.reflect.Modifier

/**
 * Google Play services location (FusedLocationProviderClient).
 *
 * The client library lives in the app, is usually renamed by the app's build, and talks to Play
 * services over private binder interfaces, so it cannot be hooked by name. Every fix it delivers
 * (getLastLocation, getCurrentLocation, LocationResult in callbacks and PendingIntents) is however
 * an android.location.Location unmarshalled in this process by the framework's Location.CREATOR.
 * Simulate rewrites those fixes as they are created. Restrict refuses the Play services location
 * binding ([ServiceBindHooks]).
 *
 * The parcel hook shares [LocationHooks.depth], so fixes unmarshalled inside a LocationManager call
 * are left to that call's own hook.
 */
internal object FusedLocationHooks {
    fun install(rt: HookRuntime): String {
        val creator = Location.CREATOR.javaClass
        val method = creator.declaredMethods.firstOrNull {
            it.name == "createFromParcel" && !it.isBridge && !Modifier.isAbstract(it.modifiers) &&
                it.parameterTypes.contentEquals(arrayOf(Parcel::class.java))
        } ?: error("Location.CREATOR.createFromParcel not found in ${creator.name}")
        hookMethod(rt.xposed, method, "Location.CREATOR.createFromParcel", FromParcel(rt))
        return "hooked ${creator.name}.createFromParcel; " + ServiceBindHooks.ensureInstalled(rt)
    }

    private class FromParcel(rt: HookRuntime) : GuardedHook(rt, Feature.FUSED_LOCATION, LocationHooks.depth) {
        override val hasAfter: Boolean get() = true

        override fun after(call: MethodCall, policy: EffectivePolicy) {
            if (policy.location != Mode.SIMULATE || call.hasThrowable) return
            val fix = call.result as? Location ?: return
            val spec = policy.locationSpec ?: return
            SyntheticLocation.overwrite(runtime, fix, spec)
            runtime.record(
                policy, Category.LOCATION, "Location (received over IPC)", Mode.SIMULATE, AuditAction.SIMULATED, Outcome.SUCCEEDED,
                "fix " + Redact.coordinates(spec.latitude, spec.longitude, policy.redact),
            )
        }
    }
}

/**
 * android.location.Geocoder. Lookups are recorded; Restrict returns no addresses. In Simulate a
 * reverse lookup of coordinates far from the simulated position (real coordinates that leaked
 * through another path) is redirected to the simulated position, so it cannot resolve to the
 * device's real address.
 */
internal object GeocoderHooks {
    private val depth = ThreadLocal<IntArray>()
    private const val REDIRECT_DISTANCE_M = 2_000f

    fun install(rt: HookRuntime): String {
        val g = Geocoder::class.java
        val counts = linkedMapOf(
            "getFromLocation" to hookAllDeclared(rt.xposed, g, "getFromLocation", Lookup(rt, reverse = true)),
            "getFromLocationName" to hookAllDeclared(rt.xposed, g, "getFromLocationName", Lookup(rt, reverse = false)),
        )
        check(counts.getValue("getFromLocation") > 0) { "Geocoder.getFromLocation not found" }
        return "overloads hooked: " + counts.entries.joinToString { "${it.key}=${it.value}" }
    }

    private class Lookup(rt: HookRuntime, private val reverse: Boolean) : GuardedHook(rt, Feature.GEOCODER, depth) {
        private val api = if (reverse) "Geocoder.getFromLocation" else "Geocoder.getFromLocationName"

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            when (policy.location) {
                Mode.RESTRICT -> {
                    val listener = call.args.lastOrNull()
                    if (Build.VERSION.SDK_INT >= 33 && listener is Geocoder.GeocodeListener) {
                        SimulatedUpdates.post { listener.onGeocode(emptyList()) }
                    }
                    call.result = if (call.method.let { it is java.lang.reflect.Method && it.returnType == Void.TYPE }) null else ArrayList<Address>()
                    runtime.record(policy, Category.LOCATION, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "returned no addresses")
                }
                Mode.SIMULATE -> {
                    val spec = policy.locationSpec
                    val lat = call.args.getOrNull(0) as? Double
                    val lon = call.args.getOrNull(1) as? Double
                    if (reverse && spec != null && lat != null && lon != null) {
                        val d = FloatArray(1)
                        Location.distanceBetween(lat, lon, spec.latitude, spec.longitude, d)
                        if (d[0] > REDIRECT_DISTANCE_M) {
                            call.setArg(0, spec.latitude)
                            call.setArg(1, spec.longitude)
                            runtime.record(policy, Category.LOCATION, api, Mode.SIMULATE, AuditAction.SIMULATED, Outcome.SUCCEEDED, "lookup ${d[0].toInt() / 1000} km away redirected to simulated position")
                            return
                        }
                    }
                    runtime.record(policy, Category.LOCATION, api, Mode.SIMULATE, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                }
                else -> runtime.record(policy, Category.LOCATION, api, policy.location, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
            }
        }
    }
}
