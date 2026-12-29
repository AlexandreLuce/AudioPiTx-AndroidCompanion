package fr.audiopitx.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import kotlin.math.pow
import kotlin.math.roundToInt

// ---------------------------------------------------------------- mixage (plugin « Mixage », moteur 2.12, page 2.46)
// La table de la page web, une voie à la fois : fader, coupure et départs de l'entrée son et de la sirène, puis les retours.
private val MIX = Color(0xFF34D399)
private const val MIX_OFF = -40.0                        // fader tout en bas : fermé
private const val MIX_MAX = 6.0

private class Fx(val id: String, val name: String, val color: Color)
private val FXS = listOf(Fx("flt", "Filtre", Color(0xFFF472B6)), Fx("dly", "Délai", Color(0xFFFBBF24)),
    Fx("echo", "Écho", Color(0xFF38BDF8)), Fx("rev", "Réverb", Color(0xFFA78BFA)))
private val TABS = listOf("Entrée son", "Sirène", "Retours")

/** Réglages par défaut (EQDEF de la page), sans le bypass ni le routage. */
private val MIX_DEF = buildMap {
    for (c in listOf("in", "sir")) {
        put("mix_${c}_level", 0.0); put("mix_${c}_mute", 0.0)
        for (f in FXS) put("mix_${c}_${f.id}", 0.0)
    }
    for (f in FXS) { put("mix_${f.id}_ret", 0.0); put("mix_${f.id}_mute", 0.0) }
    put("mix_sir_echo", 50.0); put("mix_sir_rev", 30.0)
}

/** Course d'une table, comme les faders de la page : 0 dB aux quatre cinquièmes, de plus en plus serrée vers le bas. */
private fun mixPos(v: Double) = ((v.coerceIn(MIX_OFF, MIX_MAX) - MIX_OFF) / (MIX_MAX - MIX_OFF)).pow(1.6).toFloat()
private fun mixDb(p: Float) = snapHalf(MIX_OFF + p.toDouble().coerceIn(0.0, 1.0).pow(1 / 1.6) * (MIX_MAX - MIX_OFF))
private fun mixText(v: Double) = if (v <= MIX_OFF) "fermé" else db(v)

/** Effet : ce qui l'empêche de sonner (plugin arrêté, bypass, filtre en série), ou null s'il est en service. */
private fun fxOff(eq: Map<String, Double>, id: String): String? = when (id) {
    "flt" -> if (!eq.flag("flt_on")) "plugin arrêté" else if (eq.v("mix_flt_pos") != 0.0) "en série"
        else if (eq.flag("flt_bypass") && (eq["flt2_bypass"] ?: 1.0) != 0.0) "bypass" else null
    "dly" -> if (!eq.flag("dly_on")) "plugin arrêté" else if (eq.flag("dly_bypass")) "bypass" else null
    else -> if (!eq.flag("fx_on")) "plugin arrêté" else if (eq.flag("fx_bypass")) "bypass" else null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MixSection(vm: ServerViewModel, eq: Map<String, Double>) {
    val on = !eq.flag("mix_bypass")
    var tab by rememberSaveable("mix_tab") { mutableIntStateOf(0) }
    Section("Mixage", Icons.Default.Tune, MIX,
        subtitle = if (on) "Entrée ${if (eq.flag("mix_in_mute")) "coupée" else mixText(eq.v("mix_in_level"))} · " +
            "sirène ${if (eq.flag("mix_sir_mute")) "coupée" else mixText(eq.v("mix_sir_level"))}"
            else "Contourné : effets en série",
        trailing = {
            ResetButton("mixage (bypass et routage gardés)") { vm.setEq(MIX_DEF) }
            Switch(on, { vm.setEq(mapOf("mix_bypass" to if (it) 0.0 else 1.0)) },
                modifier = Modifier.semantics { contentDescription = "Mixage en service" })
        }) {
        PresetRow(vm, "mixer", 3, MIX, compact = true)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            TABS.forEachIndexed { i, t ->
                SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, TABS.size),
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = MIX.copy(alpha = 0.22f), activeContentColor = MIX),
                    icon = {}) { Text(t, maxLines = 1, fontSize = 12.sp) }
            }
        }
        if (tab < 2) {
            val c = if (tab == 0) "in" else "sir"
            if (tab == 1 && !eq.flag("sir_on")) Text("Plugin Sirène dub arrêté", style = MaterialTheme.typography.bodySmall, color = Pal.warn)
            Fader(vm, eq, "Fader", "mix_${c}_level", "mix_${c}_mute", TABS[tab], if (tab == 0) MIX else Color(0xFFFB7185))
            for (f in FXS) {
                val k = "mix_${c}_${f.id}"; val off = fxOff(eq, f.id)
                Param("Départ ${f.name}" + (off?.let { " · $it" } ?: ""), pct(eq.v(k)), eq.v(k).toFloat(), 0f..100f,
                    if (off == null) f.color else Pal.faint,
                    onReset = { vm.setEq(mapOf(k to MIX_DEF[k]!!)) }) { vm.setEq(mapOf(k to it.roundToInt().toDouble())) }
            }
        } else for (f in FXS) {
            val off = fxOff(eq, f.id)
            Fader(vm, eq, f.name + (off?.let { " · $it" } ?: ""), "mix_${f.id}_ret", "mix_${f.id}_mute", "Retour ${f.name}",
                if (off == null) f.color else Pal.faint)
        }
    }
}

/** Fader et sa coupure. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Fader(vm: ServerViewModel, eq: Map<String, Double>, label: String, key: String, muteKey: String, what: String, color: Color) {
    val mute = eq.flag(muteKey)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) {
            Param(label, mixText(eq.v(key)), mixPos(eq.v(key)), 0f..1f, if (mute) Pal.faint else color,
                onReset = { vm.setEq(mapOf(key to 0.0)) }) { vm.setEq(mapOf(key to mixDb(it))) }
        }
        FilterChip(mute, { vm.setEq(mapOf(muteKey to if (mute) 0.0 else 1.0)) }, { Text("Couper") },
            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = REC, selectedLabelColor = Color.White),
            modifier = Modifier.semantics { contentDescription = "Couper : $what" })
    }
}
