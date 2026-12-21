package fr.audiopitx.companion.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Un émetteur AudioPiTx : adresse (IP ou nom, port facultatif) et mot de passe de la page web s'il y en a un. */
data class Server(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val host: String,
    val password: String = "",
) {
    val baseUrl: String get() = "http://" + host.trim().removePrefix("http://").trimEnd('/')
    fun label(hostname: String? = null) = name.ifBlank { hostname?.takeIf { it.isNotBlank() } ?: host }
}

/** Liste des serveurs, conservée dans les préférences de l'appli. */
class ServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("servers", Context.MODE_PRIVATE)

    fun load(): List<Server> = runCatching {
        val a = JSONArray(prefs.getString("list", "[]"))
        List(a.length()) { i ->
            val o = a.getJSONObject(i)
            Server(o.getString("id"), o.optString("name"), o.getString("host"), o.optString("password"))
        }
    }.getOrDefault(emptyList())

    fun save(list: List<Server>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("host", it.host).put("password", it.password)) }
        prefs.edit().putString("list", a.toString()).apply()
    }
}
