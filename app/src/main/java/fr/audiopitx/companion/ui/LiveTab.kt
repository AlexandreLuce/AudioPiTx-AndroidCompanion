package fr.audiopitx.companion.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SettingsInputComponent
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.audiopitx.companion.Levels
import fr.audiopitx.companion.ServerViewModel
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
fun LiveTab(vm: ServerViewModel, st: JSONObject) {
    val lv by vm.levels.collectAsState()
    val msg by vm.levelMsg.collectAsState()
    val busy by vm.busy.collectAsState()
    WhileVisible(vm) { vm.levelsLoop() }

    val rec by vm.recorder.collectAsState()
    WhileVisible(vm, "enregistreur") { vm.recorderLoop() }
    val health = healthState(st)

    // cartes rangeables (appui long sur un titre, puis glisser), dans l'ordre retenu par l'appli
    ReorderCards("direct", listOf("rec", "health", "levels", "listen", "emitter"), buildList {
        rec?.let { r -> add(CardItem("rec") { RecorderCard(vm, r, "rec" in busy) }) }   // plugin en marche
        health?.let { h -> add(CardItem("health") { HealthCard(st, h) }) }               // page 2.23 ou plus
        add(CardItem("levels") { LevelsCard(lv, msg) })
        add(CardItem("listen") { ListenCard(vm) })
        add(CardItem("emitter") { EmitterCard(vm, st, "svc" in busy) })
    })
}

// ---------------------------------------------------------------- santé des flux et connexion
@Composable
private fun HealthCard(st: JSONObject, h: St) {
    val net = networkState(st)
    Section("Santé des flux", Icons.Default.MonitorHeart, h.color, subtitle = h.text + " · dernière minute",
        trailing = { net?.let { Pill(it.text, it.color) } }) {
        for (l in healthLines(st)) Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(l.color, 8); Spacer(Modifier.width(8.dp))
            Text(l.text, style = MaterialTheme.typography.bodySmall, color = Pal.text)
        }
        st.obj("network")?.let { n ->
            val p = n.obj("ping")
            if (n.str("link") == "wifi" && n.has("signal")) Kv("Wi-Fi du Pi", "signal ${n.optInt("signal")} % · ${n.optInt("level_dbm")} dBm")
            if (p != null && p.optInt("count") > 0) Kv("Ping vers la box",
                "moyenne ${nf(p.optDouble("avg_ms", 0.0), 1)} ms · pointe ${nf(p.optDouble("max_ms", 0.0), 1)} ms · ${p.optInt("loss_pct")} % perdus")
        }
    }
}

// ---------------------------------------------------------------- niveaux
@Composable
private fun LevelsCard(lv: Levels?, msg: String?) {
    Section("Niveaux", Icons.Default.GraphicEq, Pal.acc,
        subtitle = lv?.let { audioFmt(it.rate, it.bits, it.ch) + if (it.eqSrc.isNotBlank()) " · égaliseur ${it.eqSrc}" else "" } ?: msg ?: "Connexion…",
        // BitPerfect (moteur 2.1 ou plus) : allumé quand la sortie est identique au bit près à la carte ADC
        trailing = { lv?.bitperfect?.takeIf { lv?.stall != true }?.let { Pill("BitPerfect", if (it) Pal.acc else Pal.faint) } }) {
        if (lv?.stall == true) Pill("Pas de signal I2S : vérifier l'ADC et ses horloges", Pal.warn, Modifier.fillMaxWidth())
        val g = lv?.inGain ?: 0.0
        VuMeter(if (g == 0.0) "Entrée (ADC)" else "Entrée (ADC, gain ${if (g > 0) "+" else ""}${nf(g, 1)} dB)", lv?.input)
        val gr = heldReduction(lv?.lim)
        VuMeter(when {
            lv?.lim == null -> "Sortie (après égaliseur)"
            gr > 0 -> "Sortie (limiteur −${nf(gr, 1)} dB)"
            else -> "Sortie (limiteur en service)"
        }, lv?.output)
    }
}

// ---------------------------------------------------------------- écoute
@Composable
private fun ListenCard(vm: ServerViewModel) {
    val ls by vm.player.state.collectAsState()
    var vol by remember { mutableFloatStateOf(vm.player.volume) }
    var tick by remember { mutableStateOf(0) }
    // Android 13+ : la notification d'écoute (avec « Arrêter ») demande une autorisation, sans elle l'écoute marche aussi
    val notifAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.toggleListen() }
    val ctx = LocalContext.current
    WhileVisible(ls.active) { while (ls.active) { delay(500); tick++ } }       // « en attente » si le flux s'arrête
    Section("Écoute sur le téléphone", Icons.Default.Headphones, Pal.acc2,
        subtitle = when {
            ls.error != null -> ls.error
            !ls.active -> "Le son du Pi, tel qu'il est envoyé, en pleine qualité (retard ≈ 0,2 s)"
            tick >= 0 && !ls.receiving -> "En attente du flux (émetteur arrêté ou sans signal ?)"
            else -> audioFmt(ls.rate, ls.bits, ls.channels) +
                (if (ls.halfRate) " (joué à mi-fréquence)" else "") +
                " · retard ${ls.delayMs} ms" +
                (if (ls.underruns > 0) " · ${ls.underruns} coupure(s)" else "") +
                (if (ls.drops > 0) " · ${ls.drops} saut(s)" else "")
        }) {
        Button(
            onClick = {
                if (!ls.active && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx,
                        Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    notifAsk.launch(Manifest.permission.POST_NOTIFICATIONS)
                else vm.toggleListen()
            }, modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = if (ls.active) ButtonDefaults.buttonColors(containerColor = Pal.bad, contentColor = Pal.text)
            else ButtonDefaults.buttonColors(containerColor = Pal.acc2),
        ) {
            Icon(if (ls.active) Icons.Default.Stop else Icons.Default.PlayArrow, null)
            Spacer(Modifier.width(8.dp))
            Text(if (ls.active) "Arrêter l'écoute" else "Écouter")
        }
        if (ls.active) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.VolumeDown, null, tint = Pal.muted)
            Slider(vol, { vol = it; vm.player.volume = it }, Modifier.weight(1f).padding(horizontal = 8.dp))
            Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = Pal.muted)
        }
    }
}

// ---------------------------------------------------------------- émetteur
@Composable
private fun EmitterCard(vm: ServerViewModel, st: JSONObject, busy: Boolean) {
    val state = emitterState(st)
    val svc = st.obj("service") ?: JSONObject()
    val active = svc.str("ActiveState") == "active"
    val em = st.obj("emitter")
    Section("Émetteur", Icons.Default.SettingsInputComponent, Pal.source,
        subtitle = if (active) "Depuis ${duration(st.long("since_s"))}" +
            (svc.str("NRestarts").toIntOrNull()?.takeIf { it > 0 }?.let { " · $it redémarrage(s) automatique(s)" } ?: "")
        else "audiopitx-emitter",
        trailing = { Pill(state.text, state.color) }) {
        if (em != null) {
            val pps = st.optDouble("pps")
            val exp = em.optDouble("expected_pps")
            MetricRow(
                Triple("Paquets / s", if (pps.isNaN()) "—" else nf(pps, 0),
                    if (!vbanOn(st)) "flux VBAN en pause" else if (exp.isNaN()) null else "attendu ${nf(exp, 0)}"),
                Triple("Processeur", st.optDouble("cpu").let { if (it.isNaN()) "—" else nf(it, 1) + " %" }, "audiopitx-emitter"),
            )
            MetricRow(
                Triple("Erreurs d'envoi", em.optLong("err").toString(), "UDP refusés"),
                Triple("Xruns", em.optLong("xrun").toString(), "débordements ALSA"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val b = busy
            if (active) OutlinedButton(onClick = { vm.service("stop") }, enabled = !b, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Stop, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Arrêter")
            } else Button(onClick = { vm.service("start") }, enabled = !b, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Démarrer")
            }
            OutlinedButton(onClick = { vm.service("restart") }, enabled = !b, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Redémarrer")
            }
        }
    }
}
