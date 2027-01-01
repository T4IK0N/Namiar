package app.namiar.protocol

import kotlinx.serialization.Serializable

@Serializable data class RegisterRequest(val name: String)
@Serializable data class RegisterResponse(val userId: String, val token: String)

@Serializable data class CreateCircleRequest(val name: String)
@Serializable data class JoinCircleRequest(val inviteCode: String)
@Serializable data class CircleDto(val id: String, val name: String, val inviteCode: String, val ownerId: String? = null)

@Serializable
enum class Activity { STILL, WALKING, DRIVING, UNKNOWN }

// speed in m/s, bearing in degrees, accuracy in meters, battery 0-100 (-1 = none)
@Serializable
data class LocationPoint(
    val ts: Long,
    val lat: Double,
    val lon: Double,
    val speed: Float = 0f,
    val bearing: Float = 0f,
    val accuracy: Float = 0f,
    val battery: Int = -1,
    val activity: Activity = Activity.UNKNOWN,
)

@Serializable data class UploadBatch(val points: List<LocationPoint>)

// liveRequested - someone is watching the map, so dont send points immediately
@Serializable data class UploadResponse(val liveRequested: Boolean)

@Serializable data class MemberLocation(val userId: String, val name: String, val point: LocationPoint?,
    val sharing: Boolean = true,
    val seenAt: Long? = null, // server time of the last contact from the phone
)

@Serializable data class StatusRequest(val sharing: Boolean)

// one block of movement; path is simplified and holds only what the thumbnail needs
@Serializable data class PathPoint(val lat: Double, val lon: Double)

@Serializable
data class Trip(
    val startTs: Long,
    val endTs: Long,
    val distanceM: Int,
    val maxSpeed: Float, // m/s
    val driving: Boolean,
    val path: List<PathPoint>,
)
