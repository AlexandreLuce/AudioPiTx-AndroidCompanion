package fr.audiopitx.companion.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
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
import kotlin.math.floor

data class ListenState(
    val active: Boolean = false,
    val rate: Int = 0,
    val bits: Int = 0,
    val channels: Int = 0,
    val lastAudioMs: Long = 0,
    val underruns: Int = 0,
    val drops: Int = 0,
    val delayMs: Int = 0,
    val halfRate: Boolean = false,
    val error: String? = null,
) {
    val receiving get() = active && rate > 0 && System.currentTimeMillis() - lastAudioMs < 1500
}

/**
 * Écoute du flux de l'émetteur : /api/listen renvoie les paquets VBAN bruts mis bout à bout (comme pour
 * la page web). Ils sont décodés en virgule flottante (24 bits conservés) et versés dans une mémoire tampon.
 * Un fil de lecture dédié en tire le son à la fréquence d'origine (96 kHz compris) pour AudioTrack :
 * - le retard visé part de TARGET s et grandit après chaque coupure (réseau irrégulier), puis redescend
 *   après une minute sans coupure ;
 * - un rééchantillonnage très fin (± 0,5 %, inaudible) garde le retard constant malgré l'écart d'horloge entre
 *   le Pi et le téléphone et les rafales du Wi-Fi, sans jeter de son ;
 * - une coupure (tampon vide) ou un saut (trop d'avance après une rafale) passe par un fondu de 5 ms : pas de clic.
 * Un téléphone qui refuse une piste à 88,2 / 96 kHz est servi à mi-fréquence (moyenne de deux trames).
 */
class VbanPlayer {
    private val _state = MutableStateFlow(ListenState())
    val state: StateFlow<ListenState> = _state

    @Volatile private var call: Call? = null
    private var job: Job? = null
    private var out: Output? = null
    private var tmp = FloatArray(0)

    @Volatile var volume: Float = 0.8f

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
                out?.close()
                out = null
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
        var o = out
        if (o == null || rate != st.rate || nc != st.channels || bps * 8 != st.bits) {
            o?.close()
            o = Output(rate).also { out = it }
            _state.update { it.copy(rate = rate, channels = nc, bits = bps * 8) }
        }
        if (tmp.size < ns * 2) tmp = FloatArray(ns * 2)
        var p = off
        for (i in 0 until ns) {
            if (bps == 3) {
                tmp[2 * i] = s24(a, p) / 8388608f
                tmp[2 * i + 1] = if (nc > 1) s24(a, p + 3) / 8388608f else tmp[2 * i]
            } else {
                tmp[2 * i] = s16(a, p) / 32768f
                tmp[2 * i + 1] = if (nc > 1) s16(a, p + 2) / 32768f else tmp[2 * i]
            }
            p += nc * bps
        }
        o.push(tmp, ns)
        _state.update { it.copy(lastAudioMs = System.currentTimeMillis()) }
    }

    /** Mémoire tampon circulaire de trames stéréo, partagée entre la réception et le fil de lecture. */
    private class Ring(private val cap: Int) {
        private val b = FloatArray(cap * 2)
        private var r = 0
        private var n = 0

        @Synchronized fun size() = n

        /** Faux si la mémoire débordait : les trames les plus anciennes sont perdues. */
        @Synchronized fun push(src: FloatArray, frames: Int): Boolean {
            var s = 0
            var f = frames
            if (f > cap) { s = f - cap; f = cap }
            val over = n + f - cap
            if (over > 0) { r = (r + over) % cap; n -= over }
            var w = (r + n) % cap
            var done = 0
            while (done < f) {
                val k = minOf(f - done, cap - w)
                System.arraycopy(src, 2 * (s + done), b, 2 * w, 2 * k)
                done += k
                w = (w + k) % cap
            }
            n += f
            return over <= 0
        }

        @Synchronized fun pop(dst: FloatArray, at: Int, max: Int): Int {
            val f = minOf(max, n)
            var done = 0
            while (done < f) {
                val k = minOf(f - done, cap - r)
                System.arraycopy(b, 2 * r, dst, 2 * (at + done), 2 * k)
                done += k
                r = (r + k) % cap
            }
            n -= f
            return f
        }

        @Synchronized fun drop(k: Int) {
            val d = minOf(k, n)
            r = (r + d) % cap
            n -= d
        }
    }

    /** Une lecture à une fréquence donnée : piste AudioTrack et fil de lecture qui l'alimente. */
    private inner class Output(private val rate: Int) {
        private val ring = Ring(rate * 3)
        @Volatile private var running = true
        @Volatile private var overflows = 0
        private val thread = Thread({
            runCatching { loop() }.onFailure { e ->
                if (running) _state.update { it.copy(error = "Lecture impossible : " + (e.message ?: e.javaClass.simpleName)) }
            }
        }, "AudioPiTx-ecoute").apply { start() }

        fun push(f: FloatArray, n: Int) {
            if (!ring.push(f, n)) overflows++
        }

        fun close() {
            running = false
            thread.interrupt()
            runCatching { thread.join(1000) }
        }

        private fun loop() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var factor = 1
            var track = newTrack(rate)
            if (track == null && rate > 48000) { factor = 2; track = newTrack(rate / 2) }
            if (track == null) throw IllegalStateException("piste audio refusée par le téléphone")
            try {
                val fallback = play(track, factor)
                if (fallback != null) {                           // piste pleine fréquence bloquée : mi-fréquence
                    track.runCatching { pause(); flush(); release() }
                    track = fallback
                    play(fallback, 2)
                }
            } finally {
                track.runCatching { pause(); flush(); release() }
            }
        }

        /** Alimente la piste jusqu'à l'arrêt. Renvoie une piste à mi-fréquence si celle-ci ne consomme rien. */
        private fun play(track: AudioTrack, factor: Int): AudioTrack? {
            val outRate = rate / factor
            _state.update { it.copy(halfRate = factor == 2) }
            val chunk = maxOf(64, outRate / 200)                  // 5 ms par tour
            val outBuf = FloatArray(chunk * 2)
            val loc = FloatArray(outRate * 2)                     // jusqu'à 1 s de son devant le lecteur
            val raw = FloatArray(4096 * 2)
            var locN = 1                                          // loc[0] : trame d'historique (silence)
            var pos = 1.0
            var odd = false                                       // mi-fréquence : trame en attente de sa paire
            var oddL = 0f
            var oddR = 0f
            var target = TARGET
            var lastTrouble = System.currentTimeMillis()
            var fillAvg = -1.0
            var g = 0f                                            // gain du fondu, et sa cible
            var gT = 0f
            val step = 1f / chunk
            var rebuffer = true                                   // silence en attendant le retard visé
            var started = false
            var playSince = 0L
            var skip = 0
            var written = 0L
            var underruns = 0
            var drops = 0
            var lastPub = 0L
            var lastHead = -1L
            var stuckSince = System.currentTimeMillis()

            while (running) {
                // 1. Son reçu : de la mémoire partagée vers la mémoire locale (moyenne de 2 trames à mi-fréquence)
                val k0 = floor(pos).toInt() - 1
                if (k0 > 0) {
                    System.arraycopy(loc, 2 * k0, loc, 0, 2 * (locN - k0))
                    locN -= k0
                    pos -= k0
                }
                while (locN < loc.size / 2) {
                    val got = ring.pop(raw, 0, minOf(raw.size / 2, (loc.size / 2 - locN) * factor))
                    if (got == 0) break
                    if (factor == 1) {
                        System.arraycopy(raw, 0, loc, 2 * locN, 2 * got)
                        locN += got
                    } else for (i in 0 until got) {
                        if (!odd) { oddL = raw[2 * i]; oddR = raw[2 * i + 1]; odd = true }
                        else {
                            loc[2 * locN] = (oddL + raw[2 * i]) * 0.5f
                            loc[2 * locN + 1] = (oddR + raw[2 * i + 1]) * 0.5f
                            locN++
                            odd = false
                        }
                    }
                }

                // 2. Avance : son disponible + son confié à la piste et pas encore joué
                val now = System.currentTimeMillis()
                val head = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                val pending = ((written - head) and 0xFFFFFFFFL).toDouble()
                val avail = locN - 2 - pos
                val queued = avail + ring.size() / factor
                val fill = queued + pending
                val tgt = target * outRate
                fillAvg = if (fillAvg < 0) fill else fillAvg + 0.005 * (fill - fillAvg)   // moyenne sur ≈ 1 s

                // 3. Coupure (tampon vide), saut (trop d'avance), avec fondus
                fun underrun() {
                    rebuffer = true
                    g = 0f; gT = 0f; skip = 0
                    if (started) {                                // la première attente n'est pas une coupure
                        underruns++
                        target = minOf(MAX_TARGET, target * 1.5)
                        lastTrouble = now
                    }
                }
                if (rebuffer) {
                    if (queued >= tgt) {
                        rebuffer = false
                        started = true
                        playSince = now
                        gT = 1f
                        fillAvg = fill
                    }
                } else if (avail < chunk * (1 + MAX_RATIO) + 3) {
                    underrun()                                    // plus de quoi faire ce tour : coupure franche
                } else if (g == 0f && gT == 0f) {                 // fondu de sortie terminé
                    if (skip > 0) {
                        val fromLoc = minOf(skip, maxOf(0, (avail - chunk * 2).toInt()))
                        pos += fromLoc
                        ring.drop((skip - fromLoc) * factor)
                        drops++
                        skip = 0
                        fillAvg = -1.0
                        gT = 1f
                    } else underrun()
                } else if (gT > 0f && avail < chunk * 3) {
                    gT = 0f                                       // presque à sec : fondu de sortie pendant ce tour
                } else if (skip == 0 && gT > 0f && fill - tgt > excess(now - playSince, target) * outRate) {
                    skip = (fill - tgt).toInt()                   // rafale : trop d'avance, saut après un fondu
                    gT = 0f
                }

                // 4. Rééchantillonnage d'Hermite, vitesse ± 0,5 % selon l'écart au retard visé
                val err = if (fillAvg < 0) 0.0 else (fillAvg - tgt) / outRate
                val ratio = 1.0 + (err * 0.1).coerceIn(-MAX_RATIO, MAX_RATIO)
                val vol = volume * volume
                if (rebuffer) outBuf.fill(0f)
                else for (j in 0 until chunk) {
                    val i = pos.toInt()
                    val t = (pos - i).toFloat()
                    val b = 2 * i
                    if (g != gT) g = if (g < gT) minOf(gT, g + step) else maxOf(gT, g - step)
                    val k = g * vol
                    outBuf[2 * j] = herm(loc[b - 2], loc[b], loc[b + 2], loc[b + 4], t) * k
                    outBuf[2 * j + 1] = herm(loc[b - 1], loc[b + 1], loc[b + 3], loc[b + 5], t) * k
                    pos += ratio
                }

                // 5. Écriture : la piste rythme la boucle. Une piste qui ne consomme rien passe à mi-fréquence
                var off = 0
                while (running && off < outBuf.size) {
                    val n = track.write(outBuf, off, outBuf.size - off, AudioTrack.WRITE_NON_BLOCKING)
                    if (n < 0) throw IllegalStateException("piste audio en erreur ($n)")
                    off += n
                    written += n / 2
                    val h = track.playbackHeadPosition.toLong()
                    val t = System.currentTimeMillis()
                    if (h != lastHead) { lastHead = h; stuckSince = t }
                    if (n == 0) {
                        if (t - stuckSince > 1500) {
                            if (factor == 1 && rate > 48000) return newTrack(rate / 2)
                            throw IllegalStateException("la piste audio ne démarre pas")
                        }
                        try { Thread.sleep(2) } catch (_: InterruptedException) { return null }
                    }
                }

                // 6. Une minute sans coupure : le retard visé redescend ; état publié 4 fois par seconde
                if (now - lastTrouble > 60_000 && target > TARGET) {
                    target = maxOf(TARGET, target * 0.8)
                    lastTrouble = now
                }
                if (now - lastPub > 250) {
                    lastPub = now
                    val d = drops + overflows
                    val ms = (fillAvg.coerceAtLeast(0.0) * 1000 / outRate).toInt()
                    _state.update { it.copy(underruns = underruns, drops = d, delayMs = ms) }
                }
            }
            return null
        }
    }

    private fun newTrack(rate: Int): AudioTrack? = runCatching {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        if (min <= 0) return null
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            // Petite piste (≈ 40 ms) : le retard se règle dans la mémoire tampon de l'appli, pas ici
            .setBufferSizeInBytes(maxOf(min, rate / 25 * 2 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { it.play() }
    }.getOrNull()

    private fun s16(a: ByteArray, o: Int) = ((a[o].toInt() and 0xFF) or (a[o + 1].toInt() shl 8)).toShort().toInt()
    private fun s24(a: ByteArray, o: Int) =
        ((a[o].toInt() and 0xFF) or ((a[o + 1].toInt() and 0xFF) shl 8) or (a[o + 2].toInt() shl 16))

    companion object {
        private const val HEADER = 28
        private const val TARGET = 0.15          // s de son d'avance au départ (retard ajouté par le téléphone)
        private const val MAX_TARGET = 0.8       // s d'avance au plus, après des coupures répétées
        private const val SKIP_EXCESS = 0.25     // s d'avance en trop (en plus du retard visé) avant un saut
        private const val MAX_RATIO = 0.005      // écart de vitesse maximal du rééchantillonnage
        private val SAMPLE_RATES = intArrayOf(6000, 12000, 24000, 48000, 96000, 192000, 384000, 8000, 16000, 32000,
            64000, 128000, 256000, 512000, 11025, 22050, 44100, 88200, 176400, 352800, 705600)

        /** Avance en trop tolérée avant un saut : faible juste après le départ (la rafale de connexion se résorbe
         *  d'un coup plutôt qu'en 40 s de lecture accélérée), puis large (le rééchantillonnage s'en charge). */
        private fun excess(playingMs: Long, target: Double) = if (playingMs < 5000) 0.06 else SKIP_EXCESS + target

        /** Interpolation d'Hermite (Catmull-Rom) entre y1 et y2. */
        private fun herm(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
            val c1 = 0.5f * (y2 - y0)
            val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
            val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
            return ((c3 * t + c2) * t + c1) * t + y1
        }
    }
}
