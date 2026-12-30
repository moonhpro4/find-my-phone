package com.findmyphone.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

/** Keeps the microphone open in the background, watches for the wake words, and rings. */
class ListenService : Service() {
    private lateinit var store: Store
    private var worker: Thread? = null
    @Volatile private var alive = false
    @Volatile private var words: List<WakeWord> = emptyList()
    @Volatile private var sensitivity = Sensitivity.NORMAL
    private var wake: PowerManager.WakeLock? = null
    private var player: MediaPlayer? = null
    private var oldVolume = -1
    private val main = Handler(Looper.getMainLooper())
    private val giveUp = Runnable { stopRing() }

    override fun onBind(i: Intent?) = null
    override fun onCreate() { super.onCreate(); store = Store(this); channels(this) }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            STOP -> { stopSelf(); return START_NOT_STICKY }
            FOUND -> { if (alive) stopRing() else stopSelf(); return START_STICKY }
        }
        // Android restarted us by itself: it won't give the mic back until the app is opened.
        if (i == null || !canListen(this)) { askToResume(this); stopSelf(); return START_NOT_STICKY }
        try {
            ServiceCompat.startForeground(this, 1, listeningNote(), if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } catch (e: Exception) {
            Log.w("FindMyPhone", "Not allowed to start", e); askToResume(this); stopSelf(); return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).cancel(3)
        words = store.words(); sensitivity = store.sensitivity
        if (!alive) {
            alive = true
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "findmyphone:listen").apply { acquire() }
            worker = thread(name = "listen") { loop() }
        }
        if (i.action == TEST) startRing()
        return START_STICKY
    }

    private fun idle() = Live.paused.value || Live.ringing.value || words.isEmpty()

    private fun loop() {
        while (alive) {
            if (idle()) { Live.listening.value = false; Thread.sleep(150); continue }
            var mic: Mic? = null; var seg: Segmenter? = null
            try {
                words.map { it.lang }.distinct().forEach { Speech.load(this, it) }
                seg = Segmenter(this); mic = Mic()
                Live.listening.value = true
                while (alive && !idle()) for (audio in seg.feed(mic.read())) if (!idle() && check(audio)) { main.post { startRing() }; Thread.sleep(400); break }
            } catch (e: Exception) {
                Log.w("FindMyPhone", "Microphone interrupted, retrying", e)
                if (alive) Thread.sleep(2000)
            } finally { mic?.close(); seg?.close(); Live.listening.value = false }
        }
    }

    private fun check(audio: FloatArray): Boolean {
        val sound = Voice.features(audio); if (sound.isEmpty()) return false
        for ((lang, list) in words.groupBy { it.lang }) {
            val said = Speech.transcribe(this, lang, audio)
            val heard = Words.normalize(said)
            if (heard.isNotEmpty()) Live.lastHeard.value = said
            if (list.any { Matcher.matches(it, heard, sound, sensitivity) }) return true
        }
        return false
    }

    private fun startRing() {
        if (Live.ringing.value || !alive) return
        Live.ringing.value = true
        val am = getSystemService(AudioManager::class.java)
        runCatching {
            oldVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        // A lost phone must be heard from the phone, not from connected headphones.
        val speaker = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        player = play(store.uri(store.sound), speaker) ?: play(store.fallback, speaker)
        vibrator().vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400), 0),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        main.postDelayed(giveUp, 5 * 60_000)

        val open = Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val found = PendingIntent.getService(this, 2, Intent(this, ListenService::class.java).setAction(FOUND), PendingIntent.FLAG_IMMUTABLE)
        getSystemService(NotificationManager::class.java).notify(2, NotificationCompat.Builder(this, "ring")
            .setSmallIcon(R.drawable.ic_stat_phone).setColor(getColor(R.color.clay))
            .setContentTitle(getString(R.string.ringing)).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true).setContentIntent(pi).setFullScreenIntent(pi, true)
            .addAction(0, getString(R.string.found), found).build())
        // Unlocked phone: the "appear on top" permission lets us open straight away.
        if (Settings.canDrawOverlays(this)) runCatching { startActivity(open) }
    }

    private fun play(uri: android.net.Uri?, speaker: AudioDeviceInfo?): MediaPlayer? {
        if (uri == null) return null
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            p.setDataSource(this, uri); p.isLooping = true
            if (Build.VERSION.SDK_INT >= 28 && speaker != null) p.preferredDevice = speaker
            p.prepare(); p.start(); p
        } catch (e: Exception) { Log.w("FindMyPhone", "Can't play $uri", e); p.release(); null }
    }

    private fun stopRing() {
        main.removeCallbacks(giveUp)
        player?.let { runCatching { it.stop() }; it.release() }; player = null
        vibrator().cancel()
        if (oldVolume >= 0) { runCatching { getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0) }; oldVolume = -1 }
        getSystemService(NotificationManager::class.java).cancel(2)
        Live.ringing.value = false
    }

    @Suppress("DEPRECATION")
    private fun vibrator() = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    override fun onDestroy() {
        alive = false; stopRing(); wake?.let { if (it.isHeld) it.release() }
        Live.listening.value = false
        super.onDestroy()
    }

    private fun listeningNote() = NotificationCompat.Builder(this, "listen").setSmallIcon(R.drawable.ic_stat_phone).setColor(getColor(R.color.clay))
        .setContentTitle(getString(R.string.note_title)).setContentText(getString(R.string.note_text)).setOngoing(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setContentIntent(openApp(this)).build()

    companion object {
        const val STOP = "stop"; const val FOUND = "found"; const val TEST = "test"

        fun canListen(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        /** Call only while a screen of the app is visible. Also applies changed words and settings. */
        fun start(c: Context, action: String? = null) { if (canListen(c)) runCatching { ContextCompat.startForegroundService(c, Intent(c, ListenService::class.java).setAction(action)) } }
        fun stop(c: Context) { c.stopService(Intent(c, ListenService::class.java)) }
        fun found(c: Context) { runCatching { c.startService(Intent(c, ListenService::class.java).setAction(FOUND)) } }

        private fun openApp(c: Context) = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)

        fun channels(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("listen", c.getString(R.string.ch_listen), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel("ring", c.getString(R.string.ch_ring), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
            nm.createNotificationChannel(NotificationChannel("resume", c.getString(R.string.ch_resume), NotificationManager.IMPORTANCE_HIGH))
        }
        fun askToResume(c: Context) {
            channels(c)
            runCatching { c.getSystemService(NotificationManager::class.java).notify(3, NotificationCompat.Builder(c, "resume")
                .setSmallIcon(R.drawable.ic_stat_phone).setColor(c.getColor(R.color.clay)).setAutoCancel(true)
                .setContentTitle(c.getString(R.string.resume_title)).setContentText(c.getString(R.string.resume_text)).setContentIntent(openApp(c)).build()) }
        }
    }
}

/** Android never lets an app turn on the mic by itself after a restart, so ask for one tap. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Store(c).enabled) ListenService.askToResume(c)
    }
}
