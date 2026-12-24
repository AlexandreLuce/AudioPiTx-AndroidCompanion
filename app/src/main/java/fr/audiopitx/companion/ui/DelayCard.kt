package fr.audiopitx.companion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------- délai analogique (plugin « Délai analogique »)
// Portage de la carte de la page web 2.32 (moteur 2.6 ou plus) : bande ou BBD, mêmes réglages, mêmes bornes.
private val DLY = Color(0xFFF59E0B)
private const val DXDB = -60.0

/** Réglages par défaut (EQDEF de la page, EQ_DEFAULT du moteur), sans le bypass. */
private val DLY_DEF = mapOf("dly_mode" to 0.0, "dly_time" to 350.0, "dly_fb" to 35.0, "dly_mix" to 30.0, "dly_tone" to 4500.0,
    "dly_low" to 80.0, "dly_drive" to 20.0, "dly_mod" to 20.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DelaySection(vm: ServerViewModel, eq: Map<String, Double>, trail: Boolean) {
    val on = !eq.flag("dly_bypass")
    val bbd = eq.flag("dly_mode")
    Section("Délai analogique", Icons.Default.Timer, DLY,
        subtitle = if (on) "${if (bbd) "BBD" else "Bande"} · ${ms(eq.v("dly_time"))} · mélange ${pct(eq.v("dly_mix"))}"
            else if (trail) "Contourné : répétitions en train de s'éteindre"
            else "Contourné : le son passe sans délai",
        trailing = {
            if (!on && trail) Pill("TRAÎNE", DLY, Modifier.padding(end = 6.dp))
            ResetButton("délai (bypass gardé)") { vm.setEq(DLY_DEF) }
            Switch(on, { vm.setEq(mapOf("dly_bypass" to if (it) 0.0 else 1.0)) })
        }) {
        PresetRow(vm, "delay", 3, DLY, compact = true)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                listOf(false to "Bande", true to "BBD").forEachIndexed { i, (v, t) ->
                    SegmentedButton(bbd == v, { vm.setEq(mapOf("dly_mode" to if (v) 1.0 else 0.0)) }, SegmentedButtonDefaults.itemShape(i, 2),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = DLY.copy(alpha = 0.22f), activeContentColor = DLY),
                        icon = {}) { Text(t, maxLines = 1, fontSize = 12.sp) }
                }
            }
            TapButton(DLY) { vm.setEq(mapOf("dly_time" to it)) }
        }
        DlyGraph(eq, on)
        DlyInfo(eq)
        Param("Mélange", pct(eq.v("dly_mix")), eq.v("dly_mix").toFloat(), 0f..100f, DLY,
            onReset = { vm.setEq(mapOf("dly_mix" to DLY_DEF["dly_mix"]!!)) }) { vm.setEq(mapOf("dly_mix" to it.roundToInt().toDouble())) }
        Param("Temps", ms(eq.v("dly_time")), logPos(eq.v("dly_time"), 10.0, 2000.0), 0f..1f, DLY,
            onReset = { vm.setEq(mapOf("dly_time" to DLY_DEF["dly_time"]!!)) }) {
            val v = logVal(it, 10.0, 2000.0)
            val s = if (v < 100) 1.0 else if (v < 1000) 5.0 else 10.0
            vm.setEq(mapOf("dly_time" to ((v / s).roundToInt() * s).coerceIn(10.0, 2000.0)))
        }
        Param("Répétitions", pct(eq.v("dly_fb")), eq.v("dly_fb").toFloat(), 0f..110f, if (eq.v("dly_fb") >= 100) Pal.warn else DLY,
            onReset = { vm.setEq(mapOf("dly_fb" to DLY_DEF["dly_fb"]!!)) }) { vm.setEq(mapOf("dly_fb" to it.roundToInt().toDouble())) }
        More("Couleur des répétitions", "dly_more") {
            Param("Tonalité", hz(eq.v("dly_tone")), logPos(eq.v("dly_tone"), 500.0, 20000.0), 0f..1f, DLY,
                onReset = { vm.setEq(mapOf("dly_tone" to DLY_DEF["dly_tone"]!!)) }) {
                vm.setEq(mapOf("dly_tone" to snapHz(logVal(it, 500.0, 20000.0)).coerceIn(500.0, 20000.0)))
            }
            Param("Coupe-bas", hz(eq.v("dly_low")), logPos(eq.v("dly_low"), 20.0, 1000.0), 0f..1f, DLY,
                onReset = { vm.setEq(mapOf("dly_low" to DLY_DEF["dly_low"]!!)) }) {
                vm.setEq(mapOf("dly_low" to snapHz(logVal(it, 20.0, 1000.0)).coerceIn(20.0, 1000.0)))
            }
            Param("Saturation", pct(eq.v("dly_drive")), eq.v("dly_drive").toFloat(), 0f..100f, DLY,
                onReset = { vm.setEq(mapOf("dly_drive" to DLY_DEF["dly_drive"]!!)) }) { vm.setEq(mapOf("dly_drive" to it.roundToInt().toDouble())) }
            Param(if (bbd) "Modulation (chorus)" else "Modulation (pleurage)", pct(eq.v("dly_mod")), eq.v("dly_mod").toFloat(), 0f..100f, DLY,
                onReset = { vm.setEq(mapOf("dly_mod" to DLY_DEF["dly_mod"]!!)) }) { vm.setEq(mapOf("dly_mod" to it.roundToInt().toDouble())) }
        }
    }
}

/** Répétitions dans le temps : son direct (gris), puis répétitions selon le mélange et les répétitions (comme la page). */
@Composable
private fun DlyGraph(eq: Map<String, Double>, on: Boolean) {
    val tm = rememberTextMeasurer()
    val label = TextStyle(color = Pal.faint, fontSize = 10.sp)
    val t = eq.v("dly_time") / 1000; val fb = eq.v("dly_fb") / 100; val a = eq.v("dly_mix") * PI / 200
    val dry = cos(a); val wet = sin(a); val held = fb >= 1
    val lead = if (wet > 1e-6) 20 * log10(wet) else Double.NEGATIVE_INFINITY
    val n = if (lead < DXDB) 0 else if (held) Int.MAX_VALUE else if (fb <= 0) 1
        else min(200, 1 + floor((lead - DXDB) / (-20 * log10(fb))).toInt())
    val need = max(if (held) min(8 * t, 8.0) else n.toDouble().coerceAtMost(200.0) * t, 0.3)
    val span = listOf(0.5, 1.0, 2.0, 3.0, 5.0, 8.0, 12.0, 20.0).firstOrNull { it >= need * 1.05 } ?: 20.0
    val alpha = if (on) 1f else 0.45f
    Canvas(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)).background(Pal.ink)) {
        val l = 30.dp.toPx(); val r = 8.dp.toPx(); val tp = 8.dp.toPx(); val b = 18.dp.toPx()
        val w = size.width; val h = size.height
        fun x(s: Double) = (l + s / span * (w - l - r)).toFloat()
        fun y(db: Double) = (tp + db.coerceIn(DXDB, 0.0) / DXDB * (h - tp - b)).toFloat()
        val step = if (span <= 1) 0.1 else if (span <= 3) 0.5 else if (span <= 8) 1.0 else 2.0
        var s = 0.0
        while (s <= span + 1e-9) {
            drawLine(Color(0x0EFFFFFF), Offset(x(s), tp), Offset(x(s), h - b), 1.dp.toPx())
            val txt = tm.measure(nfMax(s, 1) + if (s == 0.0) " s" else "", label)
            val tx = when { s == 0.0 -> x(s); s >= span - 1e-9 -> x(s) - txt.size.width; else -> x(s) - txt.size.width / 2 }
            drawText(txt, topLeft = Offset(tx, h - b + 2.dp.toPx()))
            s += step
        }
        for (d in listOf(0.0, -20.0, -40.0, -60.0)) {
            drawLine(Color(if (d == 0.0) 0x33FFFFFF else 0x0EFFFFFF), Offset(l, y(d)), Offset(w - r, y(d)), 1.dp.toPx())
            val txt = tm.measure(nf(d), label)
            drawText(txt, topLeft = Offset(l - 4.dp.toPx() - txt.size.width, y(d) - txt.size.height / 2))
        }
        if (dry > 1e-6) drawLine(Color(0x59FFFFFF), Offset(x(0.0), y(DXDB)), Offset(x(0.0), y(20 * log10(dry))), 3.dp.toPx(), cap = StrokeCap.Round)
        var k = 1
        while (k <= n && k * t <= span) {
            val db = lead + if (held) 0.0 else (k - 1) * 20 * log10(max(fb, 1e-9))
            drawLine((if (held) Pal.warn else DLY).copy(alpha = alpha), Offset(x(k * t), y(DXDB)), Offset(x(k * t), y(db)), 3.dp.toPx(),
                cap = StrokeCap.Round, pathEffect = if (held) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null)
            k++
        }
    }
}

/** En direct : le tempo (pour le caler sur la musique) et les alertes ; le reste se lit sur le graphique. */
@Composable
private fun DlyInfo(eq: Map<String, Double>) {
    val t = eq.v("dly_time").coerceAtLeast(10.0)
    val bpm = (60000 / t).roundToInt()
    val bw = 819.2 / (t / 1000)                          // BBD : 4096 étages
    val held = eq.v("dly_fb") >= 100 && eq.v("dly_mix") > 0
    val parts = buildList {
        if (bpm in 30..300) add("$bpm BPM")
        if (eq.flag("dly_mode") && bw < eq.v("dly_tone")) add("aigus limités à ${hz(snapHz(bw))} par le temps")
        if (held) add("auto-oscillation : les répétitions ne s'éteignent plus")
    }
    if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
        color = if (held) Pal.warn else Pal.muted)
}
