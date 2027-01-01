package app.namiar.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.namiar.NamiarApp
import app.namiar.protocol.CircleDto
import app.namiar.protocol.MemberLocation
import app.namiar.protocol.Trip
import app.namiar.tracking.TrackingService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// trips == null while loading
data class HistoryState(val member: MemberLocation, val trips: List<Trip>? = null, val error: String? = null)

data class UiState(
    val history: HistoryState? = null,
    val registered: Boolean = false,
    val serverUrl: String = "",
    val circles: List<CircleDto> = emptyList(),
    val selected: CircleDto? = null,
    val members: List<MemberLocation> = emptyList(),
    val sharing: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val na = application as NamiarApp
    private val client = na.client

    private val _state = MutableStateFlow(
        UiState(
            registered = client.isRegistered,
            serverUrl = na.store.get("serverUrl") ?: "",
            sharing = na.store.get("sharing") == "1",
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var liveJob: Job? = null
    private var foreground = false

    init { if (client.isRegistered) launchSafe { loadCircles() } }

    private fun launchSafe(block: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(busy = true, error = null) }
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "Błąd") }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    fun register(url: String, name: String) = launchSafe {
        client.register(url, name.trim())
        _state.update { it.copy(registered = true) }
        loadCircles()
    }

    private suspend fun loadCircles(selectId: String? = null) {
        val cs = client.circles()
        _state.update { st ->
            val keep = selectId ?: st.selected?.id
            val sel = cs.find { it.id == keep } ?: cs.firstOrNull()
            st.copy(circles = cs, selected = sel, members = if (sel?.id == st.selected?.id) st.members else emptyList())
        }
        restartWatching()
    }

    fun createCircle(name: String) = launchSafe { loadCircles(client.createCircle(name.trim()).id) }
    fun joinCircle(code: String) = launchSafe { loadCircles(client.joinCircle(code).id) }

    val myName: String get() = na.store.get("name") ?: ""
    fun renameMe(name: String) = launchSafe { client.renameMe(name.trim()); loadCircles() }
    fun renameCircle(id: String, name: String) = launchSafe { client.renameCircle(id, name.trim()); loadCircles() }
    fun leaveCircle(id: String) = launchSafe { client.leaveCircle(id); loadCircles() }

    private var historyJob: Job? = null

    // fetched only on demand, never polled
    fun openHistory(member: MemberLocation) {
        val circle = _state.value.selected ?: return
        historyJob?.cancel()
        _state.update { it.copy(history = HistoryState(member)) }
        historyJob = viewModelScope.launch {
            val result = try {
                HistoryState(member, client.history(circle.id, member.userId).sortedByDescending { it.startTs })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                HistoryState(member, error = "Nie udało się pobrać historii.")
            }
            _state.update { it.copy(history = result) }
        }
    }

    fun closeHistory() {
        historyJob?.cancel()
        _state.update { it.copy(history = null) }
    }

    fun select(c: CircleDto) {
        _state.update { it.copy(selected = c, members = emptyList()) }
        restartWatching()
    }

    fun onForeground() { foreground = true; restartWatching() }
    fun onBackground() { foreground = false; liveJob?.cancel() }

    private fun restartWatching() {
        liveJob?.cancel()
        val circle = _state.value.selected ?: return
        if (!foreground) return
        liveJob = viewModelScope.launch {
            while (isActive) {
                // reloaded on every (re)connect: the server drops the socket when a circle changes
                try {
                    val cs = client.circles()
                    val members = client.members(circle.id)
                    _state.update { st ->
                        st.copy(circles = cs, selected = cs.find { it.id == circle.id } ?: st.selected, members = members)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
                try {
                    client.liveUpdates().collect { m ->
                        _state.update { st ->
                            if (st.members.none { it.userId == m.userId }) st
                            else st.copy(members = st.members.map { if (it.userId == m.userId) m else it })
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
                delay(3_000)
            }
        }
    }

    fun setSharing(on: Boolean) {
        na.store.put("sharing", if (on) "1" else "0")
        _state.update { it.copy(sharing = on) }
        val intent = Intent(na, TrackingService::class.java)
        if (on) ContextCompat.startForegroundService(na, intent)
        else na.startService(intent.setAction(TrackingService.ACTION_STOP))
    }
}
