package fr.audiopitx.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.SpeakerGroup
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import org.json.JSONObject

@Composable
fun OutputsTab(vm: ServerViewModel, st: JSONObject) {
    val busy by vm.busy.collectAsState()
    VbanSection(vm, st, busy)
    SendspinSection(vm, st, busy)
    DlnaSection(vm, st, busy)
    SnapcastSection(vm, st, busy)
}

@Composable
private fun sw(color: Color) = SwitchDefaults.colors(checkedTrackColor = color, checkedThumbColor = Pal.ink)

// ------------------------------------------------------------------------- VBAN

@Composable
private fun VbanSection(vm: ServerViewModel, st: JSONObject, busy: Set<String>) {
    val c = st.obj("conf") ?: JSONObject()
    val on = vbanOn(st)
    val active = st.obj("service")?.str("ActiveState") == "active"
    var edit by remember { mutableStateOf(false) }
    Section("Flux VBAN", Icons.Default.SettingsInputAntenna, Pal.vban,
        subtitle = if (!active) "Émetteur arrêté" else if (on) "Envoi en cours vers le réseau" else "En pause : l'émetteur tourne sans rien envoyer",
        trailing = { Switch(on, { vm.vban(it) }, enabled = active && "vban" !in busy, colors = sw(Pal.vban)) }) {
        Kv("Destination", "${c.str("VBAN_IP")} : ${c.str("VBAN_PORT").ifBlank { "6980" }}")
        Kv("Nom du flux", c.str("VBAN_STREAM").ifBlank { "Stream1" })
        Kv("Format", audioFmt(c.str("VBAN_RATE").toIntOrNull() ?: 48000, if (c.str("VBAN_FORMAT") == "24I") 24 else 16,
            c.str("VBAN_CHANNELS").toIntOrNull() ?: 2))
        Kv("Source", c.str("VBAN_DEVICE"))
        OutlinedButton(onClick = { edit = true }, enabled = "conf" !in busy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Modifier la destination et le format")
        }
    }
    if (edit) VbanDialog(c, onDismiss = { edit = false }) { vm.saveConfig(it); edit = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VbanDialog(c: JSONObject, onDismiss: () -> Unit, onSave: (Map<String, String>) -> Unit) {
    var ip by remember { mutableStateOf(c.str("VBAN_IP")) }
    var port by remember { mutableStateOf(c.str("VBAN_PORT").ifBlank { "6980" }) }
    var name by remember { mutableStateOf(c.str("VBAN_STREAM").ifBlank { "Stream1" }) }
    var rate by remember { mutableStateOf(c.str("VBAN_RATE").ifBlank { "48000" }) }
    var fmt by remember { mutableStateOf(c.str("VBAN_FORMAT").ifBlank { "24I" }) }
    var ch by remember { mutableStateOf(c.str("VBAN_CHANNELS").ifBlank { "2" }) }
    val ipOk = Regex("^[A-Za-z0-9.\\-]{1,253}$").matches(ip)
    val portOk = port.toIntOrNull()?.let { it in 1..65535 } == true
    val nameOk = Regex("^[A-Za-z0-9_\\-]{1,16}$").matches(name)

    @Composable
    fun Choice(label: String, opts: List<Pair<String, String>>, value: String, set: (String) -> Unit) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Pal.muted)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            opts.forEachIndexed { i, (k, t) ->
                SegmentedButton(value == k, { set(k) }, SegmentedButtonDefaults.itemShape(i, opts.size), icon = {}) {
                    Text(t, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Pal.card2,
        title = { Text("Flux VBAN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(ip, { ip = it.trim() }, label = { Text("Adresse de destination") }, singleLine = true,
                    isError = !ipOk, supportingText = { Text("Ordinateur qui reçoit (VB-Audio, Voicemeeter…), ou adresse de diffusion") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true,
                        isError = !portOk, modifier = Modifier.weight(0.4f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(name, { name = it.trim() }, label = { Text("Nom du flux") }, singleLine = true,
                        isError = !nameOk, modifier = Modifier.weight(0.6f))
                }
                Choice("Fréquence", listOf("44100" to "44,1", "48000" to "48", "88200" to "88,2", "96000" to "96 kHz"), rate) { rate = it }
                Choice("Résolution", listOf("16I" to "16 bits", "24I" to "24 bits"), fmt) { fmt = it }
                Choice("Voies", listOf("1" to "Mono", "2" to "Stéréo"), ch) { ch = it }
                Text("L'émetteur redémarre pour appliquer ces réglages (coupure d'environ 1 s).",
                    style = MaterialTheme.typography.bodySmall, color = Pal.warn)
            }
        },
        confirmButton = {
            TextButton(enabled = ipOk && portOk && nameOk, onClick = {
                onSave(mapOf("VBAN_IP" to ip, "VBAN_PORT" to port, "VBAN_STREAM" to name, "VBAN_RATE" to rate,
                    "VBAN_FORMAT" to fmt, "VBAN_CHANNELS" to ch))
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

// ------------------------------------------------------------------------- Sendspin

@Composable
private fun SendspinSection(vm: ServerViewModel, st: JSONObject, busy: Set<String>) {
    val ss = st.obj("sendspin") ?: return
    val c = ss.obj("conf") ?: JSONObject()
    val s = ss.obj("status")
    val on = c.str("SENDSPIN_ENABLED") == "1"
    val live = ss.str("service") == "active" && s != null
    val state = sendspinState(st)!!
    Section("Sendspin · Music Assistant", Icons.Default.Cast, Pal.sendspin,
        subtitle = "« ${c.str("SENDSPIN_NAME").ifBlank { "AudioPiTx" }} » · ${state.text.lowercase()}",
        trailing = { Switch(on, { vm.sendspin(it) }, enabled = ss.optBoolean("installed") && "ss" !in busy, colors = sw(Pal.sendspin)) }) {
        if (!ss.optBoolean("installed")) {
            Text("Bibliothèque Sendspin absente : relancer sudo ./install.sh avec un accès internet.", color = Pal.muted,
                style = MaterialTheme.typography.bodySmall)
            return@Section
        }
        if (!live) return@Section
        s!!
        val sync = if (s.optBoolean("synced")) "" else " · synchronisation…"
        Kv("Music Assistant", if (s.optBoolean("connected")) s.str("server").ifBlank { "connecté" } + sync
            else "en attente (port ${s.optInt("port")})")
        val f = s.optJSONArray("format")
        Kv("Flux", if (s.optBoolean("streaming") && f != null) "PCM " + audioFmt(f.optInt(0), f.optInt(1), f.optInt(2)) else "au repos")
        Kv("Signal", (if (s.str("signal") == "present") "présent" else "absent") + " · seuil ${s.str("signal_db")} dBFS",
            if (s.str("signal") == "present") Pal.ok else Pal.warn)
        if (s.str("error").isNotBlank()) Kv("Dernière erreur", s.str("error"), Pal.warn)

        val code = s.str("pairing_code")
        val window = s.optBoolean("pairing_window")
        when {
            code.isNotBlank() -> Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.sendspin.copy(alpha = 0.12f)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Saisissez ce code dans Music Assistant", color = Pal.muted, style = MaterialTheme.typography.bodySmall)
                Text(code, fontSize = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = Pal.sendspin,
                    letterSpacing = 6.sp)
                TextButton(onClick = { vm.sendspinPair("cancel") }) { Text("Annuler l'appairage") }
            }
            window -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Appairage ouvert 5 min : lancez-le depuis Music Assistant.", color = Pal.muted,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.sendspinPair("cancel") }) { Text("Annuler") }
            }
            else -> OutlinedButton(onClick = { vm.sendspinPair("pair") }, enabled = "sspair" !in busy, modifier = Modifier.fillMaxWidth()) {
                Text("Appairer avec Music Assistant")
            }
        }
    }
}

// ------------------------------------------------------------------------- DLNA

private val DL_STATE = mapOf("PLAYING" to "En lecture", "TRANSITIONING" to "Démarrage…", "PAUSED_PLAYBACK" to "En pause",
    "STOPPED" to "Arrêté", "NO_MEDIA_PRESENT" to "Disponible")

private fun rendererBadge(r: JSONObject): St {
    val state = if (r.isNull("state")) null else r.str("state")
    return when {
        state == null -> St(Pal.bad, "Injoignable")
        r.optBoolean("desired") -> if (state == "PLAYING") St(Pal.ok, "Lit AudioPiTx") else St(Pal.warn, "Démarrage…")
        r.optBoolean("ours") && state == "PLAYING" -> St(Pal.ok, "Lit AudioPiTx")
        state == "PLAYING" -> St(Pal.warn, "Autre source")
        else -> St(Pal.faint, DL_STATE[state] ?: state)
    }
}

@Composable
private fun DlnaSection(vm: ServerViewModel, st: JSONObject, busy: Set<String>) {
    val dl = st.obj("dlna") ?: return
    val c = dl.obj("conf") ?: JSONObject()
    val s = dl.obj("status")
    val on = c.str("DLNA_ENABLED") == "1"
    val live = dl.str("service") == "active" && s != null
    val state = dlnaState(st)!!
    // volume en cours de réglage : affiché tel quel jusqu'au prochain relevé
    val volumes = remember { mutableStateMapOf<String, Float>() }

    Section("DLNA · UPnP", Icons.Default.Speaker, Pal.dlna,
        subtitle = "« ${c.str("DLNA_NAME").ifBlank { "AudioPiTx" }} » · ${state.text.lowercase()}",
        trailing = { Switch(on, { vm.dlna(it) }, enabled = dl.optBoolean("installed") && "dl" !in busy, colors = sw(Pal.dlna)) }) {
        if (!live) {
            if (!dl.optBoolean("installed")) Text("Service DLNA absent : relancer sudo ./install.sh.", color = Pal.muted,
                style = MaterialTheme.typography.bodySmall)
            return@Section
        }
        s!!
        val clients = s.optJSONArray("clients")
        if (clients != null && clients.length() > 0) {
            for (i in 0 until clients.length()) {
                val k = clients.getJSONObject(i)
                Kv(k.str("who"), "${k.str("label")} · ${k.str("ip")}" + (k.optInt("drops").takeIf { it > 0 }?.let { " · $it perdus" } ?: ""))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lecteurs du réseau", style = MaterialTheme.typography.labelLarge, color = Pal.muted, modifier = Modifier.weight(1f))
            val searching = busy.any { it.startsWith("dl:search") }
            TextButton(onClick = { vm.dlnaCmd("search") }, enabled = !searching) {
                Icon(Icons.Default.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(if (searching) "Recherche…" else "Rechercher")
            }
        }
        val list = s.optJSONArray("renderers")
        if (list == null || list.length() == 0) {
            Text("Aucun lecteur DLNA trouvé : allumez-le, vérifiez qu'il est sur le même réseau, puis « Rechercher ».",
                color = Pal.muted, style = MaterialTheme.typography.bodySmall)
        }
        for (i in 0 until (list?.length() ?: 0)) {
            val r = list!!.getJSONObject(i)
            val udn = r.str("udn")
            val badge = rendererBadge(r)
            val desired = r.optBoolean("desired")
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (desired) Pal.dlna.copy(alpha = 0.10f) else Pal.card2).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.str("name"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(listOf(r.str("manufacturer"), r.str("model")).filter { it.isNotBlank() }.joinToString(" "), r.str("ip"))
                            .filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = Pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    val b = busy.any { it.endsWith(":$udn") && (it.startsWith("dl:play") || it.startsWith("dl:stop")) }
                    Button(
                        onClick = { if (desired) vm.dlnaCmd("stop", udn, done = "${r.str("name")} : arrêt demandé")
                                    else vm.dlnaCmd("play", udn, done = "${r.str("name")} : lecture demandée (1 à 10 s de mise en tampon)") },
                        enabled = !b && (desired || !r.isNull("state")),
                        colors = if (desired) ButtonDefaults.buttonColors(containerColor = Pal.bad, contentColor = Pal.text)
                        else ButtonDefaults.buttonColors(containerColor = Pal.dlna, contentColor = Pal.ink),
                    ) { Text(if (b) "…" else if (desired) "Arrêter" else "Lire") }
                }
                Pill(badge.text, badge.color)
                val msg = r.str("error").ifBlank { r.str("note") }
                if (msg.isNotBlank()) Text(msg, style = MaterialTheme.typography.bodySmall,
                    color = if (r.str("error").isNotBlank()) Pal.bad else Pal.muted)
                val showVol = r.optBoolean("can_volume") && !r.isNull("volume") && (desired || r.optBoolean("ours"))
                if (showVol) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = Pal.muted, modifier = Modifier.size(18.dp))
                    val v = volumes[udn] ?: r.optInt("volume").toFloat()
                    Slider(v, { volumes[udn] = it }, Modifier.weight(1f).padding(horizontal = 6.dp), valueRange = 0f..100f,
                        onValueChangeFinished = {
                            volumes[udn]?.let { vm.dlnaCmd("volume", udn, it.toInt()) }
                            volumes.remove(udn)
                        },
                        colors = SliderDefaults.colors(thumbColor = Pal.dlna, activeTrackColor = Pal.dlna))
                }
            }
        }
    }
}

// ------------------------------------------------------------------------- Snapcast

val SNAP = Color(0xFFFB923C)
private val SC_CODECS = listOf("flac" to "FLAC", "pcm" to "PCM", "opus" to "Opus")

@Composable
private fun SnapcastSection(vm: ServerViewModel, st: JSONObject, busy: Set<String>) {
    val sc = st.obj("snapcast") ?: return                // page antérieure à 2.21
    val c = sc.obj("conf") ?: JSONObject()
    val s = sc.obj("status")
    val on = c.str("SNAPCAST_ENABLED") == "1"
    val local = c.str("SNAPCAST_MODE") != "remote"
    val state = snapcastState(st)!!
    var edit by remember { mutableStateOf(false) }
    val volumes = remember { mutableStateMapOf<String, Float>() }
    Section("Snapcast · multi-pièces", Icons.Default.SpeakerGroup, SNAP,
        subtitle = "« ${c.str("SNAPCAST_NAME").ifBlank { "AudioPiTx" }} » · ${state.text.lowercase()}",
        trailing = { Switch(on, { vm.snapcast(it) }, enabled = sc.optBoolean("installed") && "sc" !in busy, colors = sw(SNAP)) }) {
        if (!sc.optBoolean("installed")) {
            Text("Service Snapcast absent : relancer sudo ./install.sh.", color = Pal.muted, style = MaterialTheme.typography.bodySmall)
            return@Section
        }
        Kv("Mode", if (local) "serveur intégré au Pi" else "vers le serveur ${c.str("SNAPCAST_HOST")} : ${c.str("SNAPCAST_PORT")}")
        if (local) {
            Kv("Codec", (SC_CODECS.firstOrNull { it.first == c.str("SNAPCAST_CODEC") }?.second ?: c.str("SNAPCAST_CODEC")) +
                " · retard ${c.str("SNAPCAST_BUFFER")} ms")
            Kv("Contrôle", if (c.str("SNAPCAST_CONTROL") == "0") "réservé au Pi" else "ouvert au réseau (Snapweb, applis Snapcast)")
        }
        if (s != null && on) {
            val f = s.optJSONArray("format")
            if (f != null) Kv("Flux", audioFmt(f.optInt(0), f.optInt(1), f.optInt(2)))
            val n = listOf("overflows", "lost", "jumps").sumOf { s.optLong(it) }
            if (n > 0) Kv("Incidents depuis le démarrage", n.toString(), Pal.warn)
            val ctl = s.obj("control")
            if (ctl != null && ctl.str("error").isNotBlank()) Kv("Serveur", ctl.str("error"), Pal.bad)
        }
        OutlinedButton(onClick = { edit = true }, enabled = "sc" !in busy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Modifier les réglages")
        }
        val cl = s?.optJSONArray("clients")
        val clients = (0 until (cl?.length() ?: 0)).map { cl!!.getJSONObject(it) }
        if (on && s != null) {
            Text("Lecteurs", style = MaterialTheme.typography.labelLarge, color = Pal.muted)
            if (clients.isEmpty()) Text("Aucun lecteur : lancez snapclient (ou l'appli Snapcast) sur un appareil de la maison.",
                color = Pal.muted, style = MaterialTheme.typography.bodySmall)
        }
        for (k in clients) {
            val id = k.str("id")
            val conn = k.optBoolean("connected")
            val muted = k.optBoolean("muted")
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(if (conn) SNAP.copy(alpha = 0.10f) else Pal.card2).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(k.str("name").ifBlank { k.str("host") }, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(listOf(k.str("ip"), k.str("version").takeIf { it.isNotBlank() }?.let { "snapclient $it" } ?: "")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = Pal.muted, maxLines = 1)
                    }
                    Pill(if (conn) "Connecté" else "Déconnecté", if (conn) Pal.ok else Pal.faint)
                }
                if (conn) Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.snapClient(id, k.optInt("volume"), !muted) }, enabled = "sc:$id" !in busy) {
                        Icon(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            if (muted) "Remettre le son" else "Couper le son", tint = if (muted) Pal.bad else Pal.muted)
                    }
                    val v = volumes[id] ?: k.optInt("volume").toFloat()
                    Slider(v, { volumes[id] = it }, Modifier.weight(1f), valueRange = 0f..100f,
                        onValueChangeFinished = { volumes[id]?.let { vm.snapClient(id, it.toInt(), muted) }; volumes.remove(id) },
                        colors = SliderDefaults.colors(thumbColor = SNAP, activeTrackColor = SNAP))
                    Text("${v.toInt()} %", style = MaterialTheme.typography.labelMedium, color = Pal.muted,
                        modifier = Modifier.width(44.dp))
                }
                if (conn) {
                    val lat = volumes["lat:$id"] ?: k.optInt("latency").toFloat()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Retard propre", style = MaterialTheme.typography.bodySmall, color = Pal.muted, modifier = Modifier.width(96.dp))
                        Slider(lat, { volumes["lat:$id"] = it }, Modifier.weight(1f), valueRange = 0f..300f,
                            onValueChangeFinished = { volumes["lat:$id"]?.let { vm.snapClient(id, latency = it.toInt()) }; volumes.remove("lat:$id") },
                            colors = SliderDefaults.colors(thumbColor = SNAP, activeTrackColor = SNAP.copy(alpha = 0.6f)))
                        Text("${lat.toInt()} ms", style = MaterialTheme.typography.labelMedium, color = Pal.muted,
                            modifier = Modifier.width(52.dp))
                    }
                }
            }
        }
    }
    if (edit) SnapcastDialog(c, onDismiss = { edit = false }) { vm.snapcastSave(it); edit = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnapcastDialog(c: JSONObject, onDismiss: () -> Unit, onSave: (Map<String, String>) -> Unit) {
    var mode by remember { mutableStateOf(if (c.str("SNAPCAST_MODE") == "remote") "remote" else "local") }
    var name by remember { mutableStateOf(c.str("SNAPCAST_NAME").ifBlank { "AudioPiTx" }) }
    var codec by remember { mutableStateOf(c.str("SNAPCAST_CODEC").ifBlank { "flac" }) }
    var buffer by remember { mutableStateOf(c.str("SNAPCAST_BUFFER").ifBlank { "1000" }) }
    var control by remember { mutableStateOf(c.str("SNAPCAST_CONTROL") != "0") }
    var host by remember { mutableStateOf(c.str("SNAPCAST_HOST")) }
    var port by remember { mutableStateOf(c.str("SNAPCAST_PORT").ifBlank { "4953" }) }
    val nameOk = Regex("^[A-Za-z0-9_.\\-]{1,32}$").matches(name)
    val bufOk = buffer.toIntOrNull()?.let { it in 100..9999 } == true
    val hostOk = mode == "local" || Regex("^[A-Za-z0-9][A-Za-z0-9.\\-]{0,252}$|^[0-9A-Fa-f:]{2,39}$").matches(host)
    val portOk = port.toIntOrNull()?.let { it in 1..65535 } == true

    @Composable
    fun Choice(opts: List<Pair<String, String>>, value: String, set: (String) -> Unit) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            opts.forEachIndexed { i, (k, t) ->
                SegmentedButton(value == k, { set(k) }, SegmentedButtonDefaults.itemShape(i, opts.size), icon = {}) {
                    Text(t, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Pal.card2,
        title = { Text("Flux Snapcast") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(listOf("local" to "Serveur intégré", "remote" to "Serveur existant"), mode) { mode = it }
                OutlinedTextField(name, { name = it.trim() }, label = { Text("Nom du flux") }, singleLine = true, isError = !nameOk,
                    supportingText = { Text("Lettres, chiffres, « _ », « - » et « . »") })
                if (mode == "local") {
                    Text("Codec", style = MaterialTheme.typography.labelMedium, color = Pal.muted)
                    Choice(SC_CODECS, codec) { codec = it }
                    OutlinedTextField(buffer, { buffer = it.filter(Char::isDigit) }, label = { Text("Retard de bout en bout (ms)") },
                        singleLine = true, isError = !bufOk, supportingText = { Text("Plus grand = plus robuste en Wi-Fi (1000 conseillé)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Contrôle ouvert au réseau (Snapweb, applis)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(control, { control = it }, colors = sw(SNAP))
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(host, { host = it.trim() }, label = { Text("Serveur") }, singleLine = true, isError = !hostOk,
                            modifier = Modifier.weight(0.65f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true,
                            isError = !portOk, modifier = Modifier.weight(0.35f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    Text("Source TCP « mode=server » à ajouter à la configuration du serveur (la page web donne la ligne).",
                        style = MaterialTheme.typography.bodySmall, color = Pal.muted)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = nameOk && bufOk && hostOk && portOk, onClick = {
                onSave(mapOf("SNAPCAST_MODE" to mode, "SNAPCAST_NAME" to name, "SNAPCAST_CODEC" to codec, "SNAPCAST_BUFFER" to buffer,
                    "SNAPCAST_CONTROL" to if (control) "1" else "0", "SNAPCAST_HOST" to host, "SNAPCAST_PORT" to port))
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
