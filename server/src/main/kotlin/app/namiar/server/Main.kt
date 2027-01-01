package app.namiar.server

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respondText
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.Date
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

fun env(name: String, default: String? = null): String =
    System.getenv(name) ?: default ?: error("Brak zmiennej środowiskowej $name")

fun main() {
    val port = env("PORT", "8080").toInt()
    embeddedServer(Netty, port = port, host = "0.0.0.0") { module() }.start(wait = true)
}

fun Application.module() {
    val secret = env("JWT_SECRET")
    require(secret.length >= 32) { "JWT_SECRET musi mieć min. 32 znaki" }
    val algorithm = Algorithm.HMAC256(secret)
    val retentionDays = env("RETENTION_DAYS", "7").toLong().coerceIn(1, 7)

    Db.init(
        url = env("DB_URL", "jdbc:postgresql://db:5432/namiar"),
        user = env("DB_USER", "namiar"),
        password = env("DB_PASSWORD"),
    )

    val hub = LiveHub()

    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
    }
    install(WebSockets) {
        pingPeriod = 25.seconds
        timeout = 60.seconds
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ -> call.respondText("bad request", status = HttpStatusCode.BadRequest) }
        exception<IllegalArgumentException> { call, e ->
            call.respondText(e.message ?: "bad request", status = HttpStatusCode.BadRequest)
        }
        exception<Throwable> { call, e ->
            call.application.log.error("Unhandled", e)
            call.respondText("error", status = HttpStatusCode.InternalServerError)
        }
    }
    install(Authentication) {
        jwt("auth") {
            verifier(JWT.require(algorithm).withIssuer("namiar").build())
            validate { cred ->
                val sub = cred.payload.subject
                if (sub != null && Repo.userExists(sub)) JWTPrincipal(cred.payload) else null
            }
        }
    }

    val issueToken: (String) -> String = { userId ->
        JWT.create()
            .withIssuer("namiar")
            .withSubject(userId)
            .withExpiresAt(Date(System.currentTimeMillis() + 365L * 24 * 3600 * 1000))
            .sign(algorithm)
    }

    routing { apiRoutes(hub, issueToken) }

    launch {
        while (true) {
            runCatching { Repo.deleteOlderThan(System.currentTimeMillis() - retentionDays * 24 * 3600 * 1000) }
            delay(6.hours)
        }
    }
}
