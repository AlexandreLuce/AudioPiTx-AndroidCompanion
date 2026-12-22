package fr.audiopitx.companion

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.audiopitx.companion.data.Discovery
import fr.audiopitx.companion.data.Found
import fr.audiopitx.companion.data.PiApi
import fr.audiopitx.companion.data.readable
import fr.audiopitx.companion.data.Server
import fr.audiopitx.companion.data.ServerStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Dernier relevé de /api/status d'un serveur. */
data class Probe(val status: JSONObject? = null, val error: String? = null, val loading: Boolean = true) {
    val online get() = status != null && error == null
}

data class ScanState(val running: Boolean = false, val done: Int = 0, val prefix: String? = null, val found: List<Found> = emptyList())

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ServerStore(app)

    private val _servers = MutableStateFlow(store.load())
    val servers: StateFlow<List<Server>> = _servers

    private val _probes = MutableStateFlow<Map<String, Probe>>(emptyMap())
    val probes: StateFlow<Map<String, Probe>> = _probes

    private val _scan = MutableStateFlow(ScanState())
    val scan: StateFlow<ScanState> = _scan
    private var scanJob: Job? = null

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun server(id: String) = _servers.value.firstOrNull { it.id == id }

    fun upsert(s: Server) {
        _servers.update { list -> if (list.any { it.id == s.id }) list.map { if (it.id == s.id) s else it } else list + s }
        store.save(_servers.value)
        viewModelScope.launch { refresh(s) }
    }

    fun remove(s: Server) {
        _servers.update { list -> list.filter { it.id != s.id } }
        _probes.update { it - s.id }
        store.save(_servers.value)
    }

    fun move(s: Server, delta: Int) {
        _servers.update { list ->
            val i = list.indexOfFirst { it.id == s.id }
            val j = (i + delta).coerceIn(0, list.lastIndex)
            if (i < 0 || i == j) list else list.toMutableList().apply { add(j, removeAt(i)) }
        }
        store.save(_servers.value)
    }

    /** Sondage de tous les serveurs, tant que l'écran d'accueil est affiché. */
    suspend fun pollLoop() {
        while (true) {
            refreshAll()
            delay(3000)
        }
    }

    suspend fun refreshAll() = coroutineScope { _servers.value.map { async { refresh(it) } }.awaitAll() }

    private suspend fun refresh(s: Server) {
        val p = try {
            Probe(PiApi(s).get("/api/status?log=0"), loading = false)      // sans le journal : plus léger pour le Pi
        } catch (e: Exception) {
            Probe(_probes.value[s.id]?.status, e.readable(), loading = false)
        }
        _probes.update { it + (s.id to p) }
    }

    /** Marche / arrêt du flux VBAN depuis la liste, sans ouvrir le serveur. */
    fun setVban(s: Server, on: Boolean) = viewModelScope.launch {
        try {
            PiApi(s).post("/api/vban", "enabled" to if (on) 1 else 0)
        } catch (e: Exception) {
            messages.tryEmit("VBAN : ${e.readable()}")
        }
        refresh(s)
    }

    fun startScan() {
        val prefix = Discovery.localPrefix(getApplication())
        if (prefix == null) {
            messages.tryEmit("Pas de réseau local : connectez le téléphone au Wi-Fi des émetteurs")
            return
        }
        scanJob?.cancel()
        _scan.value = ScanState(running = true, prefix = prefix)
        scanJob = viewModelScope.launch {
            Discovery.scan(prefix,
                onProgress = { n -> _scan.update { it.copy(done = n) } },
                onFound = { f -> _scan.update { it.copy(found = it.found + f) } })
            _scan.update { it.copy(running = false) }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        _scan.update { it.copy(running = false) }
    }
}
