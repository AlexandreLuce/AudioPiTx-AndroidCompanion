package fr.audiopitx.companion.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.audiopitx.companion.ServerViewModel
import kotlinx.coroutines.delay
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// ---------------------------------------------------------------- écho et réverbération (plugin activé sur le Pi)
// Portage de la carte de la console web (page 2.25, moteur audio 2.3 ou plus) : mêmes réglages, mêmes bornes.
private val FX = Color(0xFFA78BFA)
private val ECHO = Color(0xFF38BDF8)
private val REV = Color(0xFFA78BFA)
private val PING_R = Color(0xFFF472B6)
private val REC = Color(0xFFEF4444)
private const val XDB = -60.0

/** Réglages par défaut (EQDEF de la page web, EQ_DEFAULT du moteur) : bouton « Par défaut ». */
private val FX_DEF = mapOf("echo_level" to 20.0, "echo_time" to 350.0, "echo_fb" to 30.0, "echo_tone" to 6000.0,
    "echo_ping" to 0.0, "rev_level" to 25.0, "rev_size" to 60.0, "rev_time" to 2.0, "rev_damp" to 40.0, "rev_pre" to 20.0)

/** Nombre à au plus d décimales, sans zéros inutiles : 1,5 ; 2. */
private fun nfMax(v: Double, d: Int) = nf(v, d).let { if (',' in it) it.trimEnd('0').trimEnd(',') else it }
private fun ms(v: Double) = if (v >= 1000) nfMax(v / 1000, 2) + "\u00A0s" else "${v.roundToInt()}\u00A0ms"
private fun secs(v: Double) = nf(v, if (v < 1) 2 else 1) + "\u00A0s"
private fun pct(v: Double) = "${v.roundToInt()}\u00A0%"

private fun logPos(v: Double, lo: Double, hi: Double) = (ln(v.coerceIn(lo, hi) / lo) / ln(hi / lo)).toFloat()
private fun logVal(p: Float, lo: Double, hi: Double) = lo * (hi / lo).pow(p.toDouble().coerceIn(0.0, 1.0))

/** Échos au-dessus de -60 dB (sans la tonalité), comme la page. */
private fun fxRepeats(eq: Map<String, Double>): Int {
    val l = eq.v("echo_level") / 100; val fb = eq.v("echo_fb") / 100
    if (l <= 0) return 0
    val lead = 20 * log10(l)
    if (lead < XDB) return 0
    return if (fb <= 0) 1 else min(200, 1 + floor((lead - XDB) / (-20 * log10(fb))).toInt())
}

/** Préréglages publiés par le plugin dans son statut (à plat : p1…p5, p1d…p5d ; preset : numéro en cours ou 0). */
private data class Preset(val name: String, val desc: String)

private fun presets(p: JSONObject?): Pair<Int, List<Preset?>>? {
    val d = p?.optJSONObject("status")?.optJSONObject("data") ?: return null
    if (!d.has("preset")) return null
    return d.optInt("preset") to (1..5).map { i -> d.optString("p$i").takeIf { it.isNotBlank() }?.let { Preset(it, d.optString("p${i}d")) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EchoSection(vm: ServerViewModel, eq: Map<String, Double>, trail: Boolean) {
    WhileVisible(vm, "echo") { vm.echoLoop() }
    val plugin by vm.echo.collectAsState()
    val busy by vm.busy.collectAsState()
    val on = !eq.flag("fx_bypass")
    val lv = eq.v("echo_level"); val rv = eq.v("rev_level")
    val sub = buildList {
        add(if (lv > 0) "écho ${pct(lv)}, ${ms(eq.v("echo_time"))}" else "écho éteint")
        add(if (rv > 0) "réverbération ${pct(rv)}, ${secs(eq.v("rev_time"))}" else "réverbération éteinte")
    }.joinToString(" · ").replaceFirstChar { it.uppercase() }
    Section("Écho et réverbération", Icons.Default.SurroundSound, FX,
        subtitle = if (on) "$sub · après le filtre"
            else if (trail) "Contourné : répétitions et traîne en train de s'éteindre"
            else "Contourné : le son passe sans écho ni réverbération",
        trailing = {
            if (!on && trail) Pill("TRAÎNE", FX, Modifier.padding(end = 6.dp))
            Switch(on, { vm.setEq(mapOf("fx_bypass" to if (it) 0.0 else 1.0)) })
        }) {
        FxGraph(eq, on)
        FxInfo(eq)

        // ---- écho
        SubTitle("Écho", ECHO, lv > 0)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val ping = eq.flag("echo_ping")
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                listOf(false to "Stéréo", true to "Ping-pong").forEachIndexed { i, (v, t) ->
                    SegmentedButton(ping == v, { vm.setEq(mapOf("echo_ping" to if (v) 1.0 else 0.0)) },
                        SegmentedButtonDefaults.itemShape(i, 2),
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = ECHO.copy(alpha = 0.22f), activeContentColor = ECHO),
                        icon = {}) { Text(t, maxLines = 1, fontSize = 12.sp) }
                }
            }
            TapButton { vm.setEq(mapOf("echo_time" to it)) }
        }
        Param("Niveau", pct(lv), lv.toFloat(), 0f..100f, ECHO,
            onReset = { vm.setEq(mapOf("echo_level" to FX_DEF["echo_level"]!!)) }) { vm.setEq(mapOf("echo_level" to it.roundToInt().toDouble())) }
        Param("Temps", ms(eq.v("echo_time")) + " · ${(60000 / eq.v("echo_time").coerceAtLeast(10.0)).roundToInt()} BPM",
            logPos(eq.v("echo_time"), 10.0, 2000.0), 0f..1f, ECHO,
            onReset = { vm.setEq(mapOf("echo_time" to FX_DEF["echo_time"]!!)) }) {
            val v = logVal(it, 10.0, 2000.0)
            val s = if (v < 100) 1.0 else if (v < 1000) 5.0 else 10.0
            vm.setEq(mapOf("echo_time" to ((v / s).roundToInt() * s).coerceIn(10.0, 2000.0)))
        }
        Param("Répétitions", pct(eq.v("echo_fb")), eq.v("echo_fb").toFloat(), 0f..95f, ECHO,
            onReset = { vm.setEq(mapOf("echo_fb" to FX_DEF["echo_fb"]!!)) }) { vm.setEq(mapOf("echo_fb" to it.roundToInt().toDouble())) }
        Param("Tonalité", hz(eq.v("echo_tone")), logPos(eq.v("echo_tone"), 500.0, 20000.0), 0f..1f, ECHO,
            onReset = { vm.setEq(mapOf("echo_tone" to FX_DEF["echo_tone"]!!)) }) {
            vm.setEq(mapOf("echo_tone" to snapHz(logVal(it, 500.0, 20000.0)).coerceIn(500.0, 20000.0)))
        }

        // ---- réverbération
        SubTitle("Réverbération", REV, rv > 0)
        Param("Niveau", pct(rv), rv.toFloat(), 0f..100f, REV,
            onReset = { vm.setEq(mapOf("rev_level" to FX_DEF["rev_level"]!!)) }) { vm.setEq(mapOf("rev_level" to it.roundToInt().toDouble())) }
        Param("Taille", pct(eq.v("rev_size")), eq.v("rev_size").toFloat(), 0f..100f, REV,
            onReset = { vm.setEq(mapOf("rev_size" to FX_DEF["rev_size"]!!)) }) { vm.setEq(mapOf("rev_size" to it.roundToInt().toDouble())) }
        Param("Durée", secs(eq.v("rev_time")), logPos(eq.v("rev_time"), 0.2, 10.0), 0f..1f, REV,
            onReset = { vm.setEq(mapOf("rev_time" to FX_DEF["rev_time"]!!)) }) {
            val v = logVal(it, 0.2, 10.0)
            vm.setEq(mapOf("rev_time" to (if (v < 1) (v * 20).roundToInt() / 20.0 else (v * 10).roundToInt() / 10.0).coerceIn(0.2, 10.0)))
        }
        Param("Amortissement des aigus", pct(eq.v("rev_damp")), eq.v("rev_damp").toFloat(), 0f..100f, REV,
            onReset = { vm.setEq(mapOf("rev_damp" to FX_DEF["rev_damp"]!!)) }) { vm.setEq(mapOf("rev_damp" to it.roundToInt().toDouble())) }
        Param("Pré-délai", "${eq.v("rev_pre").roundToInt()}\u00A0ms", eq.v("rev_pre").toFloat(), 0f..250f, REV,
            onReset = { vm.setEq(mapOf("rev_pre" to FX_DEF["rev_pre"]!!)) }) { vm.setEq(mapOf("rev_pre" to it.roundToInt().toDouble())) }

        // ---- préréglages (gardés par le plugin) et réglages par défaut
        PresetRow(vm, presets(plugin), plugin != null, "fx" in busy)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Touchez une valeur pour la remettre par défaut", style = MaterialTheme.typography.bodySmall,
                color = Pal.muted, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.setEq(FX_DEF) }) { Text("Par défaut") }
        }
    }
}

@Composable
private fun SubTitle(text: String, color: Color, on: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Dot(if (on) color else Pal.faint, 8)
        Text(text, style = MaterialTheme.typography.titleSmall, color = if (on) color else Pal.muted,
            modifier = Modifier.padding(start = 8.dp))
        if (!on) Text("  niveau à 0 %", style = MaterialTheme.typography.bodySmall, color = Pal.faint)
    }
}

/** Tap tempo : moyenne des intervalles des derniers appuis (6 au plus), remise à zéro après 2,5 s sans appui. */
@Composable
private fun TapButton(onTempo: (Double) -> Unit) {
    val taps = remember { ArrayDeque<Long>() }
    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(flash) { if (flash) { delay(90); flash = false } }
    OutlinedButton(
        onClick = {
            val t = SystemClock.elapsedRealtime()
            if (taps.isNotEmpty() && t - taps.last() > 2500) taps.clear()
            taps.addLast(t)
            if (taps.size > 6) taps.removeFirst()
            flash = true
            if (taps.size >= 2) onTempo(((taps.last() - taps.first()).toDouble() / (taps.size - 1)).roundToInt().toDouble().coerceIn(10.0, 2000.0))
        },
        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (flash) ECHO else Color.Transparent,
            contentColor = if (flash) Pal.ink else ECHO),
        contentPadding = PaddingValues(horizontal = 18.dp),
    ) { Text("Tap", fontWeight = FontWeight.Bold) }
}

/** Réponse dans le temps : son direct, échos (bleu ; rose à droite en ping-pong), enveloppe de la traîne. */
@Composable
private fun FxGraph(eq: Map<String, Double>, on: Boolean) {
    val tm = rememberTextMeasurer()
    val label = TextStyle(color = Pal.faint, fontSize = 10.sp)
    val n = fxRepeats(eq)
    val et = eq.v("echo_time") / 1000; val el = eq.v("echo_level"); val fb = eq.v("echo_fb") / 100
    val rl = eq.v("rev_level"); val rt = eq.v("rev_time"); val pre = eq.v("rev_pre") / 1000
    val hf = rt * (1 - 0.92 * eq.v("rev_damp") / 100)
    val need = max(max(n * et, if (rl > 0) pre + rt else 0.0), 0.3)
    val span = listOf(0.5, 1.0, 2.0, 3.0, 5.0, 8.0, 12.0, 20.0).firstOrNull { it >= need * 1.05 } ?: 20.0
    val alpha = if (on) 1f else 0.45f
    Canvas(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).background(Pal.ink)) {
        val l = 30.dp.toPx(); val r = 8.dp.toPx(); val t = 8.dp.toPx(); val b = 18.dp.toPx()
        val w = size.width; val h = size.height
        fun x(s: Double) = (l + s / span * (w - l - r)).toFloat()
        fun y(db: Double) = (t + db.coerceIn(XDB, 0.0) / XDB * (h - t - b)).toFloat()
        val step = if (span <= 1) 0.1 else if (span <= 3) 0.5 else if (span <= 8) 1.0 else 2.0
        var s = 0.0
        while (s <= span + 1e-9) {
            drawLine(Color(0x0EFFFFFF), Offset(x(s), t), Offset(x(s), h - b), 1.dp.toPx())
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
        // enveloppe de la traîne : niveau de l'envoi, -60 dB après la durée ; pointillés : les aigus (amortissement)
        if (rl > 0) {
            val top = 20 * log10(rl / 100) - 6
            fun at(T: Double, tt: Double) = y(top + (XDB - top) * min(1.0, (tt - pre) / T))
            val end = min(span, pre + rt)
            val p = Path().apply {
                moveTo(x(pre), y(XDB)); lineTo(x(pre), y(top)); lineTo(x(end), at(rt, end)); lineTo(x(end), y(XDB)); close()
            }
            drawPath(p, REV.copy(alpha = 0.14f * alpha))
            drawPath(p, REV.copy(alpha = alpha), style = Stroke(1.6.dp.toPx()))
            if (eq.v("rev_damp") > 0) {
                val he = min(span, pre + hf)
                drawLine(REV.copy(alpha = 0.7f * alpha), Offset(x(pre), y(top)), Offset(x(he), at(hf, he)), 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
            }
        }
        drawLine(Color(0x59FFFFFF), Offset(x(0.0), y(XDB)), Offset(x(0.0), y(0.0)), 3.dp.toPx(), cap = StrokeCap.Round)
        var k = 1
        while (k <= n && k * et <= span) {
            val db = 20 * log10(el / 100) + (k - 1) * 20 * log10(max(fb, 1e-9))
            val c = if (eq.flag("echo_ping") && k % 2 == 0) PING_R else ECHO
            drawLine(c.copy(alpha = alpha), Offset(x(k * et), y(XDB)), Offset(x(k * et), y(db)), 3.dp.toPx(), cap = StrokeCap.Round)
            k++
        }
    }
}

@Composable
private fun FxInfo(eq: Map<String, Double>) {
    val n = fxRepeats(eq)
    val hf = eq.v("rev_time") * (1 - 0.92 * eq.v("rev_damp") / 100)
    val parts = listOf(
        if (eq.v("echo_level") > 0) "Écho ${ms(eq.v("echo_time"))} (${(60000 / eq.v("echo_time").coerceAtLeast(10.0)).roundToInt()} BPM à la noire), " +
            "$n répétition${if (n > 1) "s" else ""} au-dessus de −60 dB" + if (eq.flag("echo_ping")) ", ping-pong" else ""
        else "Écho éteint (niveau 0 %)",
        if (eq.v("rev_level") > 0) "réverbération ${secs(eq.v("rev_time"))}" +
            (if (eq.v("rev_damp") > 0) " (aigus ${secs(max(hf, 0.05))}, pointillés)" else "") + ", pré-délai ${eq.v("rev_pre").roundToInt()} ms"
        else "réverbération éteinte (niveau 0 %)",
    )
    val hot = eq.v("echo_fb") >= 85 && eq.v("echo_level") > 0
    Text(parts.joinToString(" · ") + if (hot) " · répétitions très longues : la sortie peut saturer" else "",
        style = MaterialTheme.typography.bodySmall, color = if (hot) Pal.warn else Pal.muted)
}

/** Préréglages 1 à 5 (rappel) ; Rec puis un numéro : enregistrer les réglages actuels (annulé après 8 s). */
@Composable
private fun PresetRow(vm: ServerViewModel, pr: Pair<Int, List<Preset?>>?, running: Boolean, busy: Boolean) {
    var armAt by rememberSaveable { mutableStateOf(0L) }
    val armed = armAt > 0
    LaunchedEffect(armAt) { if (armAt > 0) { delay(8000); armAt = 0 } }
    val cur = pr?.first ?: 0
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.card2)
        .border(1.dp, if (armed) REC else Pal.line, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PRÉRÉGLAGES", style = Mono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold), color = Pal.muted)
            Spacer(Modifier.width(8.dp))
            val name = pr?.second?.getOrNull(cur - 1)
            Text(when {
                armed -> "choisir le numéro où enregistrer…"
                !running -> "plugin arrêté"
                name != null -> "$cur. ${name.name}"
                else -> "réglage modifié"
            }, style = MaterialTheme.typography.bodySmall, color = if (armed) REC else Pal.muted, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            for (i in 1..5) {
                val sel = cur == i && !armed
                val p = pr?.second?.getOrNull(i - 1)
                OutlinedButton(
                    onClick = {
                        if (armed) { armAt = 0; vm.echoCmd("save$i", "Préréglage $i enregistré") }
                        else vm.echoCmd("preset$i", "Préréglage $i" + (p?.let { " : ${it.name}" } ?: ""))
                    },
                    enabled = running && !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                    contentPadding = PaddingValues(0.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (armed) REC else if (sel) FX else Pal.line),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = if (sel) FX else Color.Transparent,
                        contentColor = if (sel) Pal.ink else Pal.text),
                ) { Text("$i", fontWeight = FontWeight.Bold) }
            }
            OutlinedButton(
                onClick = { armAt = if (armed) 0 else SystemClock.elapsedRealtime() },
                enabled = running && !busy,
                modifier = Modifier.heightIn(min = 40.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, if (armed) REC else Pal.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = if (armed) REC.copy(alpha = 0.18f) else Color.Transparent,
                    contentColor = if (armed) Color(0xFFFECACA) else Pal.text),
            ) {
                Icon(Icons.Default.FiberManualRecord, null, tint = REC, modifier = Modifier.padding(end = 4.dp).size(12.dp))
                Text("Rec", fontWeight = FontWeight.Bold)
            }
        }
        // description du préréglage en cours (ce que la page montre au survol)
        pr?.second?.getOrNull(cur - 1)?.takeIf { !armed && it.desc.isNotBlank() }?.let {
            Text(it.desc, style = MaterialTheme.typography.bodySmall, color = Pal.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
