package fr.audiopitx.companion.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Disposition des onglets Direct et Égaliseur, comme la console de la page web 2.26 : ordre des cartes (appui long
 * sur un titre, puis glisser) et cartes des traitements du son repliées (toucher le titre). Retenue dans l'appli,
 * la même pour tous les Pi.
 */
class CardLayout private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("cartes", Context.MODE_PRIVATE)
    private val orders = mutableStateMapOf<String, List<String>>()
    private val folded = mutableStateListOf<String>()

    init {
        for ((k, v) in prefs.all) if (k.startsWith("ordre_") && v is String) orders[k.removePrefix("ordre_")] = v.split(',').filter { it.isNotBlank() }
        folded.addAll(prefs.getString("repliees", "").orEmpty().split(',').filter { it.isNotBlank() })
    }

    fun order(tab: String): List<String> = orders[tab].orEmpty()
    fun setOrder(tab: String, keys: List<String>) {
        if (orders[tab] == keys) return
        orders[tab] = keys
        prefs.edit().putString("ordre_$tab", keys.joinToString(",")).apply()
    }
    fun isFolded(key: String) = key in folded
    fun setFolded(key: String, f: Boolean) {
        if (f == isFolded(key)) return
        if (f) folded.add(key) else folded.remove(key)
        prefs.edit().putString("repliees", folded.joinToString(",")).apply()
    }

    companion object {
        @Volatile private var inst: CardLayout? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: CardLayout(ctx.applicationContext).also { inst = it } }
    }
}

@Composable
fun rememberCardLayout(): CardLayout {
    val ctx = LocalContext.current
    return remember { CardLayout.get(ctx) }
}

/** Défilement de l'onglet (TabPage) : la carte tenue fait défiler la page près des bords. */
class TabScroll(val state: ScrollState) { var viewport: LayoutCoordinates? = null }
val LocalTabScroll = compositionLocalOf<TabScroll?> { null }

/** Ce que la colonne de cartes dit à sa carte (Section) : en-tête à geste, repliée, liste en cours de rangement. */
class CardCtl(val foldable: Boolean, val folded: Boolean, val sorting: Boolean, val dragging: Boolean, val header: Modifier) {
    val collapsed get() = sorting || (foldable && folded)
}
val LocalCardCtl = compositionLocalOf<CardCtl?> { null }

/** Une carte de la colonne : sa clé (retenue dans l'ordre) et son contenu, une Section (ou plusieurs, la première
 *  porte le titre). */
class CardItem(val key: String, val foldable: Boolean = false, val content: @Composable () -> Unit)

/** Ordre retenu, complété des cartes jamais rangées, à leur place par défaut (après leur voisine de [all]). */
private fun arrange(saved: List<String>, all: List<String>): List<String> {
    val o = saved.filter { it in all }.distinct().toMutableList()
    all.forEachIndexed { i, k ->
        if (k in o) return@forEachIndexed
        val prev = all.subList(0, i).lastOrNull { it in o }
        o.add(if (prev == null) 0 else o.indexOf(prev) + 1, k)
    }
    return o
}

/** Colonne de cartes rangeables : appui long sur un titre puis glisser ; toucher un titre replie la carte. */
@Composable
fun ReorderCards(tab: String, all: List<String>, cards: List<CardItem>) {
    val layout = rememberCardLayout()
    val scope = rememberCoroutineScope()
    val d = remember(tab) { CardDrag(tab, layout, scope) }
    val density = LocalDensity.current
    val byKey = cards.associateBy { it.key }
    val order = arrange(layout.order(tab), all).filter { it in byKey }
    d.scroll = LocalTabScroll.current
    d.haptic = LocalHapticFeedback.current
    d.gap = with(density) { 14.dp.roundToPx() }
    d.edge = with(density) { 72.dp.toPx() }
    SideEffect { d.order = order; d.all = all }

    Layout(
        content = {
            for (k in order) key(k) {
                val c = byKey.getValue(k)
                val ctl = CardCtl(c.foldable, c.foldable && layout.isFolded(k), d.sorting, d.key == k, d.header(k, c.foldable))
                CompositionLocalProvider(LocalCardCtl provides ctl) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) { c.content() }
                }
            }
        },
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { d.col = it },
    ) { ms, cons ->
        val ps = ms.map { it.measure(cons.copy(minHeight = 0)) }
        val tops = HashMap<String, Int>()
        val hs = HashMap<String, Int>()
        var y = 0
        ps.forEachIndexed { i, p ->                     // carte vide (rien à montrer) : ni place ni écart
            val k = order[i]
            hs[k] = p.height; tops[k] = y
            if (p.height > 0) y += p.height + d.gap
        }
        // pendant le rangement, les cartes déplacées glissent jusqu'à leur nouvelle place
        if (d.sorting && order != d.lastOrder) for ((k, t) in tops) {
            val old = d.tops[k] ?: continue
            if (k == d.key || old == t || (hs[k] ?: 0) == 0) continue
            val a = d.slide.getOrPut(k) { Animatable(0f) }
            val from = a.value + (old - t)
            d.scope.launch { a.snapTo(from); a.animateTo(0f, tween(160)) }
        }
        d.lastOrder = order
        d.tops = tops; d.heights = hs
        layout(cons.maxWidth, (y - d.gap).coerceAtLeast(0)) {
            ps.forEachIndexed { i, p ->
                val k = order[i]
                val t = tops.getValue(k)
                val a = d.slide[k]
                when {
                    k == d.key -> p.placeWithLayer(0, t, zIndex = 1f) {
                        translationY = d.finger - d.grab - d.colNow() - t    // sous le doigt
                        shadowElevation = 16.dp.toPx()
                        shape = RoundedCornerShape(20.dp)
                    }
                    a != null -> p.placeWithLayer(0, t) { translationY = a.value }
                    else -> p.place(0, t)
                }
            }
        }
    }
}

/** Geste et état du rangement d'une colonne de cartes. Positions : y dans la fenêtre (doigt) ou dans la colonne. */
private class CardDrag(val tab: String, val layout: CardLayout, val scope: CoroutineScope) {
    var all: List<String> = emptyList()
    var order: List<String> = emptyList()               // cartes présentes, dans l'ordre affiché
    var scroll: TabScroll? = null
    var haptic: HapticFeedback? = null
    var gap = 0
    var edge = 0f
    var key by mutableStateOf<String?>(null)            // carte tenue
    var sorting by mutableStateOf(false)                // toutes les cartes réduites à leur titre
    var finger by mutableFloatStateOf(0f)
    var grab = 0f                                       // doigt − haut de la carte tenue
    var colWin0 = 0f
    var scroll0 = 0
    var ready = false                                   // liste réduite et recalée sous le doigt
    var tops: Map<String, Int> = emptyMap()
    var heights: Map<String, Int> = emptyMap()
    var lastOrder: List<String> = emptyList()
    var col: LayoutCoordinates? = null
    val headers = HashMap<String, LayoutCoordinates>()
    val slide = HashMap<String, Animatable<Float, AnimationVector1D>>()

    /** Haut de la colonne dans la fenêtre, d'après le défilement (sans attendre la mise en page). */
    fun colNow() = colWin0 + scroll0 - (scroll?.state?.value ?: 0)
    private fun shown() = order.filter { (heights[it] ?: 0) > 0 }

    /** Range les cartes affichées dans l'ordre [vis] ; les cartes absentes gardent leur place. */
    private fun place(vis: List<String>): Boolean {
        val full = arrange(layout.order(tab), all)
        val set = vis.toSet()
        val it = vis.iterator()
        val next = full.map { k -> if (k in set) it.next() else k }
        if (next == full) return false
        layout.setOrder(tab, next)
        return true
    }

    fun step(k: String, by: Int): Boolean {             // TalkBack : monter ou descendre d'un cran
        val vis = shown().toMutableList()
        val i = vis.indexOf(k)
        val j = i + by
        if (i < 0 || j !in vis.indices) return false
        vis.removeAt(i); vis.add(j, k)
        return place(vis)
    }

    fun start(k: String, y: Float) {
        if (key != null) return
        val c = col ?: return
        colWin0 = c.positionInWindow().y
        scroll0 = scroll?.state?.value ?: 0
        grab = y - (colWin0 + (tops[k] ?: 0))
        finger = y
        ready = false
        key = k
        sorting = true
        haptic?.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            withFrameNanos {}; withFrameNanos {}          // cartes réduites : la place de la carte tenue revient sous le doigt
            scroll?.state?.scrollBy(colNow() + (tops[k] ?: 0) - (finger - grab))
            ready = true
            while (key == k && sorting) {                 // près d'un bord, la page défile
                withFrameNanos {}
                val vp = scroll?.viewport ?: continue
                val top = vp.positionInWindow().y
                val bot = top + vp.size.height
                val v = when {
                    finger < top + edge -> (finger - top - edge) / 5f
                    finger > bot - edge -> (finger - bot + edge) / 5f
                    else -> 0f
                }
                if (v != 0f) { scroll?.state?.scrollBy(v.coerceIn(-28f, 28f)); move(null) }
            }
        }
    }

    fun move(y: Float?) {
        if (y != null) finger = y
        val k = key ?: return
        if (!ready || !sorting) return
        val h = heights[k] ?: return
        val mid = finger - grab - colNow() + h / 2f
        val vis = shown()
        val others = vis.filter { it != k }
        var i = others.indexOfFirst { mid < (tops[it] ?: 0) + (heights[it] ?: 0) / 2f }
        if (i < 0) i = others.size
        if (vis.indexOf(k) != i && place(others.toMutableList().apply { add(i, k) }))
            haptic?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun end() {
        val k = key ?: return
        if (!sorting) return
        sorting = false
        ready = false
        var at = finger - grab                              // haut de la carte posée, dans la fenêtre
        scroll?.viewport?.let { vp ->                       // titre entièrement visible, même lâchée au bord
            val top = vp.positionInWindow().y + gap
            val bot = top - 2 * gap + vp.size.height - (heights[k] ?: 0)
            at = at.coerceIn(top, maxOf(top, bot))
        }
        scope.launch {
            withFrameNanos {}; withFrameNanos {}          // cartes dépliées : la carte posée reste où on l'a lâchée
            scroll?.state?.scrollBy(colNow() + (tops[k] ?: 0) - at)
            withFrameNanos {}
            key = null
            slide.clear()
        }
    }

    /** En-tête d'une carte : toucher la replie (si elle se replie), appui long puis glisser la déplace. */
    fun header(k: String, foldable: Boolean): Modifier = Modifier
        .onGloballyPositioned { headers[k] = it }
        .pointerInput(k, foldable) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val lp = awaitLongPressOrCancellation(down.id)
                if (lp == null) {                         // toucher (pas un défilement, pas un interrupteur)
                    val up = currentEvent.changes.firstOrNull { it.id == down.id }
                    if (foldable && up != null && up.changedToUp() && !up.isConsumed) {
                        up.consume(); layout.setFolded(k, !layout.isFolded(k))
                    }
                    return@awaitEachGesture
                }
                val hc = headers[k] ?: return@awaitEachGesture
                start(k, hc.localToWindow(lp.position).y)
                if (key != k) return@awaitEachGesture
                lp.consume()
                try {
                    while (true) {                        // en premier (Initial) : ni défilement ni interrupteur
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val c = ev.changes.firstOrNull { it.id == lp.id } ?: break
                        c.consume()
                        if (!c.pressed) break
                        move(hc.localToWindow(c.position).y)
                    }
                } finally { end() }
            }
        }
        .semantics {
            customActions = listOf(
                CustomAccessibilityAction("Monter la carte") { step(k, -1) },
                CustomAccessibilityAction("Descendre la carte") { step(k, 1) },
            )
            if (foldable) onClick(if (layout.isFolded(k)) "Déplier" else "Réduire") { layout.setFolded(k, !layout.isFolded(k)); true }
        }
}
