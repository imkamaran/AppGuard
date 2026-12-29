package io.github.imkamaran.appguard.policy

/**
 * A validated synthetic location. The Android-specific [android.location.Location] is built from
 * this inside the hooked process; keeping the numbers here keeps them unit-testable on the JVM.
 */
data class LocationSpec(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val altitudeMeters: Double?,
    val jitterMeters: Float = 0f,
) {
    companion object {
        const val DEFAULT_ACCURACY_M = 10f
        const val MIN_ACCURACY_M = 0.1f
        const val MAX_ACCURACY_M = 10_000f
        const val MIN_ALTITUDE_M = -500.0
        const val MAX_ALTITUDE_M = 10_000.0
        const val MAX_JITTER_M = 200f

        /** @return the spec, or the list of problems that make the input unusable */
        fun from(policy: LocationPolicy): Validated<LocationSpec> {
            val errors = validate(policy.latitude, policy.longitude, policy.accuracyMeters, policy.altitudeMeters, policy.jitterMeters)
            if (errors.isNotEmpty()) return Validated.Invalid(errors)
            return Validated.Valid(
                LocationSpec(
                    latitude = policy.latitude,
                    longitude = policy.longitude,
                    accuracyMeters = policy.accuracyMeters ?: DEFAULT_ACCURACY_M,
                    altitudeMeters = policy.altitudeMeters,
                    jitterMeters = policy.jitterMeters.coerceIn(0f, MAX_JITTER_M),
                ),
            )
        }

        fun validate(
            latitude: Double,
            longitude: Double,
            accuracy: Float?,
            altitude: Double?,
            jitterMeters: Float = 0f,
        ): List<String> {
            val errors = mutableListOf<String>()
            if (!latitude.isFinite() || latitude < -90.0 || latitude > 90.0) {
                errors += "Latitude must be between -90 and 90."
            }
            if (!longitude.isFinite() || longitude < -180.0 || longitude > 180.0) {
                errors += "Longitude must be between -180 and 180."
            }
            if (accuracy != null && (!accuracy.isFinite() || accuracy < MIN_ACCURACY_M || accuracy > MAX_ACCURACY_M)) {
                errors += "Accuracy must be between $MIN_ACCURACY_M and ${MAX_ACCURACY_M.toInt()} meters."
            }
            if (altitude != null && (!altitude.isFinite() || altitude < MIN_ALTITUDE_M || altitude > MAX_ALTITUDE_M)) {
                errors += "Altitude must be between ${MIN_ALTITUDE_M.toInt()} and ${MAX_ALTITUDE_M.toInt()} meters."
            }
            if (!jitterMeters.isFinite() || jitterMeters < 0f || jitterMeters > MAX_JITTER_M) {
                errors += "Jitter must be between 0 and ${MAX_JITTER_M.toInt()} meters."
            }
            return errors
        }

        /** Parses user text such as "51.5007, -0.1246"; returns null when it is not two numbers. */
        fun parsePair(text: String): Pair<Double, Double>? {
            val parts = text.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size != 2) return null
            val lat = parts[0].toDoubleOrNull() ?: return null
            val lon = parts[1].toDoubleOrNull() ?: return null
            return lat to lon
        }
    }
}

/** Curated offline location presets so users can pick a city without network permission. */
object LocationPresets {
    val ALL: List<SavedLocation> = listOf(
        SavedLocation("preset.london", "London", 51.5074, -0.1278, 12f, 15.0),
        SavedLocation("preset.nyc", "New York", 40.7580, -73.9855, 10f, 12.0),
        SavedLocation("preset.sf", "San Francisco", 37.7749, -122.4194, 12f, 16.0),
        SavedLocation("preset.paris", "Paris", 48.8584, 2.2945, 12f, 35.0),
        SavedLocation("preset.berlin", "Berlin", 52.5200, 13.4050, 14f, 34.0),
        SavedLocation("preset.tokyo", "Tokyo", 35.6762, 139.6503, 10f, 40.0),
        SavedLocation("preset.singapore", "Singapore", 1.3521, 103.8198, 12f, 15.0),
        SavedLocation("preset.sydney", "Sydney", -33.8688, 151.2093, 12f, 19.0),
        SavedLocation("preset.toronto", "Toronto", 43.6532, -79.3832, 12f, 76.0),
        SavedLocation("preset.dubai", "Dubai", 25.2048, 55.2708, 15f, 5.0),
    )
}

sealed interface Validated<out T> {
    data class Valid<T>(val value: T) : Validated<T>
    data class Invalid(val errors: List<String>) : Validated<Nothing>
}
