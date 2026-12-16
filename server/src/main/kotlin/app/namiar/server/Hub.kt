package app.namiar.server

import app.namiar.protocol.MemberLocation
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

class LiveSub(val viewerId: String, val peers: Set<String>, val session: WebSocketSession)

// holds, who is currently viewing the map (WebSocket) and whose location,
// this way, the phone receives the 'liveRequested' flag in response to the upload
// and only sends live points when someone is actually watching.
class LiveHub {
    private val json = Json { encodeDefaults = true }
    private val byPeer = ConcurrentHashMap<String, MutableSet<LiveSub>>()

    fun register(viewerId: String, peers: Set<String>, session: WebSocketSession): LiveSub {
        val all = peers + viewerId   // widz słucha też samego siebie
        val sub = LiveSub(viewerId, all, session)
        all.forEach { byPeer.computeIfAbsent(it) { ConcurrentHashMap.newKeySet() }.add(sub) }
        return sub
    }

    fun unregister(sub: LiveSub) {
        sub.peers.forEach { p ->
            byPeer[p]?.let { set ->
                set.remove(sub)
                if (set.isEmpty()) byPeer.remove(p, set)
            }
        }
    }

    fun isWatched(userId: String): Boolean = byPeer[userId]?.isNotEmpty() == true

    suspend fun publish(msg: MemberLocation) {
        val subs = byPeer[msg.userId] ?: return
        val text = json.encodeToString(msg)
        subs.forEach { runCatching { it.session.send(Frame.Text(text)) } }
    }
}
