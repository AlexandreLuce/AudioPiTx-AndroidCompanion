package fr.audiopitx.companion.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import org.json.JSONObject

// ---------------------------------------------------------------- sirène dub et sons 8 bits (plugin « Sirène dub »)
// Portage de la carte de la page web 2.51 : pad à tenir, courbe de hauteur à glisser, réglages repliés, sons dessinés.
private val SIR_C = Color(0xFFFB7185)
private val SIR_ON = Color(0xFF2A0A12)                   // texte et dessins sur la couleur de la carte
private val SOFT = Color(0x14FFFFFF)
private val PANEL = Color(0xFF0E1420)
private val LABEL = Color(0xFF9AA5BA)

/** Réglages par défaut (EQDEF de la page, EQ_DEFAULT du moteur). */
private val SIR_DEF = mapOf("sir_wave" to 2.0, "sir_pitch" to 600.0, "sir_lfo" to 1.0, "sir_rate" to 4.0, "sir_depth" to 5.0,
    "sir_sweep" to -12.0, "sir_attack" to 5.0, "sir_release" to 600.0, "sir_tone" to 6000.0, "sir_level" to -18.0)
private val CHP_DEF = mapOf("chp_pitch" to 880.0, "chp_slide" to 0.0, "chp_rate" to 14.0, "chp_len" to 450.0, "chp_hold" to 15.0,
    "chp_level" to -18.0)

// ---------------------------------------------------------------- formes et réglages

/** Forme à choisir : nom et dessin (24 × 12, comme les icônes de la page). */
private class Shape(val name: String, d: String) { val path: Path = PathParser().parsePathString(d).toPath() }

private const val W_SIN = "M1 6c2.5-6 5-6 7.5 0s5 6 7.5 0 5-6 7.5 0"
private const val W_TRI = "M1 9 6.5 2l5.5 7 5.5-7 5.5 7"
private const val W_SQR = "M1 9V3h6v6h6V3h6v6h4"
private const val W_UP = "M1 9 9 3v6l8-6v6l6-4.5"
private val WAVES = listOf(Shape("Sinus", W_SIN), Shape("Triangle", W_TRI), Shape("Carré", W_SQR), Shape("Dent de scie", W_UP))
private val LFOS = listOf(Shape("Sinus", W_SIN), Shape("Triangle", W_TRI), Shape("Carré (deux notes)", W_SQR),
    Shape("Rampe montante", W_UP), Shape("Rampe descendante", "M1 3l8 6V3l8 6V3l6 4.5"))
private val CHIP_WAVES = listOf(Shape("Impulsion 12,5 %", "M1 10V2h2v8h9V2h2v8h8"), Shape("Impulsion 25 %", "M1 10V2h3v8h8V2h3v8h7"),
    Shape("Carré", "M1 10V2h5.5v8H12V2h5.5v8H23"), Shape("Triangle en marches", "M1 10h2V8h2V6h2V4h2V2h4v2h2v2h2v2h2v2h3"),
    Shape("Bruit", "M1 7h1V3h2v7h1V5h3V2h1v6h2V4h1v6h3V3h1v5h2V2h1v7h2V5h2"),
    Shape("Bruit métallique", "M1 10V2h1v8h2V4h1v6h1V2h2v8h1V2h1v8h2V4h1v6h1V2h2v8h1V2h1v8h2V4h1v6h1V2h1"))

/** Motif du moteur (CHP_SEQ) : notes en demi-tons, null : silence. */
private class Seq(val name: String, val loop: Boolean, vararg val notes: Int?)
private val SEQS = listOf(Seq("Une note", false, 0), Seq("Deux notes", false, 0, 7), Seq("Montée", false, 0, 4, 7, 12, 16, 19, 24),
    Seq("Chute", false, 0, -4, -7, -12), Seq("Fanfare", false, 0, null, 0, 0, 4, 4, 7, 7, null, 4, 12), Seq("Arpège en boucle", true, 0, 4, 7),
    Seq("Octaves en boucle", true, 0, 12), Seq("Ordinateur, en boucle", true, 0, 12, -5, 7, 3, 15, -9, 10))
private val CHIP_SEQS = SEQS.map { s ->
    val a = if (s.loop && s.notes.size < 6) List(6) { s.notes[it % s.notes.size] } else s.notes.toList()
    val lo = a.filterNotNull().min(); val w = 22.0 / a.size; val k = 9.0 / max(12, a.filterNotNull().max() - lo)
    Shape(s.name, a.mapIndexedNotNull { i, n -> n?.let { "M${1 + i * w} ${10.5 - (it - lo) * k}h${max(1.0, w - 1)}" } }.joinToString(""))
}

/** Bouton rotatif : réglage, bornes, échelle, arrondi et affichage (nombre, unité). */
private class Dial(val key: String, val label: String, val lo: Double, val hi: Double, val log: Boolean, val snap: (Double) -> Double,
                   val centre: Boolean = false, val show: (Double) -> Pair<String, String>) {
    fun pos(v: Double) = if (log) logPos(v, lo, hi) else ((v.coerceIn(lo, hi) - lo) / (hi - lo)).toFloat()
    fun at(p: Float) = snap(if (log) logVal(p, lo, hi) else lo + (hi - lo) * p.coerceIn(0f, 1f)).coerceIn(lo, hi)
}
private fun unit(v: Double) = v.roundToInt().toDouble()
private fun tens(v: Double) = if (v < 100) unit(v) else (v / 10).roundToInt() * 10.0
private fun snapRate(v: Double) = if (v < 1) (v * 100).roundToInt() / 100.0 else if (v < 10) (v * 10).roundToInt() / 10.0 else unit(v)
private fun dHz(v: Double) = if (v >= 1000) nfMax(v / 1000, 2) to "kHz" else nfMax(v, 1) to "Hz"
private fun dMs(v: Double) = if (v >= 1000) nfMax(v / 1000, 2) to "s" else nf(v) to "ms"
private fun dSt(v: Double) = ((if (v > 0) "+" else if (v < 0) "−" else "") + nfMax(abs(v), 1)) to "dt"

private val D_SOUND = listOf(Dial("sir_pitch", "Hauteur", 30.0, 5000.0, true, ::snapHz) { dHz(it) },
    Dial("sir_tone", "Tonalité", 200.0, 20000.0, true, ::snapHz) { dHz(it) })
private val D_LFO = listOf(Dial("sir_rate", "Vitesse", 0.05, 40.0, true, ::snapRate) { nfMax(it, if (it < 1) 2 else 1) to "Hz" },
    Dial("sir_depth", "Profondeur", 0.0, 24.0, false, ::snapHalf) { "±" + nfMax(it, 1) to "dt" })
private val D_ENV = listOf(Dial("sir_attack", "Attaque", 1.0, 2000.0, true, ::unit) { dMs(it) },
    Dial("sir_release", "Relâchement", 5.0, 8000.0, true, ::tens) { dMs(it) },
    Dial("sir_sweep", "Glissé", -36.0, 36.0, false, ::unit, centre = true) { dSt(it) })
private val D_CWAVE = listOf(Dial("chp_pitch", "Hauteur", 30.0, 5000.0, true, ::snapHz) { dHz(it) },
    Dial("chp_slide", "Glissé", -48.0, 48.0, false, ::unit, centre = true) { dSt(it) })
private val D_CSEQ = listOf(Dial("chp_rate", "Vitesse", 1.0, 40.0, true, { if (it < 10) snapHalf(it) else unit(it) }) { nfMax(it, 1) to "/s" },
    Dial("chp_len", "Durée", 20.0, 3000.0, true, ::tens) { dMs(it) },
    Dial("chp_hold", "Tenue", 0.0, 100.0, false, { (it / 5).roundToInt() * 5.0 }) { nf(it) to "%" })

// ---------------------------------------------------------------- carte

@Composable
internal fun SirenSection(vm: ServerViewModel, eq: Map<String, Double>, gate: Boolean?, chipGate: Boolean?) {
    val latch by vm.sirenLatch.collectAsState()
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(gate) { gate?.let { vm.sirenSeen(it) } }
    DisposableEffect(Unit) { onDispose { if (held) vm.sirenHold(false) } }      // carte quittée en tenant le pad
    val (open, setOpen) = rememberOpen("sirene")
    val lit = held || latch || gate == true
    Section("Sirène dub", Icons.Default.Campaign, SIR_C, trailing = { ResetButton("sirène") { vm.setEq(SIR_DEF) } }) {
        PresetRow(vm, "siren", 3, SIR_C, compact = true)
        val pad = @Composable { SirenPad(lit) { held = it; vm.sirenHold(it) } }
        val keys = @Composable {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HoldButton(latch, "Sirène maintenue (10 min au plus)") { vm.sirenLatch(it) }
                RoundButton(Icons.Default.Tune, "Réglages de la sirène", open) { setOpen(!open) }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 560.dp) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) { pad(); keys() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SirenCurve(vm, eq, lit)
                    Level(vm, eq, "sir_level", "Niveau de la sirène", Modifier.align(Alignment.End).width(260.dp))
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) { pad(); keys() }
                SirenCurve(vm, eq, lit)
                Level(vm, eq, "sir_level", "Niveau de la sirène", Modifier.fillMaxWidth())
            }
        }
        Panel(open) {
            Group("Son", vm, eq, D_SOUND, SIR_DEF, WAVES, "sir_wave")
            Group("Modulation", vm, eq, D_LFO, SIR_DEF, LFOS, "sir_lfo")
            Group("Enveloppe", vm, eq, D_ENV, SIR_DEF)
        }
        ChipSounds(vm, eq, chipGate)
    }
}

/** Réglages ouverts ou réduits (réduits au départ), retenus sur le téléphone, comme sur la page. */
@Composable
private fun rememberOpen(key: String): Pair<Boolean, (Boolean) -> Unit> {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("cartes", Context.MODE_PRIVATE) }
    var open by remember { mutableStateOf(prefs.contains("ouvert_$key")) }
    return open to { on -> open = on; prefs.edit().run { if (on) putBoolean("ouvert_$key", true) else remove("ouvert_$key") }.apply() }
}

/** Pad : sonne tant que le doigt reste posé (renouvelé chaque seconde, relâchée par le Pi si l'appli disparaît). */
@Composable
private fun SirenPad(lit: Boolean, onHold: (Boolean) -> Unit) {
    val hold by rememberUpdatedState(onHold)
    Box(Modifier.size(132.dp).clip(CircleShape).background(SIR_C.copy(alpha = if (lit) 0.22f else 0.07f)).padding(8.dp)
        .clip(CircleShape).background(if (lit) SIR_C else Color(0xFF4A1A27))
        .semantics { role = Role.Button; contentDescription = "Sirène : tenir pour la faire sonner" }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false).consume()
                hold(true)
                try {
                    do {                                 // le pad garde le doigt : la page ne défile pas depuis lui
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { it.consume() }
                    } while (ev.changes.any { it.pressed })
                } finally { hold(false) }
            }
        }, contentAlignment = Alignment.Center) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = if (lit) SIR_ON else Color(0xFFFFD5DB), modifier = Modifier.size(46.dp))
    }
}

@Composable
private fun HoldButton(on: Boolean, what: String, onChange: (Boolean) -> Unit) {
    Box(Modifier.height(44.dp).clip(CircleShape).background(if (on) SIR_C else SOFT)
        .toggleable(on, role = Role.Switch, onValueChange = onChange).semantics { contentDescription = what }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center) {
        Text("Maintenir", style = MaterialTheme.typography.labelLarge, color = if (on) SIR_ON else Pal.text, maxLines = 1)
    }
}

@Composable
private fun RoundButton(icon: ImageVector, what: String, on: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) Pal.text else SOFT).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = what; if (on) stateDescription = "ouvert" }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (on) Pal.card else Pal.text, modifier = Modifier.size(20.dp))
    }
}

/** Niveau : icône, réglette, valeur (la toucher : valeur par défaut). */
@Composable
private fun Level(vm: ServerViewModel, eq: Map<String, Double>, key: String, what: String, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = LABEL, modifier = Modifier.size(20.dp))
        Slider(eq.v(key).toFloat().coerceIn(-60f, -3f), { vm.setEq(mapOf(key to snapHalf(it.toDouble()))) }, valueRange = -60f..-3f,
            modifier = Modifier.weight(1f).semantics { contentDescription = what },
            colors = SliderDefaults.colors(thumbColor = SIR_C, activeTrackColor = SIR_C, inactiveTrackColor = Pal.card2))
        Text(db(eq.v(key)), style = Mono.copy(fontSize = 13.sp), color = LABEL, textAlign = TextAlign.End, maxLines = 1,
            modifier = Modifier.width(60.dp).clickable { vm.setEq(mapOf(key to -18.0)) }.padding(vertical = 6.dp))
    }
}

// ---------------------------------------------------------------- courbe de hauteur

private const val CURVE_Y = 0.8                           // part de la hauteur de la courbe pour 30 Hz à 5 kHz
private const val CURVE_T = 1.5                           // secondes tenues, avant le relâchement
private val OCT = ln(5000.0 / 30) / ln(2.0)

/** Modulation du moteur (sir_lfo_at), p de 0 à 1. */
private fun lfoAt(kind: Int, p: Double) = when (kind) {
    0 -> sin(2 * PI * p); 2 -> if (p < 0.5) 1.0 else -1.0; 3 -> 2 * p - 1; 4 -> 1 - 2 * p
    else -> if (p < 0.5) 4 * p - 1 else 3 - 4 * p
}

/** Fin de la partie tenue, en fraction de la largeur. */
private fun curveOff(eq: Map<String, Double>) = (CURVE_T / (CURVE_T + eq.v("sir_release") / 1000)).coerceIn(0.55, 0.85)

/** Hauteur de la courbe en x (0 à 1), en fraction depuis le haut : tenue, puis relâchement avec son glissé. */
private fun curveAt(eq: Map<String, Double>, x: Double): Double {
    val off = curveOff(eq); val u = max(0.0, (x - off) / (1 - off))
    val p = (if (x < off) x / off * CURVE_T else CURVE_T + u * eq.v("sir_release") / 1000) * eq.v("sir_rate")
    val semi = eq.v("sir_depth") * lfoAt(eq.v("sir_lfo").roundToInt(), p - floor(p)) + u * eq.v("sir_sweep")
    val y0 = ln(max(30.0, eq.v("sir_pitch")) / 30) / ln(2.0)
    return (0.5 + CURVE_Y * (0.5 - (y0 + semi / 12) / OCT)).coerceIn(0.02, 0.98)
}

/** Hauteur dans le temps. Saisir la courbe règle la hauteur (vertical) et la vitesse (horizontal) ; ailleurs, la page défile. */
@Composable
private fun SirenCurve(vm: ServerViewModel, eq: Map<String, Double>, live: Boolean) {
    val cur by rememberUpdatedState(eq)
    Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(12.dp)).background(PANEL)
        .semantics { contentDescription = "Hauteur de la sirène dans le temps, puis relâchement" }
        .pointerInput(Unit) {
            val slop = 6.dp.toPx(); val near = 32.dp.toPx()
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false)
                val y = curveAt(cur, d.position.x / size.width.toDouble()) * size.height
                if (abs(d.position.y - y) > near) return@awaitEachGesture
                d.consume()
                val pitch = cur.v("sir_pitch"); val rate = cur.v("sir_rate")
                val box = size; var h = false; var v = false              // un axe ne bouge qu'après 6 dp
                do {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == d.id } ?: break
                    val dx = c.position.x - d.position.x; val dy = d.position.y - c.position.y
                    h = h || abs(dx) > slop; v = v || abs(dy) > slop
                    val z = buildMap {
                        if (v) put("sir_pitch", snapHz(pitch * (5000.0 / 30).pow((dy / box.height / CURVE_Y).toDouble())).coerceIn(30.0, 5000.0))
                        if (h) put("sir_rate", snapRate(rate * 800.0.pow((dx / box.width).toDouble())).coerceIn(0.05, 40.0))
                    }.filter { cur[it.key] != it.value }
                    if (z.isNotEmpty()) vm.setEq(z)
                    ev.changes.forEach { it.consume() }
                } while (c.pressed)
            }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            for (y in listOf(1 / 3f, 2 / 3f)) drawLine(Color(0x0EFFFFFF), Offset(0f, size.height * y), Offset(size.width, size.height * y), 1.dp.toPx())
            val p = Path(); val n = (size.width / 2).toInt().coerceAtLeast(2)
            for (i in 0..n) {
                val x = i.toFloat() / n; val y = (curveAt(eq, x.toDouble()) * size.height).toFloat()
                if (i == 0) p.moveTo(0f, y) else p.lineTo(x * size.width, y)
            }
            val off = curveOff(eq).toFloat(); val att = (min(1.0, eq.v("sir_attack") / 1000 / CURVE_T) * off).toFloat()
            // l'enveloppe se lit à l'opacité : attaque, puis extinction
            drawPath(p, Brush.horizontalGradient(0f to SIR_C.copy(alpha = 0.15f), att to SIR_C, off to SIR_C, 1f to SIR_C.copy(alpha = 0.12f),
                startX = 0f, endX = size.width), style = Stroke((if (live) 4 else 2.5f).toFloat().dp.toPx(), join = StrokeJoin.Round))
        }
        val high = eq.v("sir_pitch") > 387                // milieu de l'échelle : la valeur passe du côté libre
        val (n, u) = dHz(eq.v("sir_pitch"))
        Text("$n $u", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Pal.text,
            modifier = Modifier.align(if (high) Alignment.BottomStart else Alignment.TopStart).padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

// ---------------------------------------------------------------- réglages

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Panel(open: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(open, enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()) {
        FlowRow(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PANEL).padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) { content() }
    }
}

/** Groupe de réglages : titre, forme au choix, boutons rotatifs. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: String, vm: ServerViewModel, eq: Map<String, Double>, dials: List<Dial>, def: Map<String, Double>,
                  shapes: List<Shape> = emptyList(), key: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.Center) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = LABEL,
                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 10.dp, top = 8.dp, bottom = 8.dp))
            val sel = eq.v(key).roundToInt()
            shapes.forEachIndexed { i, s ->
                Box(Modifier.size(width = if (shapes.size > 6) 30.dp else 36.dp, height = 40.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (sel == i) Color(0x24FFFFFF) else Color.Transparent)
                    .selectable(sel == i, role = Role.RadioButton) { vm.setEq(mapOf(key to i.toDouble())) }
                    .semantics { contentDescription = "$title : ${s.name}" }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(width = 24.dp, height = 12.dp)) {
                        scale(size.width / 24f, size.height / 12f, Offset.Zero) {
                            drawPath(s.path, if (sel == i) Color.White else Color(0xFF8D98AD), style = Stroke(1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (d in dials) Knob(d, eq.v(d.key), { vm.setEq(mapOf(d.key to def[d.key]!!)) }) { vm.setEq(mapOf(d.key to it)) }
        }
    }
}

/** Bouton rotatif plat, valeur au centre : glisser de côté (la page défile de haut en bas), toucher deux fois : par défaut. */
@Composable
private fun Knob(d: Dial, v: Double, onReset: () -> Unit, onChange: (Double) -> Unit) {
    val p = d.pos(v); val (num, unit) = d.show(v)
    val pos by rememberUpdatedState(p); val change by rememberUpdatedState(onChange); val reset by rememberUpdatedState(onReset)
    Column(Modifier.width(76.dp)
        .clearAndSetSemantics {
            contentDescription = d.label; stateDescription = "$num $unit"
            progressBarRangeInfo = ProgressBarRangeInfo(p, 0f..1f)
            setProgress { change(d.at(it)); true }
        }
        .pointerInput(d) { detectTapGestures(onDoubleTap = { reset() }) }
        .pointerInput(d) {
            var q = 0f
            detectHorizontalDragGestures(onDragStart = { q = pos }) { c, dx -> c.consume(); q = (q + dx / 220.dp.toPx()).coerceIn(0f, 1f); change(d.at(q)) }
        }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val s = Stroke(5.dp.toPx(), cap = StrokeCap.Round); val o = Offset(6.dp.toPx(), 6.dp.toPx())
                val r = Size(size.width - 12.dp.toPx(), size.height - 12.dp.toPx())
                drawArc(Color(0x1AFFFFFF), 135f, 270f, false, o, r, style = s)
                val z = if (d.centre) 0.5f else 0f
                if (abs(p - z) > 0.003f) drawArc(SIR_C, 135f + 270f * min(z, p), 270f * abs(p - z), false, o, r, style = s)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(num, style = Mono.copy(fontSize = 15.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold), color = Pal.text, maxLines = 1)
                Text(unit, style = Mono.copy(fontSize = 11.sp, lineHeight = 12.sp), color = LABEL, maxLines = 1)
            }
        }
        Text(d.label, style = Mono.copy(fontSize = 12.sp), color = Color(0xFFB3BCCD), maxLines = 1, modifier = Modifier.offset(y = (-4).dp))
    }
}

// ---------------------------------------------------------------- sons 8 bits

/** Son mémorisé par le plugin (« nom|wave=2,pitch=880,… »). */
private class Chip(val name: String, val v: Map<String, Double>) { val shape = chipShape(v) }

/** Sons publiés par le plugin ; vide avant sa version 1.1. */
private fun chipSounds(plugin: JSONObject?): List<Chip> {
    val d = plugin?.optJSONObject("status")?.optJSONObject("data") ?: return emptyList()
    return (1..8).map { d.optString("s$it") }.takeWhile { it.isNotEmpty() }.map { s ->
        Chip(s.substringBeforeLast('|'), s.substringAfterLast('|').split(',').mapNotNull { x ->
            x.substringAfter('=', "").toDoubleOrNull()?.let { "chp_" + x.substringBefore('=') to it }
        }.toMap())
    }
}

/** Forme d'un son (44 × 18) : sa hauteur du début à la fin (motif et glissé), ou un souffle pour les bruits. */
private fun chipShape(v: Map<String, Double>): Path {
    val pts = mutableListOf<Pair<Double, Double>>()
    if (v.v("chp_wave") > 3) listOf(3, 15, 4, 14, 6, 13, 8, 12, 10, 11).forEachIndexed { i, y -> pts += (3 + i * 4.2) to y.toDouble() }
    else {
        val q = SEQS.getOrElse(v.v("chp_seq").roundToInt()) { SEQS[0] }
        val n = max(0.01, v.v("chp_len") * v.v("chp_rate") / 1000)                   // durée en notes
        val k = min(if (q.loop) 8 else q.notes.size, ceil(n).toInt()); val end = if (q.loop) min(n, 8.0) else n
        val raw = mutableListOf<Pair<Double, Double>>()
        for (i in 0 until k) {
            val s = q.notes[i % q.notes.size] ?: continue
            for (t in listOf(i / end, if (i == k - 1) 1.0 else min(1.0, (i + 1) / end))) raw += t to s + v.v("chp_slide") * t
        }
        val lo = raw.minOf { it.second }; val hi = raw.maxOf { it.second }; val sp = max(7.0, hi - lo)
        for ((t, s) in raw) pts += (3 + t * 38) to (9 + ((lo + hi) / 2 - s) / sp * 13)
    }
    return Path().apply { pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat()) } }
}

/** Sons 8 bits : une touche par son, jouée dès l'appui ; « Maintenir » répète le son choisi ; ses réglages sont repliés. */
@Composable
private fun ColumnScope.ChipSounds(vm: ServerViewModel, eq: Map<String, Double>, chipGate: Boolean?) {
    val console by vm.console.collectAsState()
    val text = console["siren"]?.optJSONObject("status")?.optJSONObject("data")?.toString()
    val sounds = remember(text) { chipSounds(console["siren"]) }
    if (sounds.isEmpty()) return
    val held by vm.chipHeld.collectAsState()
    LaunchedEffect(chipGate) { chipGate?.let { vm.chipSeen(it) } }
    val (open, setOpen) = rememberOpen("sons8bits")
    val sel = eq.v("chp_sel").roundToInt()
    val edited = sounds.getOrNull(sel - 1)?.let { s -> s.v.any { (k, v) -> abs(v - eq.v(k)) > 0.06 } } == true
    HorizontalDivider(color = Pal.line)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Sons 8 bits", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (chipGate != null) HoldButton(held, "Son 8 bits choisi maintenu (10 min au plus)") { vm.chipHold(it) }    // moteur 2.15 ou plus
        RoundButton(Icons.Default.Tune, "Réglages du son 8 bits", open) { setOpen(!open) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = if (maxWidth >= 560.dp) 8 else 4
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            sounds.chunked(cols).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { c, s ->
                        val n = r * cols + c + 1
                        ChipPad(s, sel == n, held, sel == n && edited, Modifier.weight(1f)) { vm.chipPlay(n) }
                    }
                }
            }
        }
    }
    Level(vm, eq, "chp_level", "Niveau des sons 8 bits", Modifier.align(Alignment.End).widthIn(max = 400.dp).fillMaxWidth())
    Panel(open) {
        Group("Onde", vm, eq, D_CWAVE, CHP_DEF, CHIP_WAVES, "chp_wave")
        Group("Motif", vm, eq, D_CSEQ, CHP_DEF, CHIP_SEQS, "chp_seq")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Default.PlayArrow, "Jouer le son avec les réglages en cours") { vm.chipPlay(0) }
            Box(Modifier.height(44.dp).clip(CircleShape).background(if (edited) SIR_C else SOFT)
                .clickable(edited, role = Role.Button) { vm.chipSave() }.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text(if (edited) "Enregistrer le son" else "Son enregistré", style = MaterialTheme.typography.labelLarge,
                    color = if (edited) SIR_ON else LABEL, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ChipPad(s: Chip, sel: Boolean, held: Boolean, edited: Boolean, modifier: Modifier, onPress: () -> Unit) {
    val press by rememberUpdatedState(onPress)
    var down by remember { mutableStateOf(false) }
    val lit = down || sel && held
    Box(modifier.height(72.dp).clip(RoundedCornerShape(12.dp))
        .background(if (lit) SIR_C else if (sel) SIR_C.copy(alpha = 0.2f) else Color(0x0EFFFFFF))
        .semantics(mergeDescendants = true) {
            role = Role.Button; selected = sel; onClick { press(); true }
            if (edited) stateDescription = "modifié, pas enregistré"
        }
        .pointerInput(Unit) {
            awaitEachGesture {                           // dès l'appui ; la touche garde le doigt, la page ne défile pas depuis elle
                awaitFirstDown(requireUnconsumed = false).consume()
                down = true; press()
                try {
                    do {
                        val ev = awaitPointerEvent()
                        ev.changes.forEach { it.consume() }
                    } while (ev.changes.any { it.pressed })
                } finally { down = false }
            }
        }) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.size(width = 44.dp, height = 18.dp)) {
                scale(size.width / 44f, size.height / 18f, Offset.Zero) {
                    drawPath(s.shape, if (lit) SIR_ON else SIR_C, style = Stroke(2.4f, join = StrokeJoin.Round))
                }
            }
            Text(s.name, style = Mono.copy(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center,
                color = if (lit) SIR_ON else Pal.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        }
        if (edited) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(7.dp).clip(CircleShape).background(if (lit) SIR_ON else SIR_C))
    }
}
