package fr.audiopitx.companion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------- sirène dub (plugin « Sirène dub », moteur 2.7)
// Portage de la carte de la page web 2.32 : pad à tenir, maintien, oscillateur, modulation, enveloppe.
private val SIR_C = Color(0xFFEF4444)

/** Réglages par défaut (EQDEF de la page, EQ_DEFAULT du moteur). */
private val SIR_DEF = mapOf("sir_wave" to 2.0, "sir_pitch" to 600.0, "sir_lfo" to 1.0, "sir_rate" to 4.0, "sir_depth" to 5.0,
    "sir_sweep" to -12.0, "sir_attack" to 5.0, "sir_release" to 600.0, "sir_tone" to 6000.0, "sir_level" to -18.0)
private val WAVES = listOf("Sinus", "Triangle", "Carré", "Dent de scie")
private val LFOS = listOf("Sinus", "Triangle", "Carré (deux notes)", "Rampe montante", "Rampe descendante")

private fun st(v: Double) = (if (v > 0) "+" else if (v < 0) "−" else "") + nfMax(abs(v), 1) + "\u00A0dt"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SirenSection(vm: ServerViewModel, eq: Map<String, Double>, gate: Boolean?, act: Boolean?) {
    val latch by vm.sirenLatch.collectAsState()
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(gate) { gate?.let { vm.sirenSeen(it) } }
    DisposableEffect(Unit) { onDispose { if (held) vm.sirenHold(false) } }      // carte quittée en tenant le pad
    val live = held || latch || gate == true || act == true
    Section("Sirène dub", Icons.Default.Campaign, SIR_C,
        subtitle = "${WAVES[eq.v("sir_wave").roundToInt().coerceIn(0, 3)]} ${hz(eq.v("sir_pitch"))} · ${db(eq.v("sir_level"))}FS",
        trailing = {
            if (live) Pill("SONNE", SIR_C, Modifier.padding(end = 6.dp))
            ResetButton("sirène") { vm.setEq(SIR_DEF) }
        }) {
        PresetRow(vm, "siren", 3, SIR_C, compact = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // pad : sonne tant que le doigt reste posé (renouvelé chaque seconde, relâchée par le Pi si l'appli disparaît)
            val lit = held || latch || gate == true
            Box(
                Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (lit) SIR_C else SIR_C.copy(alpha = 0.12f))
                    .border(2.dp, SIR_C, RoundedCornerShape(16.dp))
                    .semantics { role = Role.Button; contentDescription = "Sirène : tenir pour la faire sonner" }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false).consume()
                            held = true; vm.sirenHold(true)
                            // le pad garde le doigt : la page ne défile pas depuis lui
                            do {
                                val ev = awaitPointerEvent()
                                ev.changes.forEach { it.consume() }
                            } while (ev.changes.any { it.pressed })
                            held = false; vm.sirenHold(false)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("SIRÈNE", fontWeight = FontWeight.Black, fontSize = 20.sp, letterSpacing = 2.sp,
                    color = if (lit) Color.White else SIR_C)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(latch, { vm.sirenLatch(it) },
                    modifier = Modifier.semantics { contentDescription = "Sirène maintenue (10 min au plus)" })
                Text("Maintenir", style = MaterialTheme.typography.labelMedium, color = if (latch) SIR_C else Pal.muted)
            }
        }
        Param("Hauteur", hz(eq.v("sir_pitch")), logPos(eq.v("sir_pitch"), 30.0, 5000.0), 0f..1f, SIR_C,
            onReset = { vm.setEq(mapOf("sir_pitch" to SIR_DEF["sir_pitch"]!!)) }) {
            vm.setEq(mapOf("sir_pitch" to snapHz(logVal(it, 30.0, 5000.0)).coerceIn(30.0, 5000.0)))
        }
        Param("Niveau", db(eq.v("sir_level")) + "FS", eq.v("sir_level").toFloat(), -60f..-3f, SIR_C,
            onReset = { vm.setEq(mapOf("sir_level" to SIR_DEF["sir_level"]!!)) }) { vm.setEq(mapOf("sir_level" to snapHalf(it.toDouble()))) }
        More("Son, modulation et enveloppe", "sir_more") {
            WaveRow("Oscillateur", WAVES, eq.v("sir_wave").roundToInt()) { vm.setEq(mapOf("sir_wave" to it.toDouble())) }
            Param("Tonalité", hz(eq.v("sir_tone")), logPos(eq.v("sir_tone"), 200.0, 20000.0), 0f..1f, SIR_C,
                onReset = { vm.setEq(mapOf("sir_tone" to SIR_DEF["sir_tone"]!!)) }) {
                vm.setEq(mapOf("sir_tone" to snapHz(logVal(it, 200.0, 20000.0)).coerceIn(200.0, 20000.0)))
            }
            WaveRow("Modulation", LFOS, eq.v("sir_lfo").roundToInt()) { vm.setEq(mapOf("sir_lfo" to it.toDouble())) }
            val rate = eq.v("sir_rate")
            Param("Vitesse", nf(rate, if (rate < 1) 2 else if (rate < 10) 1 else 0) + "\u00A0Hz", logPos(rate, 0.05, 40.0), 0f..1f, SIR_C,
                onReset = { vm.setEq(mapOf("sir_rate" to SIR_DEF["sir_rate"]!!)) }) {
                val v = logVal(it, 0.05, 40.0)
                vm.setEq(mapOf("sir_rate" to (if (v < 1) (v * 100).roundToInt() / 100.0 else if (v < 10) (v * 10).roundToInt() / 10.0
                    else v.roundToInt().toDouble()).coerceIn(0.05, 40.0)))
            }
            Param("Profondeur", "±" + nfMax(eq.v("sir_depth"), 1) + "\u00A0dt", eq.v("sir_depth").toFloat(), 0f..24f, SIR_C,
                onReset = { vm.setEq(mapOf("sir_depth" to SIR_DEF["sir_depth"]!!)) }) { vm.setEq(mapOf("sir_depth" to snapHalf(it.toDouble()))) }
            Param("Attaque", ms(eq.v("sir_attack")), logPos(eq.v("sir_attack"), 1.0, 2000.0), 0f..1f, SIR_C,
                onReset = { vm.setEq(mapOf("sir_attack" to SIR_DEF["sir_attack"]!!)) }) {
                vm.setEq(mapOf("sir_attack" to logVal(it, 1.0, 2000.0).roundToInt().toDouble()))
            }
            Param("Relâchement", ms(eq.v("sir_release")), logPos(eq.v("sir_release"), 5.0, 8000.0), 0f..1f, SIR_C,
                onReset = { vm.setEq(mapOf("sir_release" to SIR_DEF["sir_release"]!!)) }) {
                val v = logVal(it, 5.0, 8000.0)
                vm.setEq(mapOf("sir_release" to (if (v < 100) v.roundToInt().toDouble() else (v / 10).roundToInt() * 10.0).coerceIn(5.0, 8000.0)))
            }
            Param("Glissé au relâchement", st(eq.v("sir_sweep")), eq.v("sir_sweep").toFloat(), -36f..36f, SIR_C,
                onReset = { vm.setEq(mapOf("sir_sweep" to SIR_DEF["sir_sweep"]!!)) }) { vm.setEq(mapOf("sir_sweep" to it.roundToInt().toDouble())) }
        }
    }
}

/** Choix d'une forme d'onde : boutons dessinés (comme les icônes de la page). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaveRow(title: String, names: List<String>, sel: Int, onSel: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title.uppercase(), style = Mono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = Pal.muted,
            modifier = Modifier.width(96.dp))
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
            names.forEachIndexed { i, n ->
                SegmentedButton(sel == i, { onSel(i) }, SegmentedButtonDefaults.itemShape(i, names.size),
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = SIR_C.copy(alpha = 0.22f), activeContentColor = SIR_C,
                        inactiveContentColor = Pal.muted),
                    modifier = Modifier.semantics { contentDescription = "$title : $n" },
                    icon = {}) { WaveIcon(i, sel == i) }
            }
        }
    }
}

@Composable
private fun WaveIcon(kind: Int, on: Boolean) {
    val c = if (on) SIR_C else Pal.muted
    Canvas(Modifier.size(width = 26.dp, height = 14.dp)) {
        val w = size.width; val h = size.height
        fun px(x: Float) = x / 24f * w
        fun py(y: Float) = y / 12f * h
        val p = Path()
        when (kind) {
            0 -> for (i in 0..48) { val x = 1f + i * 22f / 48; val y = 6f - 4f * sin(i / 48.0 * 3 * PI).toFloat()
                if (i == 0) p.moveTo(px(x), py(y)) else p.lineTo(px(x), py(y)) }
            1 -> { p.moveTo(px(1f), py(9f)); p.lineTo(px(6.5f), py(2f)); p.lineTo(px(12f), py(9f)); p.lineTo(px(17.5f), py(2f)); p.lineTo(px(23f), py(9f)) }
            2 -> { p.moveTo(px(1f), py(9f)); for ((x, y) in listOf(1f to 3f, 7f to 3f, 7f to 9f, 13f to 9f, 13f to 3f, 19f to 3f, 19f to 9f, 23f to 9f)) p.lineTo(px(x), py(y)) }
            3 -> { p.moveTo(px(1f), py(9f)); for ((x, y) in listOf(9f to 3f, 9f to 9f, 17f to 3f, 17f to 9f, 23f to 4.5f)) p.lineTo(px(x), py(y)) }
            else -> { p.moveTo(px(1f), py(3f)); for ((x, y) in listOf(9f to 9f, 9f to 3f, 17f to 9f, 17f to 3f, 23f to 7.5f)) p.lineTo(px(x), py(y)) }
        }
        drawPath(p, c, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
