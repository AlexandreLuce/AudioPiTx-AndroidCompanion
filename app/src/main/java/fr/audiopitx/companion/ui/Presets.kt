package fr.audiopitx.companion.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import kotlinx.coroutines.delay
import org.json.JSONObject

// ---------------------------------------------------------------- préréglages gardés par un plugin de traitement
// Écho et réverbération : 5 ; égaliseur paramétrique, égaliseur 10 bandes, filtre résonant : 3 (plugins 1.1.0 ou plus).
// Comme la console de la page web 2.27 : un appui rappelle, « Rec » puis un numéro enregistre (annulé après 8 s).

internal val REC = Color(0xFFEF4444)

/** Préréglages publiés par le plugin dans son statut (à plat : p1…pN, p1d…pNd ; preset : numéro en cours ou 0). */
internal data class Preset(val name: String, val desc: String)

internal fun presets(p: JSONObject?, n: Int): Pair<Int, List<Preset?>>? {
    val d = p?.optJSONObject("status")?.optJSONObject("data") ?: return null
    if (!d.has("preset")) return null                    // plugin d'une version sans préréglages
    return d.optInt("preset") to (1..n).map { i -> d.optString("p$i").takeIf { it.isNotBlank() }?.let { Preset(it, d.optString("p${i}d")) } }
}

/**
 * Rangée des préréglages du plugin [pid] ([n] numéros, couleur [color]). Compacte (égaliseurs, filtre) : une seule
 * ligne, numéros, Rec et nom du préréglage en cours ; sinon (écho) : titre, boutons, description du préréglage en cours.
 */
@Composable
internal fun PresetRow(vm: ServerViewModel, pid: String, n: Int, color: Color, compact: Boolean) {
    val console by vm.console.collectAsState()
    val busyAll by vm.busy.collectAsState()
    val plugin = console[pid]
    val running = plugin != null
    val pr = presets(plugin, n)
    val busy = vm.presetBusy(pid) in busyAll
    val usable = running && pr != null && !busy
    var armAt by rememberSaveable(pid) { mutableStateOf(0L) }
    val armed = armAt > 0
    LaunchedEffect(armAt) { if (armAt > 0) { delay(8000); armAt = 0 } }
    val cur = pr?.first ?: 0
    val curP = pr?.second?.getOrNull(cur - 1)
    val label = when {
        armed -> if (compact) "choisir le numéro…" else "choisir le numéro où enregistrer…"
        !running -> "plugin arrêté"
        pr == null -> "plugin à mettre à jour"
        curP != null -> if (compact) curP.name else "$cur. ${curP.name}"
        else -> "réglage modifié"
    }

    @Composable
    fun Buttons(modifier: Modifier, height: Int) {
        for (i in 1..n) {
            val sel = cur == i && !armed
            val p = pr?.second?.getOrNull(i - 1)
            OutlinedButton(
                onClick = {
                    if (armed) { armAt = 0; vm.presetCmd(pid, "save$i", "Préréglage $i enregistré") }
                    else vm.presetCmd(pid, "preset$i", "Préréglage $i" + (p?.let { " : ${it.name}" } ?: ""))
                },
                enabled = usable,
                modifier = modifier.heightIn(min = height.dp),
                contentPadding = PaddingValues(0.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, if (armed) REC else if (sel) color else Pal.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = if (sel) color else Color.Transparent,
                    contentColor = if (sel) Pal.ink else Pal.text),
            ) { Text("$i", fontWeight = FontWeight.Bold) }
        }
        OutlinedButton(
            onClick = { armAt = if (armed) 0 else SystemClock.elapsedRealtime() },
            enabled = usable,
            modifier = Modifier.heightIn(min = height.dp),
            contentPadding = PaddingValues(horizontal = 10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, if (armed) REC else Pal.line),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = if (armed) REC.copy(alpha = 0.18f) else Color.Transparent,
                contentColor = if (armed) Color(0xFFFECACA) else Pal.text),
        ) {
            Icon(Icons.Default.FiberManualRecord, null, tint = REC, modifier = Modifier.padding(end = 4.dp).size(12.dp))
            Text("Rec", fontWeight = FontWeight.Bold)
        }
    }

    if (compact) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Buttons(Modifier.width(44.dp), 36)
            Text(label, style = MaterialTheme.typography.bodySmall, color = if (armed) REC else Pal.muted, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
        }
        return
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.card2)
        .border(1.dp, if (armed) REC else Pal.line, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PRÉRÉGLAGES", style = Mono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = Pal.muted)
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = if (armed) REC else Pal.muted, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Buttons(Modifier.weight(1f), 40)
        }
        // description du préréglage en cours (ce que la page montre au survol)
        curP?.takeIf { !armed && it.desc.isNotBlank() }?.let {
            Text(it.desc, style = MaterialTheme.typography.bodySmall, color = Pal.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
