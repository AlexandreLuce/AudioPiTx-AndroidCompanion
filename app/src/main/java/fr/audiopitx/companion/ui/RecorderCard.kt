package fr.audiopitx.companion.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.audiopitx.companion.ServerViewModel
import org.json.JSONObject

private val recPink = Color(0xFFFCA5A5)
private val recYellow = Color(0xFFFDE047)

/** 75 s → « 1:15 », 3725 s → « 1:02:05 » (comme la page web). */
private fun hms(sec: Double): String {
    val s = sec.toLong().coerceAtLeast(0)
    val h = s / 3600; val m = s / 60 % 60; val x = s % 60
    return (if (h > 0) "$h:${"%02d".format(m)}" else "$m") + ":" + "%02d".format(x)
}

// espaces insécables : le nombre ne se sépare pas de son unité en fin de ligne
private fun sizeTxt(b: Double) = if (b >= 1e9) nf(b / 1e9, 2) + "\u00A0Go" else nf(b / 1e6, if (b < 1e7) 1 else 0) + "\u00A0Mo"

private fun JSONObject.num(k: String): Double? = if (has(k) && !isNull(k)) (opt(k) as? Number)?.toDouble() else null

/**
 * Carte du plugin Enregistreur, en haut de l'onglet Direct, tant que le plugin est en marche (qu'il enregistre
 * ou non) : mêmes statuts, textes et commandes que la console de la page web (recRender, page 2.15).
 * Les clés seconds, bytes, threshold et emitter manquent avec le plugin 1.1 : la carte reste juste sans elles.
 */
@Composable
fun RecorderCard(vm: ServerViewModel, r: JSONObject, busy: Boolean) {
    val s = r.optJSONObject("status") ?: return
    val d = s.optJSONObject("data") ?: JSONObject()
    val known = d.has("recording")
    val on = d.optBoolean("recording")
    val forced = d.optBoolean("forced")
    val auto = d.optBoolean("auto")
    val hold = d.optBoolean("hold")
    val file = d.str("file")
    val note = d.str("note")
    val thrV = d.num("threshold")
    val thr = thrV?.let { nf(it, 0).replace("-", "−") }
    val freeGb = d.num("free_gb")

    // statut : en cours (un fichier s'écrit), en attente (démarrera au son, ou dès que l'émetteur en fournit),
    // en pause (arrêté pendant le son en automatique : reprise au son suivant un silence), arrêt
    val st = when {
        on -> St(Pal.bad, "En cours")
        forced || (auto && !hold) -> St(Pal.ok, "En attente")
        hold -> St(Pal.warn, "En pause")
        else -> St(Pal.faint, "Arrêt")
    }

    val line = buildAnnotatedString {
        fun sep() { if (length > 0) append(" · ") }
        when {
            !known -> append(s.str("text"))                         // état sans détail (programme flac absent…)
            on -> {
                d.num("seconds")?.let { withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = recPink)) { append(hms(it)) }; append("  ") }
                d.num("bytes")?.let { append(sizeTxt(it)); append(" · ") }
                append(file)                                        // nom à la fin : seul coupé si la place manque
            }
            d.has("emitter") && !d.optBoolean("emitter", true) -> append("Émetteur arrêté")
            forced -> append("Démarre dès que le son arrive")
            hold -> append("Reprise au son après un silence")
            auto -> append(if (thr != null) "Seuil $thr\u00A0dBFS" else "Démarre au son")
        }
        if (known && note.isNotBlank()) { sep(); append(note) }
        else if (known && !on && !hold && freeGb != null) { sep(); append("${nf(freeGb, 1)}\u00A0Go libres") }
    }
    val warn = (s.has("ok") && !s.isNull("ok") && !s.optBoolean("ok")) || (known && note.isNotBlank())

    val actions = r.optJSONArray("actions")
    fun has(a: String) = actions != null && (0 until actions.length()).any { actions.optString(it) == a }
    val stop = on || forced
    val port = r.optInt("web_port", 0)
    val ctx = LocalContext.current

    Section("Enregistreur", Icons.Default.FiberManualRecord, Pal.bad,
        richSubtitle = line.takeIf { it.isNotEmpty() },
        subtitleColor = if (warn) recYellow else Pal.muted,
        borderColor = if (on) Pal.bad.copy(alpha = 0.35f) else Pal.line,
        trailing = { if (known) RecStatus(st, on) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val pad = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            if (stop) Button(onClick = { vm.recorder("stop", "Enregistreur") },
                enabled = known && !busy && has("stop"), modifier = Modifier.weight(1f), contentPadding = pad,
                colors = ButtonDefaults.buttonColors(containerColor = Pal.bad.copy(alpha = 0.15f), contentColor = recPink),
                border = androidx.compose.foundation.BorderStroke(1.dp, Pal.bad.copy(alpha = 0.4f))) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(recPink))
                Spacer(Modifier.width(8.dp)); Text("Arrêter", maxLines = 1)
            } else OutlinedButton(onClick = { vm.recorder("start", "Enregistreur") },
                enabled = known && !busy && has("start"), modifier = Modifier.weight(1f), contentPadding = pad) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Pal.bad))
                Spacer(Modifier.width(8.dp)); Text("Enregistrer", maxLines = 1)
            }
            // termine le fichier en cours et continue aussitôt dans un nouveau, sans perte
            OutlinedButton(onClick = { vm.recorder("split", "Nouveau fichier") },
                enabled = known && on && !busy && has("split"), modifier = Modifier.weight(1f), contentPadding = pad) {
                Text("Nouveau fichier", maxLines = 1)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(auto, { vm.recorder(if (it) "auto_on" else "auto_off", "Automatique") }, enabled = known && !busy,
                colors = SwitchDefaults.colors(checkedTrackColor = Pal.ok, checkedThumbColor = Pal.ink))
            Text("Automatique", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp).weight(1f))
            if (port > 0) TextButton(onClick = {
                val host = Uri.parse(vm.server.baseUrl).host ?: return@TextButton
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://$host:$port/")))
            }) { Text("Fichiers ↗") }
        }
    }
}

/** Pastille de statut avec son point, qui clignote pendant l'enregistrement. */
@Composable
private fun RecStatus(st: St, on: Boolean) {
    val blink = if (on) rememberInfiniteTransition(label = "rec").animateFloat(1f, 0.25f,
        infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "dot").value else 1f
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(st.color.copy(alpha = 0.14f))
            .border(1.dp, st.color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).alpha(blink).clip(CircleShape).background(st.color))
        Spacer(Modifier.width(6.dp))
        Text(st.text, color = st.color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
