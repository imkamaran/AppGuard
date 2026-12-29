package io.github.imkamaran.appguard.policy

import java.util.Random
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/** A built-in, offline coordinate preset for the location editor. */
data class CityPreset(val id: String, val label: String, val latitude: Double, val longitude: Double, val altitudeMeters: Double)

object CityPresets {
    val ALL: List<CityPreset> = listOf(
        CityPreset("london", "London", 51.5074, -0.1278, 15.0),
        CityPreset("new_york", "New York", 40.7580, -73.9855, 12.0),
        CityPreset("los_angeles", "Los Angeles", 34.0522, -118.2437, 89.0),
        CityPreset("chicago", "Chicago", 41.8781, -87.6298, 181.0),
        CityPreset("toronto", "Toronto", 43.6532, -79.3832, 76.0),
        CityPreset("sao_paulo", "São Paulo", -23.5505, -46.6333, 760.0),
        CityPreset("paris", "Paris", 48.8566, 2.3522, 35.0),
        CityPreset("berlin", "Berlin", 52.5200, 13.4050, 34.0),
        CityPreset("madrid", "Madrid", 40.4168, -3.7038, 657.0),
        CityPreset("rome", "Rome", 41.9028, 12.4964, 21.0),
        CityPreset("amsterdam", "Amsterdam", 52.3676, 4.9041, 2.0),
        CityPreset("istanbul", "Istanbul", 41.0082, 28.9784, 39.0),
        CityPreset("dubai", "Dubai", 25.2048, 55.2708, 5.0),
        CityPreset("mumbai", "Mumbai", 19.0760, 72.8777, 14.0),
        CityPreset("singapore", "Singapore", 1.3521, 103.8198, 15.0),
        CityPreset("hong_kong", "Hong Kong", 22.3193, 114.1694, 32.0),
        CityPreset("seoul", "Seoul", 37.5665, 126.9780, 38.0),
        CityPreset("tokyo", "Tokyo", 35.6762, 139.6503, 40.0),
        CityPreset("sydney", "Sydney", -33.8688, 151.2093, 58.0),
    )

    fun byId(id: String): CityPreset? = ALL.firstOrNull { it.id == id }
}

object SavedLocations {
    const val MAX = 100
    const val MAX_LABEL = 40

    /** Drops entries with invalid coordinates or duplicate ids and trims labels; never throws. */
    fun sanitize(list: List<SavedLocation>): List<SavedLocation> = list
        .asSequence()
        .filter { LocationSpec.validate(it.latitude, it.longitude, it.accuracyMeters, it.altitudeMeters).isEmpty() }
        .distinctBy { it.id }
        .map { it.copy(label = it.label.trim().take(MAX_LABEL).ifEmpty { "Place" }) }
        .take(MAX)
        .toList()
}

/** One synthetic fix after [LocationJitter] moved it. */
data class JitteredFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val altitudeMeters: Double?,
    /** Degrees clockwise from north, or null when the fix did not move. */
    val bearingDegrees: Float?,
    val speedMetersPerSecond: Float,
)

/**
 * Natural-looking drift around the configured coordinates: a bounded random walk (each step a
 * fraction of [LocationSpec.jitterMeters], never leaving that radius) with accuracy and altitude
 * that fluctuate a little from fix to fix. A radius of 0 returns the configured values unchanged.
 *
 * Instances are stateful (the walk continues between fixes) and thread-safe.
 */
class LocationJitter(private val random: Random = Random()) {
    private var dx = 0.0
    private var dy = 0.0
    private var lastAt = 0L

    @Synchronized
    fun next(spec: LocationSpec, nowMs: Long = System.currentTimeMillis()): JitteredFix {
        val radius = spec.jitterMeters.toDouble()
        if (radius <= 0.0) {
            dx = 0.0
            dy = 0.0
            return JitteredFix(spec.latitude, spec.longitude, spec.accuracyMeters, spec.altitudeMeters, null, 0f)
        }
        val stepX = random.nextGaussian() * radius * STEP_FRACTION
        val stepY = random.nextGaussian() * radius * STEP_FRACTION
        var nx = dx + stepX
        var ny = dy + stepY
        val dist = sqrt(nx * nx + ny * ny)
        if (dist > radius) {
            // Reflect back inside the circle instead of sticking to its edge.
            val scale = (2 * radius - dist).coerceAtLeast(0.0) / dist
            nx *= scale
            ny *= scale
        }
        val moved = sqrt((nx - dx) * (nx - dx) + (ny - dy) * (ny - dy))
        val elapsedS = if (lastAt == 0L) 1.0 else max(0.5, (nowMs - lastAt) / 1000.0)
        val bearing = if (moved > 0.01) ((atan2(nx - dx, ny - dy) * 180 / PI + 360) % 360).toFloat() else null
        dx = nx
        dy = ny
        lastAt = nowMs

        val lat = spec.latitude + dy / METERS_PER_DEGREE
        val cosLat = cos(spec.latitude * PI / 180).coerceAtLeast(0.01)
        val lon = spec.longitude + dx / (METERS_PER_DEGREE * cosLat)
        val accuracy = (spec.accuracyMeters * (0.8 + random.nextDouble() * 0.45)).toFloat().coerceAtLeast(1f)
        val altitude = spec.altitudeMeters?.let { it + random.nextGaussian() * 1.5 }
        return JitteredFix(
            latitude = lat.coerceIn(-90.0, 90.0),
            longitude = ((lon + 540) % 360) - 180,
            accuracyMeters = accuracy,
            altitudeMeters = altitude,
            bearingDegrees = bearing,
            speedMetersPerSecond = (moved / elapsedS).toFloat().coerceAtMost(2f),
        )
    }

    private companion object {
        const val STEP_FRACTION = 0.15
        const val METERS_PER_DEGREE = 111_320.0
    }
}
