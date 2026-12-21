package fr.audiopitx.companion.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import fr.audiopitx.companion.data.ApiException
import fr.audiopitx.companion.data.PiApi
import fr.audiopitx.companion.data.readable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import kotlin.coroutines.coroutineContext

data class ListenState(
    val active: Boolean = false,
    val rate: Int = 0,
    val bits: Int = 0,
    val channels: Int = 0,
    val lastAudioMs: Long = 0,
    val underruns: Int = 0,
    val drops: Int = 0,
    val error: String? = null,
) {
    val receiving get() = active && rate > 0 && System.currentTimeMillis() - lastAudioMs < 1500
}

/**
 * Écoute du flux de l'émetteur : /api/listen renvoie les paquets VBAN bruts mis bout à bout (comme pour
 * la page web). Ils sont décodés ici et joués par AudioTrack en virgule flottante (24 bits conservés).
 * Retard visé : TARGET s de son d'avance, agrandi après chaque coupure (comme la page web). Le tampon utile vaut
 * le double : la moitié libre absorbe les rafales du réseau (Wi-Fi). Un paquet qui n'y entre plus est perdu, ce qui
 * rattrape aussi la dérive d'horloge Pi/téléphone.
 */
class VbanPlayer {
    private val _state = MutableStateFlow(ListenState())
    val state: StateFlow<ListenState> = _state

    @Volatile private var call: Call? = null
    private var job: Job? = null
    private var track: AudioTrack? = null
    private var factor = 1
    private var target = TARGET
    private var lastUnderruns = 0
    private var headroom = false
    private var accL = 0f
    private var accR = 0f
    private var accN = 0
    private var buf = FloatArray(0)

    var volume: Float = 0.8f
        set(v) {
            field = v
            track?.setVolume(v * v)
        }

    fun start(scope: CoroutineScope, api: PiApi) {
        stop()
        _state.value = ListenState(active = true)
        job = scope.launch(Dispatchers.IO) {
            val c = api.listenCall().also { call = it }
            try {
                c.execute().use { r ->
                    if (!r.isSuccessful) throw ApiException(if (r.code == 401) "Mot de passe incorrect" else "HTTP ${r.code}")
                    pump(r.body!!.source())
                }
            } catch (e: Exception) {
                if (isActive && !c.isCanceled()) _state.update { it.copy(error = "Écoute interrompue : " + e.readable()) }
            } finally {
                release()
                _state.update { it.copy(active = false) }
            }
        }
    }

    fun stop() {
        call?.cancel()
        call = null
        job?.cancel()
        job = null
    }

    private suspend fun pump(src: okio.BufferedSource) {
        val a = ByteArray(1 shl 16)
        var len = 0
        while (coroutineContext.isActive) {
            val n = src.read(a, len, a.size - len)
            if (n < 0) throw ApiException("Flux terminé par le Pi")
            len += n
            var o = 0
            while (len - o >= HEADER) {
                if (a[o] != 'V'.code.toByte() || a[o + 1] != 'B'.code.toByte() || a[o + 2] != 'A'.code.toByte() || a[o + 3] != 'N'.code.toByte()) {
                    o++                                           // resynchronisation
                    continue
                }
                val sr = a[o + 4].toInt() and 0xFF
                val ns = (a[o + 5].toInt() and 0xFF) + 1
                val nc = (a[o + 6].toInt() and 0xFF) + 1
                val bps = when (a[o + 7].toInt() and 7) { 1 -> 2; 2 -> 3; else -> 0 }
                if (sr and 0xE0 != 0 || bps == 0 || (sr and 0x1F) >= SAMPLE_RATES.size) {
                    o += HEADER                                   // paquet de service (maintien de connexion)
                    continue
                }
                val plen = HEADER + ns * nc * bps
                if (len - o < plen) break
                audio(a, o + HEADER, ns, nc, bps, SAMPLE_RATES[sr and 0x1F])
                o += plen
            }
            System.arraycopy(a, o, a, 0, len - o)
            len -= o
        }
    }

    private fun audio(a: ByteArray, off: Int, ns: Int, nc: Int, bps: Int, rate: Int) {
        val st = _state.value
        var t = track
        if (t == null || rate != st.rate || nc != st.channels || bps * 8 != st.bits) {
            release()
            // 88,2 et 96 kHz : joués à la moitié (moyenne de deux échantillons). Suffisant pour une écoute de
            // contrôle, et certains téléphones (et l'émulateur) ne consomment pas une piste à 96 kHz.
            factor = if (rate > 48000) 2 else 1
            t = newTrack(rate / factor).also { track = it }
            accN = 0
            _state.update { it.copy(rate = rate, channels = nc, bits = bps * 8) }
        }
        if (buf.size < ns * 2) buf = FloatArray(ns * 2)
        var o = off
        var k = 0
        for (i in 0 until ns) {
            val l: Float
            val r: Float
            if (bps == 3) {
                l = s24(a, o) / 8388608f
                r = if (nc > 1) s24(a, o + 3) / 8388608f else l
            } else {
                l = s16(a, o) / 32768f
                r = if (nc > 1) s16(a, o + 2) / 32768f else l
            }
            o += nc * bps
            accL += l; accR += r
            if (++accN == factor) {                       // le reste passe au paquet suivant
                buf[2 * k] = accL / factor
                buf[2 * k + 1] = accR / factor
                k++
                accL = 0f; accR = 0f; accN = 0
            }
        }
        val n = t.write(buf, 0, k * 2, AudioTrack.WRITE_NON_BLOCKING)
        if (n < k * 2) _state.update { it.copy(drops = it.drops + 1) }   // tampon plein : le reste est perdu
        // Lecture commencée (tampon rempli à TARGET) : la taille utile double, la moitié libre absorbe les rafales
        if (!headroom && t.playbackHeadPosition > 0) {
            headroom = true
            t.bufferSizeInFrames = (t.sampleRate * target * 2).toInt()
        }
        // Coupure (réseau irrégulier, Wi-Fi en économie d'énergie) : retard visé agrandi de moitié
        val u = t.underrunCount
        if (u > lastUnderruns && target < MAX_TARGET) {
            target = minOf(MAX_TARGET, target * 1.5)
            t.bufferSizeInFrames = (t.sampleRate * target * 2).toInt()
        }
        lastUnderruns = u
        _state.update { it.copy(lastAudioMs = System.currentTimeMillis(), underruns = t.underrunCount) }
    }

    private fun newTrack(rate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(min, (rate * MAX_TARGET * 2).toInt() * 2 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also {
                // AudioFlinger ne lit une piste qui démarre qu'une fois ce tampon plein : mise en mémoire de TARGET s
                target = TARGET
                lastUnderruns = 0
                headroom = false
                it.bufferSizeInFrames = maxOf(min / 8, (rate * target).toInt())
                it.setVolume(volume * volume)
                it.play()
            }
    }

    private fun release() {
        track?.runCatching { pause(); flush(); release() }
        track = null
    }

    private fun s16(a: ByteArray, o: Int) = ((a[o].toInt() and 0xFF) or (a[o + 1].toInt() shl 8)).toShort().toInt()
    private fun s24(a: ByteArray, o: Int) =
        ((a[o].toInt() and 0xFF) or ((a[o + 1].toInt() and 0xFF) shl 8) or (a[o + 2].toInt() shl 16))

    companion object {
        private const val HEADER = 28
        private const val TARGET = 0.15          // s de tampon au départ (retard ajouté par le téléphone)
        private const val MAX_TARGET = 0.8       // s de tampon au plus, après des coupures répétées
        private val SAMPLE_RATES = intArrayOf(6000, 12000, 24000, 48000, 96000, 192000, 384000, 8000, 16000, 32000,
            64000, 128000, 256000, 512000, 11025, 22050, 44100, 88200, 176400, 352800, 705600)
    }
}
