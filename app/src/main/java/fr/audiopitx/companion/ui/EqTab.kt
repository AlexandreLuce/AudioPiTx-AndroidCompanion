package fr.audiopitx.companion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsInputComponent
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Bornes des 4 bandes, identiques à audiopitx-emitter et à la page web (EQ_BANDS). */
private data class Band(val name: String, val short: String, val fmin: Double, val fmax: Double, val canShelf: Boolean,
                        val shelf: Double, val freq: Double, val q: Double)

private val BANDS = listOf(
    Band("Graves", "Graves", 20.0, 2000.0, true, 1.0, 100.0, 0.71),
    Band("Bas-médium", "Bas-méd.", 40.0, 8000.0, false, 0.0, 400.0, 1.0),
    Band("Haut-médium", "Haut-méd.", 200.0, 16000.0, false, 0.0, 2500.0, 1.0),
    Band("Aigus", "Aigus", 1000.0, 20000.0, true, 1.0, 8000.0, 0.71),
)
private const val F_LO = 20.0
private const val F_HI = 20000.0
private const val DB_TOP = 15.0
private const val DB_BOT = -25.0
private const val KILL_DB = -40.0

private fun Map<String, Double>.v(k: String) = this[k] ?: 0.0
private fun Map<String, Double>.flag(k: String) = (this[k] ?: 0.0) != 0.0

/** Réponse d'une bande en dB à la fréquence f (biquads RBJ, comme design() dans audiopitx_emitter.c). */
private fun bandDb(eq: Map<String, Double>, i: Int, f: Double, fs: Double): Double {
    val n = i + 1
    val g = when { eq.flag("b${n}_byp") -> 0.0; eq.flag("b${n}_kill") -> KILL_DB; else -> eq.v("b${n}_gain") }
    if (g == 0.0) return 0.0
    val f0 = eq.v("b${n}_freq").coerceIn(10.0, fs * 0.49)
    val q = eq.v("b${n}_q").coerceAtLeast(0.1)
    val a = 10.0.pow(g / 40)
    val w0 = 2 * PI * f0 / fs
    val c = cos(w0)
    val al = sin(w0) / (2 * q)
    val shelf = BANDS[i].canShelf && eq.flag("b${n}_shelf")
    val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
    if (!shelf) {
        b0 = 1 + al * a; b1 = -2 * c; b2 = 1 - al * a
        a0 = 1 + al / a; a1 = -2 * c; a2 = 1 - al / a
    } else {
        val sa = 2 * sqrt(a) * al
        if (i == 0) {                                     // plateau bas
            b0 = a * ((a + 1) - (a - 1) * c + sa); b1 = 2 * a * ((a - 1) - (a + 1) * c); b2 = a * ((a + 1) - (a - 1) * c - sa)
            a0 = (a + 1) + (a - 1) * c + sa; a1 = -2 * ((a - 1) + (a + 1) * c); a2 = (a + 1) + (a - 1) * c - sa
        } else {                                          // plateau haut
            b0 = a * ((a + 1) + (a - 1) * c + sa); b1 = -2 * a * ((a - 1) + (a + 1) * c); b2 = a * ((a + 1) + (a - 1) * c - sa)
            a0 = (a + 1) - (a - 1) * c + sa; a1 = 2 * ((a - 1) - (a + 1) * c); a2 = (a + 1) - (a - 1) * c - sa
        }
    }
    val w = 2 * PI * f / fs
    val nr = b0 + b1 * cos(w) + b2 * cos(2 * w); val ni = -(b1 * sin(w) + b2 * sin(2 * w))
    val dr = a0 + a1 * cos(w) + a2 * cos(2 * w); val di = -(a1 * sin(w) + a2 * sin(2 * w))
    return 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
}

private fun totalDb(eq: Map<String, Double>, f: Double, fs: Double) =
    if (eq.flag("bypass")) 0.0 else eq.v("gain") + BANDS.indices.sumOf { bandDb(eq, it, f, fs) }

private fun xOf(f: Double) = (ln(f / F_LO) / ln(F_HI / F_LO)).toFloat()
private fun fOf(x: Float) = F_LO * (F_HI / F_LO).pow(x.toDouble().coerceIn(0.0, 1.0))
private fun yOf(db: Double) = ((DB_TOP - db.coerceIn(DB_BOT, DB_TOP)) / (DB_TOP - DB_BOT)).toFloat()
private fun dbOf(y: Float) = DB_TOP - y * (DB_TOP - DB_BOT)

private fun snapHz(f: Double) = when { f < 100 -> (f * 2).roundToInt() / 2.0; f < 1000 -> f.roundToInt().toDouble(); else -> (f / 10).roundToInt() * 10.0 }
private fun snapHalf(v: Double) = (v * 2).roundToInt() / 2.0
fun hz(f: Double) = if (f >= 1000) "${nf(f / 1000, if (f >= 10000) 1 else 2)} kHz" else "${nf(f, if (f < 100) 1 else 0)} Hz"
private fun db(v: Double) = (if (v > 0) "+" else "") + nf(v, 1) + " dB"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqTab(vm: ServerViewModel, st: JSONObject) {
    val eqState by vm.eq.collectAsState()
    WhileVisible(vm) { vm.loadEq() }
    val eq = eqState ?: run {
        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    var sel by rememberSaveable { mutableIntStateOf(0) }
    val fs = st.obj("emitter")?.optDouble("rate")?.takeIf { it > 0 } ?: 48000.0
    val on = !eq.flag("bypass")

    // Gain d'entrée (émetteur 1.10 / page 2.12 ou plus) : avant l'égaliseur et les vumètres d'entrée, même en bypass
    if ("in_gain" in eq) Section("Gain d'entrée", Icons.Default.SettingsInputComponent, Pal.dlna,
        subtitle = "Relève une source trop faible (les cartes ADC n'ont pas de réglage) · viser des crêtes vers −6 dBFS") {
        Param("Gain", db(eq.v("in_gain")), eq.v("in_gain").toFloat(), -12f..24f, Pal.dlna,
            onReset = { vm.setEq(mapOf("in_gain" to 0.0)) }) { vm.setEq(mapOf("in_gain" to snapHalf(it.toDouble()))) }
    }

    Section("Égaliseur paramétrique", Icons.Default.Tune, Pal.acc,
        subtitle = if (on) "4 bandes + gain général · glissez les points sur la courbe"
            else if ("in_gain" in eq) "Contourné : ni égaliseur ni gain général (le gain d'entrée reste appliqué)"
            else "Contourné : le son passe sans modification",
        trailing = { Switch(on, { vm.setEq(mapOf("bypass" to if (it) 0.0 else 1.0)) }) }) {
        EqCurve(eq, fs, sel, on, onSelect = { sel = it }, onDrag = { i, f, g ->
            val n = i + 1
            val b = BANDS[i]
            vm.setEq(buildMap {
                put("b${n}_freq", snapHz(f.coerceIn(b.fmin, b.fmax)))
                if (!eq.flag("b${n}_kill") && !eq.flag("b${n}_byp")) put("b${n}_gain", snapHalf(g.coerceIn(-12.0, 12.0)))
            })
        })
        // Coupure rapide de bande (« kill ») : gros boutons, comme sur une table de mixage DJ
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BANDS.forEachIndexed { i, b ->
                val k = eq.flag("b${i + 1}_kill")
                val color = Pal.bands[i]
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(if (k) Pal.bad.copy(alpha = 0.85f) else Pal.card2)
                        .border(1.dp, if (k) Pal.bad else color.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .clickable { vm.setEq(mapOf("b${i + 1}_kill" to if (k) 0.0 else 1.0)) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("KILL", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (k) Color.White else color)
                    Text(b.short, fontSize = 11.sp, color = if (k) Color.White else Pal.muted)
                }
            }
        }
        Param("Gain général", db(eq.v("gain")), eq.v("gain").toFloat(), -24f..12f, Pal.acc,
            onReset = { vm.setEq(mapOf("gain" to 0.0)) }) { vm.setEq(mapOf("gain" to snapHalf(it.toDouble()))) }
    }

    // ---------------------------------------------------------------- bande choisie
    val n = sel + 1
    val b = BANDS[sel]
    val color = Pal.bands[sel]
    val shelf = b.canShelf && eq.flag("b${n}_shelf")
    val qMax = if (shelf) 2.0 else 5.0
    Section("Bande $n · ${b.name}", Icons.Default.Tune, color,
        subtitle = "${hz(b.fmin)} à ${hz(b.fmax)}" + when {
            eq.flag("b${n}_byp") -> " · neutre"; eq.flag("b${n}_kill") -> " · coupée (-40 dB)"; else -> ""
        }) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            BANDS.forEachIndexed { i, bb ->
                SegmentedButton(selected = sel == i, onClick = { sel = i }, shape = SegmentedButtonDefaults.itemShape(i, BANDS.size),
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = Pal.bands[i].copy(alpha = 0.22f),
                        activeContentColor = Pal.bands[i]),
                    icon = {}) { Text(bb.short, maxLines = 1, fontSize = 12.sp) }
            }
        }
        Param("Gain", db(eq.v("b${n}_gain")), eq.v("b${n}_gain").toFloat(), -12f..12f, color,
            onReset = { vm.setEq(mapOf("b${n}_gain" to 0.0)) }) { vm.setEq(mapOf("b${n}_gain" to snapHalf(it.toDouble()))) }
        val lr = ln(b.fmax / b.fmin)
        Param("Fréquence", hz(eq.v("b${n}_freq")), (ln(eq.v("b${n}_freq") / b.fmin) / lr).toFloat(), 0f..1f, color,
            onReset = { vm.setEq(mapOf("b${n}_freq" to b.freq)) }) {
            vm.setEq(mapOf("b${n}_freq" to snapHz(b.fmin * (b.fmax / b.fmin).pow(it.toDouble()))))
        }
        val qr = ln(qMax / 0.3)
        Param(if (shelf) "Pente (Q)" else "Largeur (Q)", nf(eq.v("b${n}_q"), 2), (ln(eq.v("b${n}_q") / 0.3) / qr).toFloat(), 0f..1f, color,
            onReset = { vm.setEq(mapOf("b${n}_q" to b.q)) }) {
            vm.setEq(mapOf("b${n}_q" to ((0.3 * (qMax / 0.3).pow(it.toDouble())) * 100).roundToInt() / 100.0))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (b.canShelf) {
                FilterChip(selected = shelf, onClick = { vm.setEq(mapOf("b${n}_shelf" to if (shelf) 0.0 else 1.0)) },
                    label = { Text(if (shelf) "Plateau" else "Cloche") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = 0.22f)))
            }
            FilterChip(selected = eq.flag("b${n}_byp"), onClick = { vm.setEq(mapOf("b${n}_byp" to if (eq.flag("b${n}_byp")) 0.0 else 1.0)) },
                label = { Text("Neutre") })
            FilterChip(selected = eq.flag("b${n}_kill"), onClick = { vm.setEq(mapOf("b${n}_kill" to if (eq.flag("b${n}_kill")) 0.0 else 1.0)) },
                label = { Text("Kill") },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Pal.bad.copy(alpha = 0.3f)))
            Box(Modifier.weight(1f))
            TextButton(onClick = {
                vm.setEq(buildMap {
                    put("b${n}_gain", 0.0); put("b${n}_freq", b.freq); put("b${n}_q", b.q)
                    put("b${n}_kill", 0.0); put("b${n}_byp", 0.0)
                    if (b.canShelf) put("b${n}_shelf", b.shelf)
                })
            }) { Text("Réinitialiser") }
        }
    }
}

@Composable
private fun Param(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, color: Color,
                  onReset: () -> Unit, onChange: (Float) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Pal.muted, modifier = Modifier.weight(1f))
            Text(value, style = Mono.copy(fontSize = 14.sp), color = Pal.text,
                modifier = Modifier.clickable(onClick = onReset).padding(4.dp))
        }
        Slider(v.coerceIn(range.start, range.endInclusive), onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color, inactiveTrackColor = Pal.card2))
    }
}

@Composable
private fun EqCurve(eq: Map<String, Double>, fs: Double, sel: Int, on: Boolean,
                    onSelect: (Int) -> Unit, onDrag: (Int, Double, Double) -> Unit) {
    val cur by rememberUpdatedState(eq)
    val drag = remember { intArrayOf(-1) }
    fun point(i: Int, w: Float, h: Float): Offset {
        val n = i + 1
        val g = when { cur.flag("b${n}_byp") -> 0.0; cur.flag("b${n}_kill") -> DB_BOT; else -> cur.v("b${n}_gain") }
        return Offset(xOf(cur.v("b${n}_freq")) * w, yOf(g) * h)
    }
    fun nearest(p: Offset, w: Float, h: Float) = BANDS.indices.minBy { point(it, w, h).let { q -> hypot(q.x - p.x, q.y - p.y) } }

    Canvas(
        Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x33000000))
            .pointerInput(Unit) {
                detectTapGestures { p -> onSelect(nearest(p, size.width.toFloat(), size.height.toFloat())) }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { p ->
                        drag[0] = nearest(p, size.width.toFloat(), size.height.toFloat()); onSelect(drag[0])
                    },
                    onDragEnd = { drag[0] = -1 }, onDragCancel = { drag[0] = -1 },
                ) { change, _ ->
                    change.consume()
                    val i = drag[0]
                    if (i >= 0) onDrag(i, fOf(change.position.x / size.width), dbOf(change.position.y / size.height))
                }
            },
    ) {
        val w = size.width; val h = size.height
        val grid = Color(0x14FFFFFF)
        for (f in listOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0)) {
            val x = xOf(f) * w
            drawLine(if (f == 100.0 || f == 1000.0 || f == 10000.0) Color(0x26FFFFFF) else grid, Offset(x, 0f), Offset(x, h), 1f)
        }
        for (d in listOf(12.0, 6.0, -6.0, -12.0, -18.0, -24.0)) drawLine(grid, Offset(0f, yOf(d) * h), Offset(w, yOf(d) * h), 1f)
        drawLine(Color(0x40FFFFFF), Offset(0f, yOf(0.0) * h), Offset(w, yOf(0.0) * h), 1.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))

        // courbe totale
        val steps = 160
        val line = Path()
        for (k in 0..steps) {
            val x = k / steps.toFloat()
            val y = yOf(totalDb(eq, fOf(x), fs)) * h
            if (k == 0) line.moveTo(0f, y) else line.lineTo(x * w, y)
        }
        val fill = Path().apply { addPath(line); lineTo(w, yOf(0.0) * h); lineTo(0f, yOf(0.0) * h); close() }
        val col = if (on) Pal.acc else Pal.faint
        drawPath(fill, Brush.verticalGradient(listOf(col.copy(alpha = 0.28f), col.copy(alpha = 0.04f))))
        drawPath(line, col, style = Stroke(2.5.dp.toPx()))

        // poignées des bandes
        BANDS.indices.forEach { i ->
            val p = point(i, w, h)
            val c = if (cur.flag("b${i + 1}_kill")) Pal.bad else Pal.bands[i]
            if (i == sel) drawCircle(c.copy(alpha = 0.25f), 18.dp.toPx(), p)
            drawCircle(c, if (i == sel) 8.dp.toPx() else 6.dp.toPx(), p)
            drawCircle(Pal.ink, 2.5.dp.toPx(), p)
        }
    }
    // graduations à 20 Hz, 200 Hz, 2 kHz et 20 kHz : exactement 0, 1/3, 2/3 et 1 de la largeur
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("20 Hz", "200", "2k", "20 kHz").forEach { Text(it, style = Mono.copy(fontSize = 10.sp), color = Pal.faint) }
    }
}
