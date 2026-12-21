package fr.audiopitx.companion.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(message: String, val code: Int = 0) : IOException(message)

/** Message lisible pour une erreur réseau (les messages d'OkHttp sont en anglais et techniques). */
fun Throwable.readable(): String = when (this) {
    is ApiException -> message ?: "Erreur"
    is java.net.SocketTimeoutException -> "Pas de réponse (délai dépassé) : Pi éteint ou hors du réseau ?"
    is java.net.ConnectException -> "Connexion refusée ou impossible : Pi éteint ou hors du réseau ?"
    is java.net.NoRouteToHostException -> "Adresse inaccessible depuis ce réseau"
    is java.net.UnknownHostException -> "Nom inconnu sur ce réseau (essayez l'adresse IP)"
    is org.json.JSONException -> "Réponse inattendue : est-ce bien un émetteur AudioPiTx ?"
    is IOException -> if (message?.contains("Canceled", true) == true) "Annulé" else "Connexion interrompue"
    else -> message ?: toString()
}

/** Client de l'API HTTP d'un émetteur (web/audiopitx_web.py). */
class PiApi(val server: Server) {

    companion object {
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /** Flux continus : niveaux (au moins un message toutes les 5 s) et écoute (maintien chaque seconde). */
        val stream: OkHttpClient = http.newBuilder().readTimeout(12, TimeUnit.SECONDS).build()

        private val JSON = "application/json; charset=utf-8".toMediaType()
    }

    fun request(path: String): Request.Builder = Request.Builder().url(server.baseUrl + path).also {
        // Le Pi ne vérifie que le mot de passe ; le nom d'utilisateur est libre
        if (server.password.isNotEmpty()) it.header("Authorization", Credentials.basic("audiopitx", server.password))
    }

    private fun check(r: Response): Response {
        if (r.isSuccessful) return r
        val msg = when (r.code) {
            401 -> "Mot de passe requis ou incorrect"
            else -> runCatching { JSONObject(r.body!!.string()).optString("error") }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: "Erreur HTTP ${r.code}"
        }
        r.close()
        throw ApiException(msg, r.code)
    }

    suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) {
        http.newCall(request(path).build()).execute().let(::check).use { JSONObject(it.body!!.string()) }
    }

    /** POST JSON ; l'en-tête X-AudioPiTx est exigé par le Pi (protection contre les requêtes d'autres sites). */
    suspend fun post(path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val req = request(path).header("X-AudioPiTx", "1").post(body.toString().toRequestBody(JSON)).build()
        http.newCall(req).execute().let(::check).use { r ->
            val txt = r.body!!.string()
            if (txt.isBlank()) JSONObject() else JSONObject(txt)
        }
    }

    suspend fun post(path: String, vararg kv: Pair<String, Any?>) = post(path, JSONObject().apply { kv.forEach { (k, v) -> put(k, v) } })

    /** Niveaux en continu (Server-Sent Events, 20 par seconde) ; bands : l'émetteur calcule aussi le niveau
     *  de chaque bande des égaliseurs (page 2.14 ou plus, sans effet avant). */
    fun levels(bands: Boolean = false): Flow<JSONObject> = callbackFlow {
        val call = stream.newCall(request(if (bands) "/api/level?bands=1" else "/api/level").build())
        launch(Dispatchers.IO) {
            try {
                call.execute().let(::check).use { r ->
                    val src = r.body!!.source()
                    while (true) {
                        val line = src.readUtf8Line() ?: break
                        if (line.startsWith("data: ")) trySend(JSONObject(line.substring(6)))
                    }
                }
                close(ApiException("Flux des niveaux interrompu"))
            } catch (e: Exception) {
                close(e)
            }
        }
        awaitClose { call.cancel() }
    }

    /** Flux VBAN brut pour l'écoute (paquets mis bout à bout). */
    fun listenCall(): Call = stream.newCall(request("/api/listen").build())
}
