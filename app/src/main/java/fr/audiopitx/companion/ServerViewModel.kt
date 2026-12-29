package fr.audiopitx.companion

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.audiopitx.companion.audio.ListenService
import fr.audiopitx.companion.audio.VbanPlayer
import fr.audiopitx.companion.data.ApiException
import fr.audiopitx.companion.data.PiApi
import fr.audiopitx.companion.data.readable
import fr.audiopitx.companion.data.Server
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

data class Meter(val peak: Float, val rms: Float, val clip: Boolean)

/** Relevé publié par audiopitx-emitter (20 fois par seconde via /api/level). */
data class Levels(
    val input: List<Meter>, val output: List<Meter>, val stall: Boolean, val vban: Boolean,
    val rate: Int, val bits: Int, val ch: Int, val packets: Long, val errors: Long, val xruns: Long, val eqSrc: String,
    val inGain: Double = 0.0,                   // gain d'entrée (émetteur 1.10 ou plus), déjà inclus dans « input »
    val bands: List<Float>? = null,             // niveau de sortie de chaque bande du 10 bandes, dBFS (émetteur 1.11)
    val pbands: List<Float>? = null,            // idem, bandes du paramétrique
    val bitperfect: Boolean? = null,            // sortie identique au bit près à la carte (moteur 2.1 ou plus)
    val fx: List<Boolean>? = null,              // écho, réverbération en calcul (traîne comprise ; moteur 2.3 ou plus)
    val dly: Boolean? = null,                   // délai analogique en calcul (répétitions comprises ; moteur 2.6 ou plus)
    val sirGate: Boolean? = null,               // sirène déclenchée (moteur 2.7 ou plus)
    val sirAct: Boolean? = null,                // sirène qui sonne encore (relâchement compris)
    val chipGate: Boolean? = null,              // son 8 bits maintenu (moteur 2.15 ou plus)
    val lim: Float? = null,                     // limiteur de sortie : réduction en dB (moteur 2.11) ; null : éteint
) {
    companion object {
        private fun meters(a: JSONArray?) = List(2) { i ->
            val m = a?.optJSONArray(i)
            Meter(m?.optDouble(0, -120.0)?.toFloat() ?: -120f, m?.optDouble(1, -120.0)?.toFloat() ?: -120f, (m?.optInt(2) ?: 0) > 0)
        }

        private fun list(a: JSONArray?) = a?.let { List(it.length()) { i -> it.optDouble(i, -120.0).toFloat() } }

        fun parse(o: JSONObject): Levels? = if (o.has("in")) Levels(
            meters(o.optJSONArray("in")), meters(o.optJSONArray("out")), o.optInt("stall") != 0, o.optInt("vban", 1) != 0,
            o.optInt("rate"), o.optInt("bits"), o.optInt("ch"), o.optLong("pk"), o.optLong("err"), o.optLong("xrun"),
            o.optString("eq_src"), o.optJSONObject("eq")?.optDouble("in_gain", 0.0) ?: 0.0,
            list(o.optJSONArray("bands")), list(o.optJSONArray("pbands")),
            if (o.has("bitperfect")) o.optInt("bitperfect") != 0 else null,
            o.optJSONArray("fx")?.let { a -> List(a.length()) { a.optInt(it) != 0 } },
            if (o.has("dly")) o.optInt("dly") != 0 else null,
            o.optJSONObject("eq")?.takeIf { it.has("sir_gate") }?.let { it.optInt("sir_gate") != 0 },
            o.optJSONObject("eq")?.takeIf { it.has("sir_act") }?.let { it.optInt("sir_act") != 0 },
            o.optJSONObject("eq")?.takeIf { it.has("chp_gate") }?.let { it.optInt("chp_gate") != 0 },
            if (o.optJSONObject("eq")?.optInt("lim_on") == 1) o.optDouble("lim", 0.0).toFloat() else null,
        ) else null
    }
}

/** Plugins de traitement qui gardent des préréglages (GET /api/console). */
private val PRESET_PLUGINS = listOf("echo", "peq", "eq10", "filter", "delay", "siren", "mixer")

class ServerViewModel(val server: Server, private val app: Context) : ViewModel() {
    val api = PiApi(server)

    private val _status = MutableStateFlow(Probe())
    val status: StateFlow<Probe> = _status

    private val _levels = MutableStateFlow<Levels?>(null)
    val levels: StateFlow<Levels?> = _levels
    private val _levelMsg = MutableStateFlow<String?>(null)
    val levelMsg: StateFlow<String?> = _levelMsg

    private val _eq = MutableStateFlow<Map<String, Double>?>(null)
    val eq: StateFlow<Map<String, Double>?> = _eq
    private val eqPending = mutableMapOf<String, Double>()
    private var eqJob: Job? = null
    private var eqTouched = 0L

    private val _plugins = MutableStateFlow<JSONObject?>(null)
    val plugins: StateFlow<JSONObject?> = _plugins

    /** Plugin Enregistreur (GET /api/console, page 2.15 ou plus) : null s'il n'est pas en marche. */
    private val _recorder = MutableStateFlow<JSONObject?>(null)
    val recorder: StateFlow<JSONObject?> = _recorder

    /** Plugins de traitement en marche (même relevé) : echo (page 2.25 ou plus), peq, eq10, filter (page 2.27 ou plus),
     *  avec leur état publié (préréglages). Absent : plugin arrêté. */
    private val _console = MutableStateFlow<Map<String, JSONObject>>(emptyMap())
    val console: StateFlow<Map<String, JSONObject>> = _console

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val player = VbanPlayer()

    init {
        // Service de premier plan pendant toute l'écoute : elle continue appli réduite ou écran éteint
        viewModelScope.launch {
            player.state.map { it.active }.distinctUntilChanged().drop(1).collect { on ->
                if (on) ListenService.start(app, player, "Écoute de ${server.label(_status.value.status?.optJSONObject("host")?.optString("hostname"))}",
                    "${server.host} · touchez pour ouvrir l'appli")
                else ListenService.stop(app, player)
            }
        }
    }

    // ------------------------------------------------------------ relevés

    suspend fun pollLoop() {
        while (true) {
            refresh()
            delay(2000)
        }
    }

    /** Journal de l'émetteur demandé avec le statut seulement quand il est affiché : sinon ?log=0 (page 2.25.0)
     *  évite au Pi un journalctl à chaque relevé. Les pages plus anciennes ignorent la chaîne de requête. */
    @Volatile var wantLog = false

    suspend fun refresh() {
        _status.value = try {
            Probe(api.get(if (wantLog) "/api/status" else "/api/status?log=0"), loading = false)
        } catch (e: Exception) {
            Probe(_status.value.status, e.readable(), loading = false)
        }
    }

    /** Niveaux en continu, reconnectés après une coupure ; bands : niveaux par bande des égaliseurs en plus. */
    suspend fun levelsLoop(bands: Boolean = false) {
        while (true) {
            try {
                api.levels(bands).collect { o ->
                    val lv = Levels.parse(o)
                    _levels.value = lv
                    _levelMsg.value = if (lv == null) o.optString("error", "Aucune mesure") else null
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _levels.value = null
                _levelMsg.value = e.readable()
            }
            delay(2000)
        }
    }

    fun loadEq() = viewModelScope.launch {
        try {
            _eq.value = api.get("/api/eq").toDoubles()
        } catch (e: Exception) {
            messages.tryEmit("Égaliseur : ${e.readable()}")
        }
    }

    private fun eqIdle() = eqPending.isEmpty() && eqJob?.isActive != true &&
        SystemClock.elapsedRealtime() - eqTouched >= 2500

    /** Réglage changé ailleurs (page web, autre téléphone, plugin MIDI) : repris chaque seconde, si l'on ne touche à rien. */
    suspend fun eqSyncLoop() {
        while (true) {
            delay(1000)
            if (!eqIdle()) continue
            try {
                val e = api.get("/api/eq").toDoubles()
                if (eqIdle() && e != _eq.value) _eq.value = e
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
            }
        }
    }

    private suspend fun loadRecorder() {
        try {
            val c = api.get("/api/console")
            _recorder.value = c.optJSONObject("recorder")
            _console.value = PRESET_PLUGINS.mapNotNull { k -> c.optJSONObject(k)?.let { k to it } }.toMap()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e is ApiException && e.code == 404) { _recorder.value = null; _console.value = emptyMap() }  // page antérieure à 2.15
        }                                                                       // coupure : on garde le dernier état
    }

    /** Carte de l'enregistreur : relue chaque seconde tant qu'elle est affichée, toutes les 3 s sinon. */
    suspend fun recorderLoop() {
        while (true) {
            loadRecorder()
            delay(if (_recorder.value == null) 3000 else 1000)
        }
    }

    /** Cartes des traitements (onglet Égaliseur) : préréglages relus toutes les 2 s tant qu'elles sont affichées. */
    suspend fun presetLoop() {
        while (true) {
            loadRecorder()
            delay(2000)
        }
    }

    fun loadPlugins() = viewModelScope.launch {
        try {
            _plugins.value = api.get("/api/plugins")
        } catch (e: Exception) {
            // pendant une mise à jour, la page redémarre : pas de message à chaque relevé
            if (!updateRunning() && !_updateLost.value) messages.tryEmit("Plugins : ${e.readable()}")
        }
    }

    // ------------------------------------------------------------ égaliseur

    /** Appliqué tout de suite à l'écran ; envoyé au Pi au plus toutes les 80 ms (glissement d'un curseur). */
    fun setEq(patch: Map<String, Double>) {
        eqTouched = SystemClock.elapsedRealtime()
        _eq.update { it?.plus(patch) }
        eqPending.putAll(patch)
        if (eqJob?.isActive == true) return
        eqJob = viewModelScope.launch {
            delay(80)
            while (eqPending.isNotEmpty()) {
                val body = JSONObject(eqPending as Map<*, *>)
                eqPending.clear()
                try {
                    val res = api.post("/api/eq", body).toDoubles()
                    if (eqPending.isEmpty()) _eq.value = res          // valeurs bornées par le Pi
                } catch (e: Exception) {
                    messages.tryEmit("Égaliseur : ${e.readable()}")
                }
            }
        }
    }

    // ------------------------------------------------------------ sirène dub (plugin, page 2.32 ou plus)

    private val sirenLock = kotlinx.coroutines.sync.Mutex()
    private var sirenRenew: kotlinx.coroutines.Job? = null
    private var sirenGesture = 0L
    private val _sirenLatch = MutableStateFlow(false)
    /** Sirène maintenue d'après la dernière réponse du Pi (relevé du moteur repris par la carte). */
    val sirenLatch: StateFlow<Boolean> = _sirenLatch

    /** Envois dans l'ordre des gestes, un seul à la fois. */
    private fun sirenSend(body: JSONObject) = viewModelScope.launch {
        sirenLock.withLock {
            try {
                val r = api.post("/api/siren", body)
                _sirenLatch.value = r.optString("mode") == "latch"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                messages.tryEmit("Sirène : ${e.readable()}")
            }
        }
    }

    /** Pad tenu : déclenchement renouvelé chaque seconde ; si l'appli disparaît, le Pi la relâche seul après 2,5 s. */
    fun sirenHold(on: Boolean) {
        sirenGesture = SystemClock.elapsedRealtime()
        sirenRenew?.cancel()
        if (!on) { sirenSend(JSONObject().put("gate", 0)); return }
        _sirenLatch.value = false
        sirenRenew = viewModelScope.launch {
            while (true) {
                sirenSend(JSONObject().put("gate", 1).put("mode", "hold"))
                delay(1000)
            }
        }
    }

    fun sirenLatch(on: Boolean) {
        sirenGesture = SystemClock.elapsedRealtime()
        sirenRenew?.cancel()
        _sirenLatch.value = on
        sirenSend(if (on) JSONObject().put("gate", 1).put("mode", "latch") else JSONObject().put("gate", 0))
    }

    /** Relevé du moteur : déclenchée ou arrêtée ailleurs (page web, surface MIDI). */
    fun sirenSeen(gate: Boolean) {
        if (sirenRenew?.isActive != true && SystemClock.elapsedRealtime() - sirenGesture > 1000) _sirenLatch.value = gate
    }

    // ------------------------------------------------------------ sons 8 bits (même plugin, page 2.47 ou plus)

    private var chipGesture = 0L
    private val _chipHeld = MutableStateFlow(false)
    /** Son 8 bits maintenu : répété jusqu'à l'arrêt (page 2.49 ou plus). */
    val chipHeld: StateFlow<Boolean> = _chipHeld

    /** Après les gestes déjà faits, et après les réglages en attente ; la réponse donne les réglages du son choisi. */
    private fun chipSend(n: Int, mode: String) = viewModelScope.launch {
        sirenLock.withLock {
            try {
                if (n == 0) eqJob?.join()
                val r = api.post("/api/siren", JSONObject().put("chip", n).put("mode", mode)).toDoubles()
                eqTouched = SystemClock.elapsedRealtime()
                _eq.update { it?.plus(r.filterKeys { k -> k.startsWith("chp_") }) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                messages.tryEmit("Son 8 bits : ${e.readable()}")
            }
            chipGesture = SystemClock.elapsedRealtime()
        }
    }

    /** Touche d'un son : joué une fois ; pendant un son maintenu, il prend sa place, ou l'arrête si c'est le même. */
    fun chipPlay(n: Int) {
        chipGesture = SystemClock.elapsedRealtime()
        if (_chipHeld.value && _eq.value?.get("chp_sel")?.toInt() == n) { chipHold(false); return }
        chipSend(n, if (_chipHeld.value) "latch" else "once")
    }

    fun chipHold(on: Boolean) {
        chipGesture = SystemClock.elapsedRealtime()
        _chipHeld.value = on
        chipSend(0, if (on) "latch" else "stop")
    }

    /** Réglages en cours rangés dans le son choisi. */
    fun chipSave() {
        val e = _eq.value ?: return
        val n = e["chp_sel"]?.toInt() ?: return
        viewModelScope.launch {
            try {
                eqTouched = SystemClock.elapsedRealtime()
                api.post("/api/eq", JSONObject(e.filterKeys { it.startsWith("chp_") && it != "chp_level" && it != "chp_gate" } as Map<*, *>))
            } catch (x: Exception) {
                if (x is kotlinx.coroutines.CancellationException) throw x
                messages.tryEmit("Son 8 bits : ${x.readable()}")
                return@launch
            }
            presetCmd("siren", "chipsave", "Son $n enregistré")
        }
    }

    /** Relevé du moteur : maintenu ou arrêté ailleurs, ou 10 minutes passées. */
    fun chipSeen(gate: Boolean) {
        if (SystemClock.elapsedRealtime() - chipGesture > 1000) _chipHeld.value = gate
    }

    // ------------------------------------------------------------ commandes

    private fun act(key: String, done: String? = null, refreshAfter: Long = 600, block: suspend () -> Unit) {
        if (key in _busy.value) return
        _busy.update { it + key }
        viewModelScope.launch {
            try {
                block()
                done?.let { messages.tryEmit(it) }
            } catch (e: Exception) {
                messages.tryEmit(e.readable())
            } finally {
                _busy.update { it - key }
            }
            if (refreshAfter > 0) {
                delay(refreshAfter)
                refresh()
            }
        }
    }

    fun service(action: String) = act("svc", when (action) {
        "start" -> "Émetteur démarré"; "stop" -> "Émetteur arrêté"; else -> "Émetteur redémarré"
    }) { api.post("/api/service", "action" to action) }

    fun vban(on: Boolean) = act("vban") { api.post("/api/vban", "enabled" to if (on) 1 else 0) }

    fun saveConfig(values: Map<String, String>) = act("conf", "Réglages enregistrés, émetteur redémarré", 1500) {
        api.post("/api/config", JSONObject(values as Map<*, *>))
    }

    private fun conf(section: String) = _status.value.status?.optJSONObject(section)?.optJSONObject("conf") ?: JSONObject()

    fun sendspin(on: Boolean) = act("ss", if (on) "Sendspin activé" else "Sendspin désactivé", 1500) {
        val c = conf("sendspin")
        api.post("/api/sendspin",
            "SENDSPIN_ENABLED" to if (on) "1" else "0",
            "SENDSPIN_NAME" to c.optString("SENDSPIN_NAME").ifBlank { "AudioPiTx" },
            "SENDSPIN_SIGNAL_DB" to c.optString("SENDSPIN_SIGNAL_DB").ifBlank { "-50" },
            "SENDSPIN_UNPAIRED" to if (c.optString("SENDSPIN_UNPAIRED") == "0") "0" else "1")
    }

    fun sendspinPair(action: String) = act("sspair", refreshAfter = 1200) { api.post("/api/sendspin/pair", "action" to action) }

    fun dlna(on: Boolean) = act("dl", if (on) "DLNA activé" else "DLNA désactivé", 1500) {
        val c = conf("dlna")
        api.post("/api/dlna",
            "DLNA_ENABLED" to if (on) "1" else "0",
            "DLNA_NAME" to c.optString("DLNA_NAME").ifBlank { "AudioPiTx" },
            "DLNA_SERVER" to if (c.optString("DLNA_SERVER") == "0") "0" else "1",
            "DLNA_PROFILE" to c.optString("DLNA_PROFILE").ifBlank { "wav" },
            "DLNA_LENGTH" to c.optString("DLNA_LENGTH").ifBlank { "none" })
    }

    /** Flux Snapcast : le Pi exige tous les réglages à chaque envoi ; ceux qui ne changent pas sont repris. */
    fun snapcastSave(values: Map<String, String>, done: String = "Réglages Snapcast enregistrés") = act("sc", done, 2500) {
        val c = conf("snapcast")
        val keys = listOf("SNAPCAST_ENABLED", "SNAPCAST_MODE", "SNAPCAST_NAME", "SNAPCAST_CODEC", "SNAPCAST_BUFFER",
            "SNAPCAST_CONTROL", "SNAPCAST_HOST", "SNAPCAST_PORT")
        val def = mapOf("SNAPCAST_ENABLED" to "0", "SNAPCAST_MODE" to "local", "SNAPCAST_NAME" to "AudioPiTx",
            "SNAPCAST_CODEC" to "flac", "SNAPCAST_BUFFER" to "1000", "SNAPCAST_CONTROL" to "1", "SNAPCAST_HOST" to "",
            "SNAPCAST_PORT" to "4953")
        api.post("/api/snapcast", JSONObject(keys.associateWith { k ->
            values[k] ?: c.optString(k).takeIf { c.has(k) && (it.isNotBlank() || k == "SNAPCAST_HOST") } ?: def[k]!! } as Map<*, *>))
    }

    fun snapcast(on: Boolean) = snapcastSave(mapOf("SNAPCAST_ENABLED" to if (on) "1" else "0"),
        if (on) "Snapcast activé" else "Snapcast désactivé")

    /** Lecteur Snapcast : volume et coupure, ou retard propre (ms). */
    fun snapClient(id: String, volume: Int? = null, muted: Boolean? = null, latency: Int? = null) =
        act("sc:$id", refreshAfter = 400) {
            val body = JSONObject().put("id", id)
            if (latency != null) body.put("latency", latency) else body.put("volume", volume).put("muted", muted)
            api.post("/api/snapcast/client", body)
        }

    fun dlnaCmd(action: String, udn: String = "", volume: Int? = null, done: String? = null) =
        act("dl:$action:$udn", done, if (action == "search") 4000L else 500L) {
            api.post("/api/dlna/cmd", JSONObject().put("action", action).put("udn", udn).apply { volume?.let { put("volume", it) } })
        }

    fun plugin(id: String, action: String, extra: Pair<String, Any>? = null, done: String? = null) =
        act("pl:$id:$action", done, 0) {
            api.post("/api/plugins", JSONObject().put("action", action).put("id", id).apply { extra?.let { put(it.first, it.second) } })
            delay(800)
            _plugins.value = api.get("/api/plugins")
        }

    /** Commande du plugin Enregistreur : start, stop, split, auto_on, auto_off. */
    fun recorder(command: String, what: String) = act("rec", refreshAfter = 0) {
        try {
            api.post("/api/plugins", "action" to "command", "id" to "recorder", "command" to command)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            messages.tryEmit("$what : ${e.readable()}")
        }
        delay(600)                                      // le plugin traite la demande en moins d'une demi-seconde
        loadRecorder()
    }

    /** Commande d'un plugin de traitement : presetN, saveN. Un préréglage rappelé change les réglages. */
    fun presetBusy(pid: String) = "pre_$pid"
    fun presetCmd(pid: String, command: String, what: String) = act(presetBusy(pid), refreshAfter = 0) {
        try {
            api.post("/api/plugins", "action" to "command", "id" to pid, "command" to command)
            messages.tryEmit(what)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            messages.tryEmit("$what : ${e.readable()}")
        }
        delay(600)                                      // le plugin traite la demande en moins d'une demi-seconde
        loadRecorder()
        if (eqIdle()) try { _eq.value = api.get("/api/eq").toDoubles() } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
        }
    }

    // ------------------------------------------------------------ mises à jour (page 2.29.0 ou plus)

    /** GET /api/update : installé, dernière version publiée, changements, travail en cours, version précédente. */
    private val _update = MutableStateFlow<JSONObject?>(null)
    val update: StateFlow<JSONObject?> = _update
    /** Pendant une installation, la page redémarre : les relevés échouent quelques secondes. */
    private val _updateLost = MutableStateFlow(false)
    val updateLost: StateFlow<Boolean> = _updateLost

    private suspend fun loadUpdate() {
        try {
            _update.value = api.get("/api/update")
            _updateLost.value = false
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e is ApiException && e.code == 404) _update.value = null      // page antérieure à 2.29.0
            else _updateLost.value = true                                   // coupure : on garde le dernier état
        }
    }

    private fun updateRunning() = _update.value?.optJSONObject("job")?.optString("state") == "running"

    /** Carte des mises à jour : relue toutes les 2 s pendant une installation, toutes les 30 s sinon. */
    suspend fun updateLoop() {
        while (true) {
            val was = updateRunning()
            loadUpdate()
            if (was && !updateRunning() && !_updateLost.value) {
                val j = _update.value?.optJSONObject("job")
                messages.tryEmit(if (j?.optString("state") == "ok") "Mise à jour terminée" else
                    "Mise à jour : " + (j?.optString("error")?.takeIf { it.isNotBlank() && it != "null" } ?: "échec"))
                refresh()
            }
            delay(if (updateRunning() || _updateLost.value) 2000 else 30000)
        }
    }

    /** check, install, rollback ; settings (vérification quotidienne). */
    fun updateAction(action: String, enabled: Boolean? = null) = act("upd", when (action) {
        "install" -> "Installation lancée : quelques minutes, le son se coupe un instant"
        "rollback" -> "Retour à la version précédente lancé"
        else -> null
    }, refreshAfter = 0) {
        val body = JSONObject().put("action", action)
        if (enabled != null) body.put("enabled", enabled)
        _update.value = api.post("/api/update", body)
        if (action == "check") {
            val u = _update.value
            messages.tryEmit(when {
                u == null -> "Vérification faite"
                u.str("error").isNotBlank() -> "Vérification : " + u.str("error")
                u.optBoolean("available") -> "Mise à jour disponible : " + (u.optJSONObject("latest")?.str("name") ?: "")
                else -> "Le Pi est à jour"
            })
        }
        refresh()
    }

    private fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k)

    fun power(action: String) = act("power", if (action == "reboot") "Redémarrage du Pi demandé" else "Extinction du Pi demandée", 0) {
        api.post("/api/power", "action" to action)
    }

    // ------------------------------------------------------------ écoute

    fun toggleListen() {
        if (player.state.value.active) player.stop() else player.start(viewModelScope, api)
    }

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    override fun onCleared() {
        if (sirenRenew?.isActive == true) {               // relâchée tout de suite plutôt qu'au bout de 2,5 s
            sirenRenew?.cancel()
            kotlinx.coroutines.GlobalScope.launch { runCatching { api.post("/api/siren", JSONObject().put("gate", 0)) } }
        }
        player.stop()
        ListenService.stop(app, player)
    }

    private fun JSONObject.toDoubles(): Map<String, Double> =
        keys().asSequence().associateWith { optDouble(it, 0.0) }
}
