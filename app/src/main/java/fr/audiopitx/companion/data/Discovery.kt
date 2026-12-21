package fr.audiopitx.companion.data

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.util.concurrent.TimeUnit

data class Found(val host: String, val hostname: String?, val model: String?, val locked: Boolean)

/**
 * Recherche des émetteurs sur le sous-réseau du téléphone (/24) : chaque adresse est interrogée sur
 * /api/config (réponse légère, sans commande lancée sur le Pi). Un Pi protégé par mot de passe répond
 * 401 avec le domaine « AudioPiTx ».
 */
object Discovery {
    private val probe = PiApi.http.newBuilder()
        // Un Pi en Wi-Fi (économie d'énergie, résolution ARP) met parfois plus d'une seconde à répondre au premier contact
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    fun localPrefix(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        val addr = lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?: return null
        return addr.hostAddress!!.substringBeforeLast('.') + "."
    }

    suspend fun scan(prefix: String, onProgress: (Int) -> Unit, onFound: (Found) -> Unit) = coroutineScope {
        val sem = Semaphore(96)
        var done = 0
        for (i in 1..254) launch(Dispatchers.IO) {
            sem.withPermit { probeHost(prefix + i)?.let { withContext(Dispatchers.Main) { onFound(it) } } }
            withContext(Dispatchers.Main) { onProgress(++done) }
        }
    }

    private fun probeHost(ip: String): Found? = runCatching {
        probe.newCall(Request.Builder().url("http://$ip/api/config").build()).execute().use { r ->
            when {
                r.code == 401 && r.header("WWW-Authenticate").orEmpty().contains("AudioPiTx") ->
                    Found(ip, null, null, locked = true)
                r.isSuccessful && JSONObject(r.body!!.string()).has("VBAN_DEVICE") -> {
                    val host = runCatching {
                        PiApi.http.newCall(Request.Builder().url("http://$ip/api/status").build()).execute()
                            .use { JSONObject(it.body!!.string()).getJSONObject("host") }
                    }.getOrNull()
                    Found(ip, host?.optString("hostname"), host?.optString("model"), locked = false)
                }
                else -> null
            }
        }
    }.getOrNull()
}
