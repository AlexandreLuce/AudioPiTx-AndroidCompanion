package fr.audiopitx.companion.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.app.NotificationCompat.MediaStyle
import fr.audiopitx.companion.R

/**
 * Service de premier plan pendant l'écoute : l'appli peut être réduite ou l'écran éteint sans que le système
 * gèle la lecture. Il garde le Wi-Fi en mode faible latence (sinon l'économie d'énergie du Wi-Fi livre les
 * paquets par rafales et l'écoute coupe) et le processeur éveillé, et affiche une notification avec « Arrêter ».
 * Une session multimédia accompagne la notification : le lecteur apparaît sur l'écran verrouillé (une notification
 * discrète y est masquée) et la touche pause du casque arrête l'écoute.
 * Le lecteur lui-même reste dans le ServerViewModel : ce service ne fait que le maintenir en vie.
 */
class ListenService : Service() {
    private var wifi: WifiManager.WifiLock? = null
    private var wake: PowerManager.WakeLock? = null
    private var session: MediaSessionCompat? = null
    // Vignette du lecteur (écran verrouillé, volet) : l'icône de l'appli, sinon un carré vide
    private val art by lazy { ContextCompat.getDrawable(this, R.mipmap.ic_launcher)!!.toBitmap(256, 256) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListening()
            return START_NOT_STICKY
        }
        val title = intent?.getStringExtra(EXTRA_TITLE) ?: "AudioPiTx"
        val text = intent?.getStringExtra(EXTRA_TEXT)
        val s = session ?: MediaSessionCompat(this, "AudioPiTx").also { session = it }
        s.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, text)
            .putBitmap(MediaMetadataCompat.METADATA_KEY_ART, art).build())
        s.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP)
            .setState(PlaybackStateCompat.STATE_PLAYING, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f).build())
        s.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPause() = stopListening()      // flux en direct : pas de pause, l'écoute s'arrête
            override fun onStop() = stopListening()
        })
        s.isActive = true
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notification(title, text, s), type)
        if (wifi == null) wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
            .createWifiLock(
                if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AudioPiTx:ecoute")
            .apply { setReferenceCounted(false); acquire() }
        if (wake == null) wake = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudioPiTx:ecoute")
            .apply { setReferenceCounted(false); acquire() }
        return START_NOT_STICKY                   // tué par le système : pas de relance, le lecteur est perdu
    }

    private fun stopListening() {
        current?.stop()                           // le lecteur s'arrête, le ServerViewModel appelle stop() ci-dessous
        current = null
        stopSelf()
    }

    override fun onDestroy() {
        session?.run { isActive = false; release() }
        session = null
        wifi?.runCatching { release() }
        wake?.runCatching { release() }
        wifi = null
        wake = null
        super.onDestroy()
    }

    private fun notification(title: String, text: String?, s: MediaSessionCompat): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Écoute", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Écoute d'un émetteur en cours"; setShowBadge(false) })
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        // Même intention que le lanceur : la tâche existante revient au premier plan, sans nouvelle activité
        val open = PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, ListenService::class.java).setAction(ACTION_STOP), flags)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_listen)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .addAction(R.drawable.ic_stop, "Arrêter", stop)
            .setStyle(MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(0))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL = "ecoute"
        private const val NOTIF_ID = 1
        private const val ACTION_STOP = "fr.audiopitx.companion.STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        @Volatile private var current: VbanPlayer? = null

        fun start(ctx: Context, player: VbanPlayer, title: String, text: String) {
            current = player
            ContextCompat.startForegroundService(ctx, Intent(ctx, ListenService::class.java)
                .putExtra(EXTRA_TITLE, title).putExtra(EXTRA_TEXT, text))
        }

        /** N'arrête le service que s'il tient encore ce lecteur (une autre écoute a pu prendre la place). */
        fun stop(ctx: Context, player: VbanPlayer) {
            if (current !== player && current != null) return
            current = null
            ctx.stopService(Intent(ctx, ListenService::class.java))
        }
    }
}
