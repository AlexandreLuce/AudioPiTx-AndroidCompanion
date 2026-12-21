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
