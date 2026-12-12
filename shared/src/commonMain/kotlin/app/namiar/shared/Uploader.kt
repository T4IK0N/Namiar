package app.namiar.shared

import app.namiar.protocol.LocationPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// buffer points in memory (when no network)
// TODO: SQLDelight to survive the process restart.
class PointBuffer(private val cap: Int = 5000) {
    private val mutex = Mutex()
    private val items = ArrayDeque<LocationPoint>()

    suspend fun add(p: LocationPoint) = mutex.withLock {
        if (items.size >= cap) items.removeFirst()
        items.addLast(p)
    }

    suspend fun peek(max: Int): List<LocationPoint> = mutex.withLock { items.take(max) }
    suspend fun drop(n: Int) = mutex.withLock { repeat(n) { if (items.isNotEmpty()) items.removeFirst() } }
    suspend fun size(): Int = mutex.withLock { items.size }
}

class Uploader(private val client: NamiarClient, private val buffer: PointBuffer) {
    private val flushMutex = Mutex()

    // server's last response: is someone watching?
    var liveRequested: Boolean = false
        private set

    suspend fun flush(): Boolean = flushMutex.withLock {
        val batch = buffer.peek(200)
        if (batch.isEmpty()) return@withLock true
        try {
            val r = client.upload(batch)
            buffer.drop(batch.size)
            liveRequested = r.liveRequested
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
