package fr.audiopitx.companion.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FilterAlt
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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

/** Égaliseur 10 bandes (plugin « Égaliseur 10 bandes » du Pi, page 2.14 ou plus) : une bande par octave. */
private val GEQ = listOf(31.5, 63.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
private val GEQ_COL = listOf(0xFFFBBF24, 0xFFF59E0B, 0xFFA3E635, 0xFF4ADE80, 0xFF2DD4BF, 0xFF22D3EE, 0xFF38BDF8,
    0xFF60A5FA, 0xFF818CF8, 0xFFA78BFA).map { Color(it) }
private const val LV_LO = -66f                        // échelle des indicateurs (RMS d'une octave, dBFS), comme la page
private const val LV_HI = -6f
private fun lvFrac(db: Float?) = if (db == null) 0f else ((db - LV_LO) / (LV_HI - LV_LO)).coerceIn(0f, 1f)
private val LV_BRUSH = listOf(Color(0xFF15803D), Color(0xFF22C55E), Color(0xFF84CC16), Color(0xFFEAB308), Color(0xFFF97316), Color(0xFFEF4444))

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

internal fun Map<String, Double>.v(k: String) = this[k] ?: 0.0
internal fun Map<String, Double>.flag(k: String) = (this[k] ?: 0.0) != 0.0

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

internal fun snapHz(f: Double) = when { f < 100 -> (f * 2).roundToInt() / 2.0; f < 1000 -> f.roundToInt().toDouble(); else -> (f / 10).roundToInt() * 10.0 }
private fun snapHalf(v: Double) = (v * 2).roundToInt() / 2.0
fun hz(f: Double) = if (f >= 1000) "${nf(f / 1000, if (f >= 10000) 1 else 2)} kHz" else "${nf(f, if (f < 100) 1 else 0)} Hz"
private fun db(v: Double) = (if (v > 0) "+" else "") + nf(v, 1) + " dB"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqTab(vm: ServerViewModel, st: JSONObject) {
    val eqState by vm.eq.collectAsState()
    val lv by vm.levels.collectAsState()
    val cards = rememberCardLayout()
    WhileVisible(vm) { vm.loadEq(); vm.eqSyncLoop() }
    // indicateurs des bandes : demandés au Pi seulement si un égaliseur est déplié (avant l'état : supposé présent)
    val bands = eqState?.let { e -> (("eq_on" !in e || e.flag("eq_on")) && !cards.isFolded("peq")) ||
        (e.flag("geq_on") && !cards.isFolded("geq")) } ?: true
    WhileVisible(vm, "niveaux", bands) { vm.levelsLoop(bands) }
    // préréglages des plugins de traitement (état publié) : relus tant qu'une de leurs cartes est là
    val pre = eqState?.let { e -> ("eq_on" !in e || e.flag("eq_on")) || e.flag("geq_on") || e.flag("flt_on") || e.flag("fx_on") } ?: false
    WhileVisible(vm, "préréglages", pre) { if (pre) vm.presetLoop() }
    val eq = eqState ?: run {
        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    var sel by rememberSaveable { mutableIntStateOf(0) }
    var gsel by rememberSaveable { mutableIntStateOf(5) }       // bande choisie du 10 bandes (1 kHz)
    val fs = st.obj("emitter")?.optDouble("rate")?.takeIf { it > 0 } ?: 48000.0
    val on = !eq.flag("bypass")
    // Égaliseur paramétrique : plugin « Égaliseur paramétrique » activé sur le Pi (page 2.24 ou plus ; avant : toujours là)
    val peqOn = "eq_on" !in eq || eq.flag("eq_on")

    // cartes rangeables (appui long sur un titre, puis glisser) ; celles des traitements se replient (toucher le titre)
    ReorderCards("eq", listOf("gain", "peq", "geq", "flt", "fx"), buildList {
        // Gain d'entrée (émetteur 1.10 / page 2.12 ou plus) : avant l'égaliseur et les vumètres d'entrée, même en bypass
        if ("in_gain" in eq) add(CardItem("gain") {
            Section("Gain d'entrée", Icons.Default.SettingsInputComponent, Pal.dlna,
                subtitle = "Avant l'égaliseur, appliqué aussi en bypass") {
                Param("Gain", db(eq.v("in_gain")), eq.v("in_gain").toFloat(), -24f..12f, Pal.dlna,
                    onReset = { vm.setEq(mapOf("in_gain" to 0.0)) }) { vm.setEq(mapOf("in_gain" to snapHalf(it.toDouble()))) }
            }
        })
        if (peqOn) add(CardItem("peq", foldable = true) {
            val ctl = LocalCardCtl.current
            Section("Égaliseur paramétrique", Icons.Default.Tune, Pal.acc,
                subtitle = if (on) "4 bandes + gain général · glissez les points sur la courbe"
                    else if ("in_gain" in eq) "Contourné : ni égaliseur ni gain général (le gain d'entrée reste appliqué)"
                    else "Contourné : le son passe sans modification",
                trailing = { Switch(on, { vm.setEq(mapOf("bypass" to if (it) 0.0 else 1.0)) }) }) {
                PresetRow(vm, "peq", 3, Pal.acc, compact = true)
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
                            lv?.pbands?.getOrNull(i)?.let { HMeter(it, Modifier.padding(top = 6.dp).width(48.dp).height(5.dp)) }
                        }
                    }
                }
                Param("Gain général", db(eq.v("gain")), eq.v("gain").toFloat(), -24f..12f, Pal.acc,
                    onReset = { vm.setEq(mapOf("gain" to 0.0)) }) { vm.setEq(mapOf("gain" to snapHalf(it.toDouble()))) }
            }
            // bande choisie : fait partie de la carte du paramétrique (repliée et déplacée avec elle)
            if (ctl?.sorting != true) AnimatedVisibility(ctl?.folded != true,
                enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()) {
                CompositionLocalProvider(LocalCardCtl provides null) {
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
            }
        })
        // égaliseur 10 bandes (plugin activé sur le Pi)
        if (eq.flag("geq_on")) add(CardItem("geq", foldable = true) {
            val gOn = !eq.flag("geq_bypass")
            Section("Égaliseur 10 bandes", Icons.Default.Equalizer, Pal.plugins,
                subtitle = if (gOn) "Après le paramétrique · touchez une bande pour la régler, deux fois : 0 dB"
                    else "Contourné : le paramétrique reste appliqué",
                trailing = { Switch(gOn, { vm.setEq(mapOf("geq_bypass" to if (it) 0.0 else 1.0)) }) }) {
                PresetRow(vm, "eq10", 3, Pal.plugins, compact = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    GEQ.forEachIndexed { i, f ->
                        val key = "geq_${i + 1}"
                        GeqFader(Modifier.weight(1f), if (f < 1000) "${f.roundToInt()}" else "${(f / 1000).roundToInt()}k",
                            eq.v(key), lv?.bands?.getOrNull(i), GEQ_COL[i], gOn, gsel == i,
                            onSelect = { gsel = i }, onReset = { vm.setEq(mapOf(key to 0.0)) })
                    }
                }
                // la bande choisie se règle au curseur horizontal : pas de conflit avec le défilement de la page
                val gk = "geq_${gsel + 1}"
                Param("Bande ${hz(GEQ[gsel])}", db(eq.v(gk)), eq.v(gk).toFloat(), -12f..12f, GEQ_COL[gsel],
                    onReset = { vm.setEq(mapOf(gk to 0.0)) }) { vm.setEq(mapOf(gk to snapHalf(it.toDouble()))) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Indicateurs : niveau de sortie de chaque bande", style = MaterialTheme.typography.bodySmall,
                        color = Pal.muted, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.setEq(GEQ.indices.associate { "geq_${it + 1}" to 0.0 }) }) { Text("À plat") }
                }
            }
        })
        if (eq.flag("flt_on")) add(CardItem("flt", foldable = true) { FilterSection(vm, eq, fs) })
        // écho et réverbération (page 2.25 / moteur 2.3) : traîne en cours d'après le relevé du moteur
        if (eq.flag("fx_on")) add(CardItem("fx", foldable = true) { EchoSection(vm, eq, lv?.fx?.any { it } == true) })
    })

    if (!peqOn && !eq.flag("geq_on") && !eq.flag("flt_on") && !eq.flag("fx_on")) Section("Aucun traitement", Icons.Default.Tune, Pal.muted,
        subtitle = "Les égaliseurs, le filtre résonant, l'écho et la réverbération sont des plugins : "
            + "ajoutez-les depuis l'onglet Plugins de la page web") {}
}

// ---------------------------------------------------------------- filtre résonant (plugin activé sur le Pi)
private val FLT = Color(0xFFF472B6)
private val FLT_TYPES = listOf("Passe-bas", "Passe-haut", "Passe-bande")
private const val FLT_QMAX = 12.0

/** Q de chaque étage pour une résonance r (0 à 100 %), comme audiopitx-engine. */
private fun fltQ(type: Int, slope: Boolean, r: Double): List<Double> {
    val t = r / 100.0
    val q1 = sqrt(0.5) * (FLT_QMAX / sqrt(0.5)).pow(t)
    return if (type != 2 && slope) listOf(0.5411961, 1.306563 * (FLT_QMAX / 1.306563).pow(t)) else if (slope) listOf(q1, q1) else listOf(q1)
}

/** Réponse du filtre réglé à la fréquence f, dB (gain compris) : filtres du « Audio EQ Cookbook ». */
private fun fltDb(eq: Map<String, Double>, f: Double, fs: Double): Double {
    val type = eq.v("flt_type").roundToInt()
    val w0 = 2 * PI * eq.v("flt_freq").coerceAtMost(0.45 * fs) / fs
    val w = 2 * PI * f.coerceAtMost(0.499 * fs) / fs
    val c = cos(w0)
    var db = eq.v("flt_gain")
    for (q in fltQ(type, eq.flag("flt_slope"), eq.v("flt_res"))) {
        val al = sin(w0) / (2 * q)
        val b = when (type) { 0 -> doubleArrayOf((1 - c) / 2, 1 - c, (1 - c) / 2); 1 -> doubleArrayOf((1 + c) / 2, -(1 + c), (1 + c) / 2)
            else -> doubleArrayOf(al, 0.0, -al) }
        val a = doubleArrayOf(1 + al, -2 * c, 1 - al)
        val nr = b[0] + b[1] * cos(w) + b[2] * cos(2 * w); val ni = -(b[1] * sin(w) + b[2] * sin(2 * w))
        val dr = a[0] + a[1] * cos(w) + a[2] * cos(2 * w); val di = -(a[1] * sin(w) + a[2] * sin(2 * w))
        db += 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
    }
    return db
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSection(vm: ServerViewModel, eq: Map<String, Double>, fs: Double) {
    val on = !eq.flag("flt_bypass")
    val type = eq.v("flt_type").roundToInt().coerceIn(0, 2)
    val slope = eq.flag("flt_slope")
    val peak = (0..120).maxOf { fltDb(eq, F_LO * (F_HI / F_LO).pow(it / 120.0), fs) }
    Section("Filtre résonant", Icons.Default.FilterAlt, FLT,
        subtitle = if (on) "${FLT_TYPES[type]} ${hz(eq.v("flt_freq"))} · ${if (slope) 24 else 12} dB par octave · après les égaliseurs"
            else "Contourné : le son passe sans filtre",
        trailing = { Switch(on, { vm.setEq(mapOf("flt_bypass" to if (it) 0.0 else 1.0)) }) }) {
        PresetRow(vm, "filter", 3, FLT, compact = true)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FLT_TYPES.forEachIndexed { i, t ->
                SegmentedButton(type == i, { vm.setEq(mapOf("flt_type" to i.toDouble())) }, SegmentedButtonDefaults.itemShape(i, 3),
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = FLT.copy(alpha = 0.22f), activeContentColor = FLT),
                    icon = {}) { Text(t, maxLines = 1, fontSize = 12.sp) }
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(false to "12 dB / octave", true to "24 dB / octave").forEachIndexed { i, (v, t) ->
                SegmentedButton(slope == v, { vm.setEq(mapOf("flt_slope" to if (v) 1.0 else 0.0)) }, SegmentedButtonDefaults.itemShape(i, 2),
                    colors = SegmentedButtonDefaults.colors(activeContainerColor = FLT.copy(alpha = 0.22f), activeContentColor = FLT),
                    icon = {}) { Text(t, maxLines = 1, fontSize = 12.sp) }
            }
        }
        // courbe de réponse : de -36 à +24 dB
        Canvas(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(12.dp)).background(Pal.ink)) {
            val w = size.width; val h = size.height
            fun y(db: Double) = ((24.0 - db.coerceIn(-36.0, 24.0)) / 60.0).toFloat() * h
            for (d in listOf(-24.0, -12.0, 0.0, 12.0)) drawLine(Color(if (d == 0.0) 0x40FFFFFF else 0x14FFFFFF), Offset(0f, y(d)), Offset(w, y(d)), 1.dp.toPx())
            for (f in listOf(100.0, 1000.0, 10000.0)) { val x = xOf(f) * w; drawLine(Color(0x14FFFFFF), Offset(x, 0f), Offset(x, h), 1.dp.toPx()) }
            val path = Path()
            for (i in 0..160) {
                val x = i / 160f
                val yy = y(fltDb(eq, fOf(x), fs))
                if (i == 0) path.moveTo(0f, yy) else path.lineTo(x * w, yy)
            }
            drawPath(path, if (on) FLT else Pal.faint, style = Stroke(2.5.dp.toPx()))
        }
        val lr = ln(F_HI / F_LO)
        Param("Fréquence", hz(eq.v("flt_freq")), (ln(eq.v("flt_freq") / F_LO) / lr).toFloat(), 0f..1f, FLT,
            onReset = { vm.setEq(mapOf("flt_freq" to 1000.0)) }) {
            vm.setEq(mapOf("flt_freq" to snapHz(F_LO * (F_HI / F_LO).pow(it.toDouble()))))
        }
        Param("Résonance", "${eq.v("flt_res").roundToInt()} %", eq.v("flt_res").toFloat(), 0f..100f, FLT,
            onReset = { vm.setEq(mapOf("flt_res" to 25.0)) }) { vm.setEq(mapOf("flt_res" to it.roundToInt().toDouble())) }
        Param("Gain du filtre", db(eq.v("flt_gain")), eq.v("flt_gain").toFloat(), -24f..12f, FLT,
            onReset = { vm.setEq(mapOf("flt_gain" to 0.0)) }) { vm.setEq(mapOf("flt_gain" to snapHalf(it.toDouble()))) }
        Text("Gain maximal ${db(peak)}" + if (peak > 6) " : baisser le gain si la sortie sature" else "",
            style = MaterialTheme.typography.bodySmall, color = if (peak > 6) Pal.warn else Pal.muted)
    }
}

/** Indicateur horizontal (bandes du paramétrique). */
@Composable
private fun HMeter(db: Float, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(3.dp)).background(Color(0x55000000))) {
        val w = size.width * lvFrac(db)
        if (w > 0f) drawRect(Brush.horizontalGradient(LV_BRUSH, 0f, size.width), size = Size(w, size.height))
    }
}

/** Bande du 10 bandes : gain (curseur dessiné) et, dans le rail, le niveau de la bande. Toucher : la choisir. */
@Composable
private fun GeqFader(modifier: Modifier, label: String, gain: Double, level: Float?, color: Color, on: Boolean,
                     selected: Boolean, onSelect: () -> Unit, onReset: () -> Unit) {
    val c = if (on) color else Pal.faint
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(if (selected) color.copy(alpha = 0.14f) else Color.Transparent)
            .pointerInput(Unit) { detectTapGestures(onTap = { onSelect() }, onDoubleTap = { onSelect(); onReset() }) }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = Mono.copy(fontSize = 10.sp), color = c, maxLines = 1,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
        Canvas(
            Modifier.padding(vertical = 6.dp).fillMaxWidth().height(170.dp),
        ) {
            val w = size.width; val h = size.height
            val pad = 9.dp.toPx()                                  // demi-hauteur du curseur : ±12 dB restent visibles
            fun yOfG(g: Double) = pad + ((12.0 - g) / 24.0).toFloat() * (h - 2 * pad)
            // rail : indicateur de niveau de la bande, du bas vers le haut
            val rw = 8.dp.toPx(); val rx = (w - rw) / 2
            drawRoundRect(Color(0x55000000), Offset(rx, pad), Size(rw, h - 2 * pad), CornerRadius(rw / 2))
            val lh = (h - 2 * pad) * lvFrac(level)
            if (lh > 0f) drawRoundRect(Brush.verticalGradient(LV_BRUSH.reversed(), pad, h - pad),
                Offset(rx, h - pad - lh), Size(rw, lh), CornerRadius(rw / 2))
            // 0 dB, puis le gain (trait de couleur depuis 0 dB) et le curseur
            val y0 = yOfG(0.0); val yg = yOfG(gain)
            drawLine(Color(0x40FFFFFF), Offset(rx - 5.dp.toPx(), y0), Offset(rx + rw + 5.dp.toPx(), y0), 1.dp.toPx())
            drawLine(c.copy(alpha = 0.8f), Offset(w / 2, y0), Offset(w / 2, yg), 2.dp.toPx())
            val tw = (w - 2.dp.toPx()).coerceAtMost(28.dp.toPx()); val th = 2 * pad - 4.dp.toPx()
            drawRoundRect(c, Offset((w - tw) / 2, yg - th / 2), Size(tw, th), CornerRadius(4.dp.toPx()))
            drawLine(Pal.ink, Offset((w - tw) / 2 + 4.dp.toPx(), yg), Offset((w + tw) / 2 - 4.dp.toPx(), yg), 2.dp.toPx())
        }
        Text((if (gain > 0) "+" else "") + nf(gain, 1), style = Mono.copy(fontSize = 10.sp), color = if (on) Pal.text else Pal.faint,
            maxLines = 1)
    }
}

@Composable
internal fun Param(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, color: Color,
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
