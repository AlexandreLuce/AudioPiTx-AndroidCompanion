package fr.audiopitx.companion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------- filtre résonant double (plugin « Filtre résonant » 2.0)
// Portage de la carte de la page web 2.32 (moteur 2.7) : deux filtres en série, un kill pour chacun.
private val FLT_C = listOf(Color(0xFFF472B6), Color(0xFF22D3EE))
private val FLT_TYPES = listOf("Bas", "Haut", "Bande")
private val FLT_NAMES = listOf("passe-bas", "passe-haut", "passe-bande")
private const val FLT_QMAX = 12.0
private const val FDB0 = -36.0
private const val FDB1 = 24.0

/** Réglages par défaut des deux filtres (EQDEF de la page, EQ_DEFAULT du moteur), sans les bypass. */
private val FLT_DEF = mapOf("flt_type" to 0.0, "flt_slope" to 0.0, "flt_freq" to 1000.0, "flt_res" to 25.0, "flt_gain" to 0.0,
    "flt_kill" to 0.0, "flt2_type" to 1.0, "flt2_slope" to 0.0, "flt2_freq" to 150.0, "flt2_res" to 25.0, "flt2_gain" to 0.0,
    "flt2_kill" to 0.0)

private fun pre(u: Int) = if (u == 0) "flt_" else "flt2_"

/** Q de chaque étage pour une résonance r (0 à 100 %), comme audiopitx-engine. */
private fun fltQ(type: Int, slope: Boolean, r: Double): List<Double> {
    val t = r / 100.0
    val q1 = sqrt(0.5) * (FLT_QMAX / sqrt(0.5)).pow(t)
    return if (type != 2 && slope) listOf(0.5411961, 1.306563 * (FLT_QMAX / 1.306563).pow(t)) else if (slope) listOf(q1, q1) else listOf(q1)
}

/** Module d'un biquad (b0 b1 b2, a0 a1 a2) à la pulsation w, dB. */
private fun magDb(b: DoubleArray, a: DoubleArray, w: Double): Double {
    val nr = b[0] + b[1] * cos(w) + b[2] * cos(2 * w); val ni = -(b[1] * sin(w) + b[2] * sin(2 * w))
    val dr = a[0] + a[1] * cos(w) + a[2] * cos(2 * w); val di = -(a[1] * sin(w) + a[2] * sin(2 * w))
    return 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
}

/** Filtres du « Audio EQ Cookbook » : même réponse que le SVF du moteur. Type 3 : réjecteur (kill du passe-bande). */
private fun coef(type: Int, w0: Double, q: Double): Pair<DoubleArray, DoubleArray> {
    val c = cos(w0); val al = sin(w0) / (2 * q)
    val b = when (type) {
        0 -> doubleArrayOf((1 - c) / 2, 1 - c, (1 - c) / 2)
        1 -> doubleArrayOf((1 + c) / 2, -(1 + c), (1 + c) / 2)
        2 -> doubleArrayOf(al, 0.0, -al)
        else -> doubleArrayOf(1.0, -2 * c, 1.0)
    }
    return b to doubleArrayOf(1 + al, -2 * c, 1 - al)
}

/** Réponse d'un filtre à la fréquence f, dB (gain et kill compris) ; 0 en bypass. */
private fun unitDb(eq: Map<String, Double>, u: Int, f: Double, fs: Double): Double {
    val p = pre(u)
    if (eq.flag(p + "bypass")) return 0.0
    val t = eq.v(p + "type").roundToInt().coerceIn(0, 2)
    val w0 = 2 * PI * eq.v(p + "freq").coerceAtMost(0.45 * fs) / fs
    val w = 2 * PI * f.coerceAtMost(0.499 * fs) / fs
    val kill = eq.flag(p + "kill")
    // kill : le complément (passe-bas -> passe-haut Butterworth, et l'inverse ; passe-bande -> réjecteur de même largeur)
    val kt = if (!kill) t else when (t) { 0 -> 1; 1 -> 0; else -> 3 }
    val qs = if (!kill) fltQ(t, eq.flag(p + "slope"), eq.v(p + "res"))
        else if (t == 2) listOf(fltQ(2, false, eq.v(p + "res"))[0]) else fltQ(kt, eq.flag(p + "slope"), 0.0)
    return qs.sumOf { q -> coef(kt, w0, q).let { (b, a) -> magDb(b, a, w) } } + eq.v(p + "gain")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterSection(vm: ServerViewModel, eq: Map<String, Double>, fs: Double) {
    val act = (0..1).map { !eq.flag(pre(it) + "bypass") }
    val peak = if (act.any { it }) (0..120).maxOf { i ->
        val f = F_LO * (F_HI / F_LO).pow(i / 120.0); unitDb(eq, 0, f, fs) + unitDb(eq, 1, f, fs)
    } else 0.0
    fun desc(u: Int): String {
        val p = pre(u)
        return if (!act[u]) "contourné" else if (eq.flag(p + "kill")) "KILL" else
            "${FLT_NAMES[eq.v(p + "type").roundToInt().coerceIn(0, 2)]} ${hz(eq.v(p + "freq"))}"
    }
    Section("Filtre résonant", Icons.Default.FilterAlt, FLT_C[0],
        subtitle = if (act.none { it }) "Contourné : le son passe sans filtre" else "1 : ${desc(0)} · 2 : ${desc(1)}",
        trailing = { ResetButton("les deux filtres (bypass gardés)") { vm.setEq(FLT_DEF) } }) {
        PresetRow(vm, "filter", 3, FLT_C[0], compact = true)
        FltCurve(vm, eq, fs, act)
        if (peak > 6) Text("Gain maximal ${db(peak)} : baisser le gain si la sortie sature",
            style = MaterialTheme.typography.bodySmall, color = Pal.warn)
        for (u in 0..1) FilterUnit(vm, eq, u, act[u])
    }
}

/** Courbe des deux filtres en série ; glisser un point : fréquence (horizontal) et résonance (vertical). */
@Composable
private fun FltCurve(vm: ServerViewModel, eq: Map<String, Double>, fs: Double, act: List<Boolean>) {
    val cur by rememberUpdatedState(eq)
    val drag = remember { intArrayOf(-1) }
    fun dot(u: Int, w: Float, h: Float) = Offset(xOf(cur.v(pre(u) + "freq").coerceAtMost(0.45 * fs)) * w,
        (1f - cur.v(pre(u) + "res").toFloat() / 100f) * h)
    Canvas(
        Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).background(Pal.ink)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { p ->
                        val w = size.width.toFloat(); val h = size.height.toFloat()
                        drag[0] = (0..1).filter { !cur.flag(pre(it) + "bypass") }
                            .minByOrNull { dot(it, w, h).let { q -> hypot(q.x - p.x, q.y - p.y) } } ?: -1
                    },
                    onDragEnd = { drag[0] = -1 }, onDragCancel = { drag[0] = -1 },
                ) { change, _ ->
                    val u = drag[0]
                    if (u < 0) return@detectDragGestures
                    change.consume()
                    val p = pre(u)
                    vm.setEq(mapOf(p + "freq" to snapHz(fOf(change.position.x / size.width)),
                        p + "res" to (100 * (1 - change.position.y / size.height)).roundToInt().coerceIn(0, 100).toDouble()))
                }
            },
    ) {
        val w = size.width; val h = size.height
        fun y(db: Double) = ((FDB1 - db.coerceIn(FDB0, FDB1)) / (FDB1 - FDB0)).toFloat() * h
        for (d in listOf(-24.0, -12.0, 0.0, 12.0)) drawLine(Color(if (d == 0.0) 0x40FFFFFF else 0x14FFFFFF), Offset(0f, y(d)), Offset(w, y(d)), 1.dp.toPx())
        for (f in listOf(100.0, 1000.0, 10000.0)) { val x = xOf(f) * w; drawLine(Color(0x14FFFFFF), Offset(x, 0f), Offset(x, h), 1.dp.toPx()) }
        val n = 160
        val a = DoubleArray(n + 1); val b = DoubleArray(n + 1)
        for (i in 0..n) { val f = fOf(i / n.toFloat()); a[i] = unitDb(eq, 0, f, fs); b[i] = unitDb(eq, 1, f, fs) }
        fun path(v: (Int) -> Double) = Path().apply { for (i in 0..n) { val x = i / n.toFloat() * w; if (i == 0) moveTo(x, y(v(i))) else lineTo(x, y(v(i))) } }
        // chaque filtre (s'ils agissent tous les deux), puis la courbe d'ensemble
        if (act[0] && act[1]) for (u in 0..1) drawPath(path { if (u == 0) a[it] else b[it] }, FLT_C[u].copy(alpha = 0.55f),
            style = Stroke(1.5.dp.toPx()))
        val total = path { a[it] + b[it] }
        val on = act.any { it }
        val fill = Path().apply { addPath(total); lineTo(w, h); lineTo(0f, h); close() }
        drawPath(fill, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (on) 0.14f else 0.04f), Color.Transparent)))
        drawPath(total, if (on) Color(0xFFF1F5F9) else Pal.faint, style = Stroke(2.5.dp.toPx()))
        for (u in 0..1) {
            if (!act[u]) continue
            val c = if (eq.flag(pre(u) + "kill")) Pal.bad else FLT_C[u]
            val p = dot(u, w, h)
            drawCircle(c.copy(alpha = 0.25f), 14.dp.toPx(), p)
            drawCircle(c, 7.dp.toPx(), p)
            drawCircle(Pal.ink, 2.5.dp.toPx(), p)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterUnit(vm: ServerViewModel, eq: Map<String, Double>, u: Int, on: Boolean) {
    val p = pre(u); val c = FLT_C[u]
    val type = eq.v(p + "type").roundToInt().coerceIn(0, 2)
    val slope = eq.flag(p + "slope")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card2)
        .border(1.dp, if (on) c.copy(alpha = 0.45f) else Pal.line, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Dot(if (on) c else Pal.faint, 10)
            Text("Filtre ${u + 1}", style = MaterialTheme.typography.titleSmall, color = if (on) c else Pal.muted,
                modifier = Modifier.weight(1f))
            KillButton(vm, eq, p + "kill", on, "Kill du filtre ${u + 1}")
            Switch(on, { vm.setEq(mapOf(p + "bypass" to if (it) 0.0 else 1.0)) },
                modifier = Modifier.semantics { contentDescription = "Filtre ${u + 1} en service" })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(3f)) {
                FLT_TYPES.forEachIndexed { i, t ->
                    SegmentedButton(type == i, { vm.setEq(mapOf(p + "type" to i.toDouble())) }, SegmentedButtonDefaults.itemShape(i, 3),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = c.copy(alpha = 0.22f), activeContentColor = c),
                        icon = {}) { Text(t, maxLines = 1, fontSize = 12.sp) }
                }
            }
            SingleChoiceSegmentedButtonRow(Modifier.weight(2f)) {
                listOf(false to "12", true to "24").forEachIndexed { i, (v, t) ->
                    SegmentedButton(slope == v, { vm.setEq(mapOf(p + "slope" to if (v) 1.0 else 0.0)) }, SegmentedButtonDefaults.itemShape(i, 2),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = c.copy(alpha = 0.22f), activeContentColor = c),
                        icon = {}) { Text("$t dB", maxLines = 1, fontSize = 12.sp) }
                }
            }
        }
        val lr = ln(F_HI / F_LO)
        Param("Fréquence", hz(eq.v(p + "freq")), (ln(eq.v(p + "freq").coerceAtLeast(F_LO) / F_LO) / lr).toFloat(), 0f..1f, c,
            onReset = { vm.setEq(mapOf(p + "freq" to FLT_DEF[p + "freq"]!!)) }) {
            vm.setEq(mapOf(p + "freq" to snapHz(F_LO * (F_HI / F_LO).pow(it.toDouble()))))
        }
        Param("Résonance", "${eq.v(p + "res").roundToInt()} %", eq.v(p + "res").toFloat(), 0f..100f, c,
            onReset = { vm.setEq(mapOf(p + "res" to FLT_DEF[p + "res"]!!)) }) { vm.setEq(mapOf(p + "res" to it.roundToInt().toDouble())) }
        Param("Gain", db(eq.v(p + "gain")), eq.v(p + "gain").toFloat(), -24f..12f, c,
            onReset = { vm.setEq(mapOf(p + "gain" to 0.0)) }) { vm.setEq(mapOf(p + "gain" to snapHalf(it.toDouble()))) }
    }
}

/** Kill : appui bref = bascule ; appui long (≥ 300 ms) = coupé seulement tant que le doigt reste posé (comme la page). */
@Composable
internal fun KillButton(vm: ServerViewModel, eq: Map<String, Double>, key: String, enabled: Boolean, label: String) {
    val cur by rememberUpdatedState(eq)
    val k = eq.flag(key)
    Box(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (k && enabled) Pal.bad.copy(alpha = 0.85f) else Color.Transparent)
            .border(1.dp, if (k && enabled) Pal.bad else Pal.bad.copy(alpha = if (enabled) 0.6f else 0.25f), RoundedCornerShape(10.dp))
            .semantics {
                role = Role.Switch; contentDescription = label
                stateDescription = if (k) "coupé" else "ouvert"
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val t0 = System.currentTimeMillis()
                    val was = cur.flag(key)
                    if (!was) vm.setEq(mapOf(key to 1.0))
                    val up = waitForUpOrCancellation()
                    // doigt parti faire défiler la page : on revient à l'état d'avant (pas de kill laissé par mégarde)
                    if (up == null) { if (!was) vm.setEq(mapOf(key to 0.0)) }
                    else if (was || System.currentTimeMillis() - t0 >= 300) vm.setEq(mapOf(key to 0.0))
                }
            }
            .heightIn(min = 36.dp).width(64.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("KILL", fontWeight = FontWeight.Bold, fontSize = 13.sp,
            color = if (k && enabled) Color.White else Pal.bad.copy(alpha = if (enabled) 1f else 0.4f))
    }
}
