package fr.audiopitx.companion.ui

import androidx.compose.ui.graphics.Color
import org.json.JSONObject

/** Lecture de /api/status : mêmes règles que la page web. */
data class St(val color: Color, val text: String)

fun JSONObject.obj(k: String): JSONObject? = optJSONObject(k)
fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

fun emitterState(s: JSONObject): St {
    val svc = s.obj("service") ?: JSONObject()
    val em = s.obj("emitter")
    return when (svc.str("ActiveState")) {
        "active" -> when {
            em == null -> St(Pal.warn, "Démarrage…")
            em.optInt("stall") != 0 -> St(Pal.warn, "Pas de signal I2S")
            else -> St(Pal.ok, "En marche")
        }
        "activating", "reloading" -> St(Pal.warn, "Démarrage…")
        "failed" -> St(Pal.bad, "En défaut")
        "deactivating" -> St(Pal.warn, "Arrêt…")
        else -> St(Pal.faint, "Arrêté")
    }
}

fun vbanOn(s: JSONObject): Boolean {
    val em = s.obj("emitter")
    return if (em != null && em.has("vban")) em.optInt("vban") != 0 else s.obj("conf")?.str("VBAN_ENABLED") != "0"
}

fun vbanTarget(s: JSONObject): String {
    val c = s.obj("conf") ?: return "—"
    return "${c.str("VBAN_IP").ifBlank { "?" }}:${c.str("VBAN_PORT").ifBlank { "6980" }} · ${c.str("VBAN_STREAM").ifBlank { "Stream1" }}"
}

fun sendspinState(s: JSONObject): St? {
    val ss = s.obj("sendspin") ?: return null
    val on = ss.obj("conf")?.str("SENDSPIN_ENABLED") == "1"
    val st = ss.obj("status")
    val live = ss.str("service") == "active" && st != null
    return when {
        !ss.optBoolean("installed") -> St(Pal.bad, "Non installé")
        !on -> St(Pal.faint, "Désactivé")
        ss.str("service") == "failed" -> St(Pal.bad, "En défaut")
        !live -> St(Pal.warn, "Démarrage…")
        st!!.optBoolean("connected") && st.optBoolean("streaming") -> St(Pal.ok, "En lecture")
        st.optBoolean("connected") -> St(Pal.acc, "Connecté")
        else -> St(Pal.warn, "En attente de Music Assistant")
    }
}

fun dlnaState(s: JSONObject): St? {
    val dl = s.obj("dlna") ?: return null
    val on = dl.obj("conf")?.str("DLNA_ENABLED") == "1"
    val st = dl.obj("status")
    val live = dl.str("service") == "active" && st != null
    if (!dl.optBoolean("installed")) return St(Pal.bad, "Non installé")
    if (!on) return St(Pal.faint, "Désactivé")
    if (dl.str("service") == "failed") return St(Pal.bad, "En défaut")
    if (!live) return St(Pal.warn, "Démarrage…")
    val n = st!!.optJSONArray("clients")?.length() ?: 0
    return if (n > 0) St(Pal.ok, "$n lecteur${if (n > 1) "s" else ""} à l'écoute") else St(Pal.acc, "Prêt")
}

fun snapcastState(s: JSONObject): St? {
    val sc = s.obj("snapcast") ?: return null
    val on = sc.obj("conf")?.str("SNAPCAST_ENABLED") == "1"
    val st = sc.obj("status")
    val live = sc.str("service") == "active" && st != null
    if (!sc.optBoolean("installed")) return St(Pal.bad, "Non installé")
    if (!on) return St(Pal.faint, "Désactivé")
    if (sc.str("service") == "failed") return St(Pal.bad, "En défaut")
    if (!live) return St(Pal.warn, "Démarrage…")
    val ctl = st!!.obj("control")
    if (ctl != null && !ctl.optBoolean("ok", true)) return St(Pal.bad, "Serveur Snapcast injoignable")
    val cl = st.optJSONArray("clients")
    val n = (0 until (cl?.length() ?: 0)).count { cl!!.getJSONObject(it).optBoolean("connected") }
    return if (n > 0) St(Pal.ok, "$n lecteur${if (n > 1) "s" else ""} connecté${if (n > 1) "s" else ""}") else St(Pal.acc, "Prêt")
}

private fun stColor(state: String) = when (state) { "ok" -> Pal.ok; "warn" -> Pal.warn; "bad" -> Pal.bad; else -> Pal.faint }

/** Santé des flux (page 2.23 ou plus) : incidents de la dernière minute, flux par flux. */
fun healthState(s: JSONObject): St? {
    val h = s.obj("health") ?: return null
    val flows = h.optJSONArray("flows") ?: return null
    val all = (0 until flows.length()).map { flows.getJSONObject(it) }
    val bad = all.filter { it.str("state") != "ok" }
    val state = h.str("state")
    return St(stColor(state), when {
        state == "ok" -> "${all.size} flux ${if (all.size > 1) "sains" else "sain"}"
        else -> bad.joinToString(", ") { it.str("name") } + if (state == "bad") " en défaut" else " : alerte"
    })
}

/** Détail de la santé : une ligne par flux. */
fun healthLines(s: JSONObject): List<St> {
    val flows = s.obj("health")?.optJSONArray("flows") ?: return emptyList()
    return (0 until flows.length()).map { i ->
        val f = flows.getJSONObject(i)
        val iss = f.optJSONArray("issues")
        val txt = if (iss == null || iss.length() == 0) "aucun incident" else (0 until iss.length()).joinToString(" ; ") { iss.optString(it) }
        St(stColor(f.str("state")), "${f.str("name")} : $txt")
    }
}

/** Qualité de la connexion du Pi (page 2.23 ou plus) : liaison, signal Wi-Fi, ping vers la box. */
fun networkState(s: JSONObject): St? {
    val n = s.obj("network") ?: return null
    val link = when (n.str("link")) { "ethernet" -> "Ethernet"; "wifi" -> "Wi-Fi"; "ap" -> "Point d'accès"; else -> "Hors réseau" }
    val sig = if (n.str("link") == "wifi" && n.has("signal")) " ${n.optInt("signal")} %" else ""
    val p = n.obj("ping")
    val avg = p?.optDouble("avg_ms")?.takeIf { !it.isNaN() }
    val loss = p?.optInt("loss_pct") ?: 0
    return St(stColor(n.str("state")), link + sig + (avg?.let { " · ${String.format(java.util.Locale.FRANCE, "%.0f", it)} ms" } ?: "") +
        if (loss > 0) " · $loss % perdus" else "")
}

fun tempColor(t: Double) = when {
    t >= 80 -> Pal.bad
    t >= 70 -> Pal.orange
    t >= 60 -> Pal.warn
    else -> Pal.ok
}

/** Bits de vcgencmd get_throttled. */
fun throttledText(v: Int): St? {
    if (v == 0) return null
    val now = buildList {
        if (v and 0x1 != 0) add("sous-tension")
        if (v and 0x2 != 0) add("fréquence limitée")
        if (v and 0x4 != 0) add("bridé")
        if (v and 0x8 != 0) add("limite thermique")
    }
    return if (now.isNotEmpty()) St(Pal.bad, "En cours : " + now.joinToString(", "))
    else St(Pal.warn, "Sous-tension ou bridage survenu depuis le démarrage")
}
