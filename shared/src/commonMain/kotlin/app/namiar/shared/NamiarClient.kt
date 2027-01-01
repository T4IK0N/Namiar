package app.namiar.shared

import app.namiar.protocol.*
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.pingInterval
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.delete
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds

class NamiarClient(private val store: KeyValueStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val http = HttpClient {
        install(ContentNegotiation) { json(json) }
        install(WebSockets) { pingInterval = 20.seconds }
        install(HttpTimeout) { connectTimeoutMillis = 10_000 }
        expectSuccess = true
    }

    private fun base() = (store.get("serverUrl") ?: error("Brak adresu serwera")).trimEnd('/')
    private fun HttpRequestBuilder.auth() { store.get("token")?.let { bearerAuth(it) } }

    val isRegistered: Boolean get() = store.get("token") != null

    suspend fun register(serverUrl: String, name: String) {
        store.put("serverUrl", serverUrl.trim())
        val r: RegisterResponse = http.post("${base()}/v1/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(name))
        }.body()
        store.put("token", r.token)
        store.put("userId", r.userId)
        store.put("name", name)
    }

    suspend fun circles(): List<CircleDto> = http.get("${base()}/v1/circles") { auth() }.body()

    suspend fun createCircle(name: String): CircleDto = http.post("${base()}/v1/circles") {
        auth(); contentType(ContentType.Application.Json); setBody(CreateCircleRequest(name))
    }.body()

    suspend fun joinCircle(code: String): CircleDto = http.post("${base()}/v1/circles/join") {
        auth(); contentType(ContentType.Application.Json); setBody(JoinCircleRequest(code))
    }.body()

    suspend fun renameMe(name: String) {
        http.patch("${base()}/v1/me") { auth(); contentType(ContentType.Application.Json); setBody(RegisterRequest(name)) }
        store.put("name", name)
    }

    suspend fun renameCircle(id: String, name: String) {
        http.patch("${base()}/v1/circles/$id") { auth(); contentType(ContentType.Application.Json); setBody(CreateCircleRequest(name)) }
    }

    suspend fun leaveCircle(id: String) {
        http.delete("${base()}/v1/circles/$id/membership") { auth() }
    }

    suspend fun members(circleId: String): List<MemberLocation> =
        http.get("${base()}/v1/circles/$circleId/members") { auth() }.body()

    suspend fun history(circleId: String, userId: String): List<Trip> =
        http.get("${base()}/v1/circles/$circleId/members/$userId/history") { auth() }.body()

    suspend fun status(sharing: Boolean) {
        http.post("${base()}/v1/status") { auth(); contentType(ContentType.Application.Json); setBody(StatusRequest(sharing)) }
    }

    suspend fun upload(points: List<LocationPoint>): UploadResponse =
        http.post("${base()}/v1/locations") {
            auth(); contentType(ContentType.Application.Json); setBody(UploadBatch(points))
        }.body()

    fun liveUpdates(): Flow<MemberLocation> = flow {
        val wsBase = base().replaceFirst("http", "ws")
        val session = http.webSocketSession("$wsBase/v1/live") { auth() }
        try {
            for (frame in session.incoming) {
                if (frame is Frame.Text) emit(json.decodeFromString<MemberLocation>(frame.readText()))
            }
        } finally {
            withContext(NonCancellable) { session.close() }
        }
    }
}
