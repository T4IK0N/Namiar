package app.namiar.server

import app.namiar.protocol.*
import kotlin.math.*

private const val STOP_MS = 5 * 60_000L // this long in one place (or without points) ends a trip
private const val STOP_RADIUS_M = 60.0
private const val MIN_TRIP_M = 200.0 // shorter ones are GPS noise
private const val MAX_PATH = 100

private fun meters(a: LocationPoint, b: LocationPoint): Double {
    val x = Math.toRadians(b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
    val y = Math.toRadians(b.lat - a.lat)
    return sqrt(x * x + y * y) * 6_371_000
}

// points must be sorted by ts
fun buildTrips(points: List<LocationPoint>): List<Trip> {
    val trips = mutableListOf<Trip>()
    var cur = mutableListOf<LocationPoint>()
    var anchor = 0 // index in cur of the last real movement

    fun close() {
        val last = cur.lastOrNull() ?: return
        val part = if (last.ts - cur[anchor].ts >= STOP_MS) cur.subList(0, anchor + 1) else cur
        toTrip(part)?.let(trips::add)
    }

    for (p in points) {
        val last = cur.lastOrNull()
        if (last == null) { cur.add(p); continue }
        val moved = meters(cur[anchor], p) > STOP_RADIUS_M
        if (p.ts - last.ts > STOP_MS) {
            // GPS was asleep: the new trip starts where the previous one stopped (geofence exit)
            close()
            cur = if (meters(last, p) < 500) mutableListOf(last.copy(ts = p.ts, speed = 0f), p) else mutableListOf(p)
            anchor = cur.lastIndex
        } else if (moved && last.ts - cur[anchor].ts >= STOP_MS) {
            close()
            cur = mutableListOf(last, p)
            anchor = 1
        } else {
            cur.add(p)
            if (moved) anchor = cur.lastIndex
        }
    }
    close()
    return trips
}

private fun toTrip(pts: List<LocationPoint>): Trip? {
    if (pts.size < 2) return null
    val total = pts.zipWithNext { a, b -> meters(a, b) }.sum()
    if (total < MIN_TRIP_M) return null
    val step = max(20.0, total / MAX_PATH)
    val kept = mutableListOf(pts.first())
    pts.forEach { if (meters(kept.last(), it) >= step) kept.add(it) }
    if (kept.last() != pts.last()) kept.add(pts.last())
    return Trip(
        startTs = pts.first().ts,
        endTs = pts.last().ts,
        distanceM = total.roundToInt(),
        maxSpeed = pts.maxOf { it.speed },
        driving = pts.count { it.activity == Activity.DRIVING } >= 3,
        path = kept.map { PathPoint(it.lat, it.lon) },
    )
}
