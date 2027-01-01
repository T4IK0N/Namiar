package app.namiar.server

import app.namiar.protocol.*
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.patch
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.websocket.webSocket

private val ApplicationCall.uid: String
    get() = principal<JWTPrincipal>()!!.payload.subject

fun Route.apiRoutes(hub: LiveHub, issueToken: (String) -> String) {
    get("/health") { call.respondText("ok") }

    post("/v1/register") {
        val req = call.receive<RegisterRequest>()
        val name = req.name.trim()
        require(name.isNotEmpty() && name.length <= 64) { "Nieprawidłowe imię" }
        val id = Repo.createUser(name)
        call.respond(RegisterResponse(id, issueToken(id)))
    }

    authenticate("auth") {
        get("/v1/circles") { call.respond(Repo.circlesOf(call.uid)) }

        post("/v1/circles") {
            val req = call.receive<CreateCircleRequest>()
            val name = req.name.trim()
            require(name.isNotEmpty() && name.length <= 64) { "Nieprawidłowa nazwa" }
            call.respond(Repo.createCircle(call.uid, name))
        }

        post("/v1/circles/join") {
            val req = call.receive<JoinCircleRequest>()
            val circle = Repo.joinCircle(call.uid, req.inviteCode)
            if (circle == null) call.respondText("Nie ma takiego kodu", status = HttpStatusCode.NotFound)
            else {
                hub.reconnect(Repo.peersOf(call.uid))
                call.respond(circle)
            }
        }

        patch("/v1/me") {
            val name = call.receive<RegisterRequest>().name.trim()
            require(name.isNotEmpty() && name.length <= 64) { "Nieprawidłowe imię" }
            Repo.renameUser(call.uid, name)
            hub.reconnect(Repo.peersOf(call.uid) + call.uid)
            call.respond(HttpStatusCode.NoContent)
        }

        patch("/v1/circles/{id}") {
            val cid = call.parameters["id"] ?: return@patch call.respond(HttpStatusCode.BadRequest)
            val name = call.receive<CreateCircleRequest>().name.trim()
            require(name.isNotEmpty() && name.length <= 64) { "Nieprawidłowa nazwa" }
            if (!Repo.renameCircle(call.uid, cid, name)) return@patch call.respond(HttpStatusCode.Forbidden)
            hub.reconnect(Repo.peersOf(call.uid) + call.uid)
            call.respond(HttpStatusCode.NoContent)
        }

        delete("/v1/circles/{id}/membership") {
            val cid = call.parameters["id"] ?: return@delete call.respond(HttpStatusCode.BadRequest)
            if (!Repo.isMember(call.uid, cid)) return@delete call.respond(HttpStatusCode.Forbidden)
            val affected = Repo.peersOf(call.uid) + call.uid // collected before leaving
            Repo.leaveCircle(call.uid, cid)
            hub.reconnect(affected)
            call.respond(HttpStatusCode.NoContent)
        }

        get("/v1/circles/{id}/members") {
            val cid = call.parameters["id"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            if (!Repo.isMember(call.uid, cid)) return@get call.respond(HttpStatusCode.Forbidden)
            call.respond(Repo.membersWithLast(cid))
        }

        get("/v1/circles/{id}/members/{userId}/history") {
            val cid = call.parameters["id"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            val target = call.parameters["userId"] ?: return@get call.respond(HttpStatusCode.BadRequest)
            if (!Repo.isMember(call.uid, cid) || !Repo.isMember(target, cid)) {
                return@get call.respond(HttpStatusCode.Forbidden)
            }
            val since = System.currentTimeMillis() - 7 * 24 * 3600 * 1000L
            call.respond(buildTrips(Repo.history(target, since)))
        }

        post("/v1/locations") {
            val uid = call.uid
            val now = System.currentTimeMillis()
            val points = call.receive<UploadBatch>().points
                .filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 && it.ts <= now + 60_000 }
                .take(500)
            if (points.isNotEmpty()) {
                Repo.saveLocations(uid, points)
                hub.publish(Repo.touch(uid, true))
            }
            call.respond(UploadResponse(liveRequested = hub.isWatched(uid)))
        }

        // heartbeat without GPS, and the "sharing off" signal
        post("/v1/status") {
            hub.publish(Repo.touch(call.uid, call.receive<StatusRequest>().sharing))
            call.respond(HttpStatusCode.NoContent)
        }

        webSocket("/v1/live") {
            val uid = call.uid
            val sub = hub.register(uid, Repo.peersOf(uid), this)
            try {
                for (frame in incoming) { /* the client is not sending anything; we are waiting for disconnection */ }
            } finally {
                hub.unregister(sub)
            }
        }
    }
}
