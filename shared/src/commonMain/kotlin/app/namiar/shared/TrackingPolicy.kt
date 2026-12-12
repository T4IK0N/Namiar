package app.namiar.shared

enum class TrackMode { DRIVING, WALKING, STILL }

data class RequestParams(val highAccuracy: Boolean, val intervalMs: Long, val minDistanceM: Float)

// entire battery optimization logic (iOS also)
object TrackingPolicy {
    const val ANCHOR_RADIUS_M = 40f // within this radius we consider ourselves standing still
    const val IDLE_AFTER_MS = 3 * 60_000L // after so many minutes of motionlessness, we turn off the GPS and wait for the geofence
    const val GEOFENCE_RADIUS_M = 100f
    const val FLUSH_INTERVAL_MS = 30_000L // package sending when no one is watching
    const val MAX_ACCURACY_M = 60f

    fun next(current: TrackMode, speedMps: Float): TrackMode = when {
        speedMps >= 5.5f -> TrackMode.DRIVING
        current == TrackMode.DRIVING && speedMps >= 3f -> TrackMode.DRIVING
        speedMps >= 1.0f -> TrackMode.WALKING
        current == TrackMode.WALKING && speedMps >= 0.6f -> TrackMode.WALKING
        else -> TrackMode.STILL
    }

    fun paramsFor(mode: TrackMode, canIdle: Boolean): RequestParams = when (mode) {
        TrackMode.DRIVING -> RequestParams(highAccuracy = true, intervalMs = 4_000, minDistanceM = 25f)
        TrackMode.WALKING -> RequestParams(highAccuracy = false, intervalMs = 10_000, minDistanceM = 10f)
        TrackMode.STILL -> RequestParams(highAccuracy = false, intervalMs = if (canIdle) 20_000 else 60_000, minDistanceM = 15f)
    }

    // GNSS noise: speeds below ~1m/s are a stop
    fun cleanSpeed(raw: Float): Float = if (raw < 1.0f) 0f else raw
}
