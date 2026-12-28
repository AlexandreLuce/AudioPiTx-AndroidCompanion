package fr.audiopitx.companion.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import fr.audiopitx.companion.Meter
import kotlinx.coroutines.CoroutineScope
import java.util.Locale

/** Lance [block] tant que l'écran est visible (appli au premier plan), et l'arrête sinon. */
@Composable
fun WhileVisible(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(block)
    LaunchedEffect(owner, *keys) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { current() } }
}

@Composable
fun Section(
    title: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    richSubtitle: AnnotatedString? = null,          // à la place de subtitle (chiffres en gras…)
    subtitleColor: Color = Pal.muted,
    borderColor: Color = Pal.line,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    // dans une colonne de cartes rangeables (ReorderCards) : en-tête à geste, chevron si elle se replie
    val ctl = LocalCardCtl.current
    CompositionLocalProvider(LocalCardCtl provides null) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Pal.card,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (ctl?.dragging == true) Pal.acc.copy(alpha = 0.5f) else borderColor),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row((ctl?.header ?: Modifier), verticalAlignment = Alignment.CenterVertically) {
                if (ctl != null) Grip(ctl.dragging)
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp)) }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (richSubtitle != null) Text(richSubtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    else if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                trailing()
                if (ctl?.foldable == true) {
                    val turn by animateFloatAsState(if (ctl.folded) -90f else 0f, label = "pli")
                    Icon(Icons.Default.ExpandMore, null, tint = Pal.faint, modifier = Modifier.padding(start = 6.dp).size(22.dp).rotate(turn))
                }
            }
            val body = @Composable {
                Column(Modifier.fillMaxWidth().gapIfContent(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
            when {
                ctl == null -> body()
                ctl.sorting -> {}                                   // rangement : titres seuls
                else -> AnimatedVisibility(!(ctl.foldable && ctl.folded),
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()) { body() }
            }
        }
    }
    }
}

/** Écart au-dessus du contenu d'une carte, s'il y en a un. */
private fun Modifier.gapIfContent(gap: Dp) = layout { m, c ->
    val p = m.measure(c)
    val g = if (p.height > 0) gap.roundToPx() else 0
    layout(p.width, p.height + g) { p.place(0, g) }
}

/** Poignée discrète dans la marge gauche de la carte : elle se déplace (appui long sur son titre). */
@Composable
private fun Grip(active: Boolean) {
    val c = if (active) Pal.acc else Pal.faint.copy(alpha = 0.55f)
    Canvas(Modifier.layout { m, cons ->
        val p = m.measure(cons)
        layout(0, p.height) { p.place(-13.dp.roundToPx(), 0) }
    }.size(8.dp, 14.dp)) {
        for (x in listOf(2f, 6f)) for (y in listOf(2f, 7f, 12f)) drawCircle(c, 1.3.dp.toPx(), Offset(x.dp.toPx(), y.dp.toPx()))
    }
}

@Composable
fun Dot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color))
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
        color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1,
    )
}

@Composable
fun Kv(label: String, value: String, valueColor: Color = Pal.text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        Text(label, color = Pal.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp))
        Text(value, color = valueColor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
fun Metric(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null, color: Color = Pal.text) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Pal.card2).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, color = Pal.muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (sub != null) Text(sub, color = Pal.faint, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Confirm(title: String, text: String, ok: String, onOk: () -> Unit, onDismiss: () -> Unit, danger: Boolean = true) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onOk() }) { Text(ok, color = if (danger) Pal.bad else Pal.acc) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
        containerColor = Pal.card2,
    )
}

// ------------------------------------------------------------------------- vumètre

private const val DB_MIN = -60f
private fun dbX(db: Float) = ((db - DB_MIN) / -DB_MIN).coerceIn(0f, 1f)
private val vuBrush = listOf(Pal.ok, Pal.ok, Pal.lime, Pal.warn, Pal.orange, Pal.bad)

/** Une barre par voie : RMS en dégradé, crête en trait, maintien de crête 1,5 s, voyant de saturation. */
/** Réduction du limiteur, la plus forte de la dernière seconde (relevés 20 fois par seconde : illisibles sinon). */
@Composable
fun heldReduction(lim: Float?): Double {
    val hold = remember { mutableFloatStateOf(0f) }
    val at = remember { mutableLongStateOf(0L) }
    val now = System.currentTimeMillis()
    val v = lim ?: 0f
    if (lim == null || v >= hold.floatValue || now - at.longValue > 1000) { hold.floatValue = v; at.longValue = now }
    return if (hold.floatValue >= 0.1f) hold.floatValue.toDouble() else 0.0
}

@Composable
fun VuMeter(title: String, meters: List<Meter>?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = Pal.muted, modifier = Modifier.weight(1f))
            val pk = meters?.maxOf { it.peak }
            Text(if (pk == null || pk <= -119f) "— dBFS" else "${nf(pk.toDouble(), 1)} dBFS", style = Mono, color = Pal.muted)
        }
        listOf("G", "D").forEachIndexed { i, ch -> VuBar(ch, meters?.getOrNull(i)) }
        VuScale()
    }
}

@Composable
private fun VuBar(label: String, m: Meter?) {
    val rms by animateFloatAsState(dbX(m?.rms ?: -120f), tween(60, easing = LinearEasing), label = "rms")
    val peak by animateFloatAsState(dbX(m?.peak ?: -120f), tween(60, easing = LinearEasing), label = "peak")
    val hold = remember { mutableFloatStateOf(0f) }
    val holdAt = remember { mutableLongStateOf(0L) }
    val now = System.currentTimeMillis()
    val p = dbX(m?.peak ?: -120f)
    if (p >= hold.floatValue) { hold.floatValue = p; holdAt.longValue = now }
    else if (now - holdAt.longValue > 1500) hold.floatValue = maxOf(p, hold.floatValue - 0.015f)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Mono, color = Pal.faint, modifier = Modifier.width(16.dp))
        Canvas(Modifier.weight(1f).height(14.dp)) {
            val r = CornerRadius(4.dp.toPx())
            drawRoundRect(Color(0x40000000), cornerRadius = r)
            val brush = Brush.horizontalGradient(vuBrush, 0f, size.width)
            drawRoundRect(brush, size = Size(size.width * rms, size.height), cornerRadius = r)
            drawRoundRect(brush, size = Size(size.width * peak, size.height), cornerRadius = r, alpha = 0.35f)
            val hx = size.width * hold.floatValue
            if (hold.floatValue > 0f) drawLine(Color.White.copy(alpha = 0.85f), Offset(hx, 0f), Offset(hx, size.height), 2.dp.toPx())
        }
        Spacer(Modifier.width(8.dp))
        Dot(if (m?.clip == true) Pal.bad else Color(0x33EF4444), 9)
    }
}

@Composable
private fun VuScale() {
    Row {
        Spacer(Modifier.width(16.dp))
        // repères et libellés placés à leur valeur exacte sur la même échelle que les barres
        BoxWithConstraints(Modifier.weight(1f).height(18.dp)) {
            val w = maxWidth
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                for (db in listOf(-48, -36, -24, -18, -12, -6, -3, 0)) {
                    val x = size.width * dbX(db.toFloat())
                    drawLine(Pal.faint, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                }
            }
            for (db in listOf(-48, -24, -12, -6, 0)) {
                Text(db.toString(), style = Mono.copy(fontSize = 10.sp), color = Pal.faint,
                    modifier = Modifier.offset(x = w * dbX(db.toFloat()) - if (db == 0) 8.dp else 10.dp, y = 5.dp))
            }
        }
        Spacer(Modifier.width(17.dp))
    }
}

// ------------------------------------------------------------------------- formats

private val FR = Locale.FRANCE
fun nf(v: Double, d: Int = 0): String = String.format(FR, "%.${d}f", v)

fun duration(s: Long?): String {
    if (s == null || s < 0) return "—"
    val d = s / 86400; val h = s % 86400 / 3600; val m = s % 3600 / 60
    return when {
        d > 0 -> "$d j $h h"
        h > 0 -> "$h h ${"%02d".format(m)}"
        m > 0 -> "$m min"
        else -> "$s s"
    }
}

fun khz(rate: Int) = if (rate % 1000 == 0) "${rate / 1000} kHz" else "${nf(rate / 1000.0, 1)} kHz"
fun audioFmt(rate: Int, bits: Int, ch: Int) = "${khz(rate)} · $bits bits · ${if (ch == 1) "mono" else "stéréo"}"

/** Bouton « par défaut » commun à toutes les cartes de traitement (comme la page web) : un premier appui l'arme
 *  (3 s), le second remet les réglages. Jamais le bypass ni les préréglages. */
@Composable
fun ResetButton(what: String, onReset: () -> Unit) {
    var armedAt by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableLongStateOf(0L) }
    val armed = armedAt > 0
    LaunchedEffect(armedAt) { if (armedAt > 0) { kotlinx.coroutines.delay(3000); armedAt = 0 } }
    androidx.compose.material3.IconButton(
        onClick = { if (armed) { armedAt = 0; onReset() } else armedAt = android.os.SystemClock.elapsedRealtime() },
        modifier = Modifier.size(40.dp),
        colors = androidx.compose.material3.IconButtonDefaults.iconButtonColors(
            containerColor = if (armed) Pal.warn else Color.Transparent, contentColor = if (armed) Pal.ink else Pal.muted),
    ) {
        Icon(Icons.Default.RestartAlt,
            contentDescription = if (armed) "Toucher encore pour remettre par défaut : $what" else "Par défaut : $what",
            modifier = Modifier.size(22.dp))
    }
}

/** Réglages secondaires d'une carte, ouverts à la demande (gardé ouvert ou fermé d'une visite à l'autre de l'écran) :
 *  en direct, seules les commandes du jeu restent sous la main. */
@Composable
fun More(title: String, key: String, content: @Composable ColumnScope.() -> Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable(key) { androidx.compose.runtime.mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .clickable { open = !open }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = Pal.muted, modifier = Modifier.weight(1f))
        Icon(Icons.Default.ExpandMore, if (open) "Replier" else "Déplier", tint = Pal.muted,
            modifier = Modifier.rotate(if (open) 180f else 0f))
    }
    AnimatedVisibility(open, enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
