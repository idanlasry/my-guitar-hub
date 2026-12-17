package app.boxbreathing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.ceil

/**
 * Runs a session in the background: keeps time, rings the chimes, answers the
 * headphone play/pause button, and keeps the widget and the app screen up to date.
 */
class BreathService : Service() {

    companion object {
        const val ACTION_TOGGLE = "app.boxbreathing.TOGGLE"
        const val ACTION_START = "app.boxbreathing.START"
        const val ACTION_STOP = "app.boxbreathing.STOP"

        private const val CHANNEL = "breathing"
        private const val NOTE_ID = 7
        private const val LEAD_MS = 3000L
        private const val NO_LIMIT_CAP_MS = 60 * 60 * 1000L

        @Volatile
        var state = BreathState()
            private set

        /** Called on the main thread whenever the state changes. */
        val listeners = CopyOnWriteArraySet<(BreathState) -> Unit>()

        fun intent(ctx: Context, action: String): Intent =
            Intent(ctx, BreathService::class.java).setAction(action)
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var session: MediaSession
    private var player: ChimePlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var noisyRegistered = false

    private var running = false
    private var finishing = false
    private var startAt = 0L
    private var readyStart = 0L
    private var durMs = LongArray(4)
    private var cycleMs = 1L
    private var totalRounds = 0
    private var maxRounds = 0
    private var lastKey = Long.MIN_VALUE
    private var lastSecond = -1

    private val audioAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val tick = object : Runnable {
        override fun run() {
            step()
            if (running && !finishing) handler.postDelayed(this, 100)
        }
    }

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) stopSession()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Breathing session", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                description = "Shows while a breathing session runs"
            }
        )
        session = MediaSession(this, "BoxBreathing").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (!running) startSession()
                }

                override fun onPause() = stopSession()
                override fun onStop() = stopSession()
            })
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "Box breathing")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "Breathe with the chime")
                    .build()
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must go to the foreground right away when started from the widget.
        goForeground(if (running) currentText() else "Get ready")
        when (intent?.action) {
            ACTION_STOP -> stopSession()
            ACTION_START -> if (!running) startSession()
            else -> if (running) stopSession() else startSession()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseAll()
        session.release()
        if (state.running) publish(BreathState(lastRounds = Prefs.lastRounds(this)))
        super.onDestroy()
    }

    // ---- session ----

    private fun startSession() {
        if (running) return
        running = true
        finishing = false

        val d = Prefs.durations(this)
        durMs = LongArray(4) { d[it] * 1000L }
        cycleMs = durMs.sum().coerceAtLeast(1000L)
        totalRounds = Prefs.rounds(d, Prefs.minutes(this))
        maxRounds = if (totalRounds > 0) totalRounds else ceil(NO_LIMIT_CAP_MS / cycleMs.toDouble()).toInt()
        lastKey = Long.MIN_VALUE
        lastSecond = -1
        readyStart = SystemClock.elapsedRealtime()
        startAt = readyStart + LEAD_MS

        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BoxBreathing:session").apply {
                setReferenceCounted(false)
                acquire(LEAD_MS + maxRounds * cycleMs + 60_000L)
            }

        player = ChimePlayer(Prefs.volume(this), Prefs.voice(this))
        requestFocus()
        registerNoisy()

        session.setPlaybackState(playback(PlaybackState.STATE_PLAYING))
        session.isActive = true

        try {
            goForeground("Get ready")
        } catch (_: Exception) {
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun step() {
        if (!running || finishing) return
        val now = SystemClock.elapsedRealtime()

        if (now < startAt) {
            val left = ((startAt - now + 999) / 1000).toInt()
            if (left != lastSecond) {
                lastSecond = left
                publish(
                    BreathState(
                        running = true, phase = BreathState.PHASE_READY, phaseStart = readyStart,
                        phaseMs = LEAD_MS, secondsLeft = left, round = 0, totalRounds = totalRounds,
                    )
                )
            }
            return
        }

        val t = now - startAt
        val roundIdx = (t / cycleMs).toInt()
        if (roundIdx >= maxRounds) {
            finish(maxRounds)
            return
        }
        var within = t % cycleMs
        var phase = 0
        while (phase < 3 && within >= durMs[phase]) {
            within -= durMs[phase]
            phase++
        }
        val key = roundIdx * 4L + phase
        val left = ((durMs[phase] - within + 999) / 1000).toInt()
        val changed = key != lastKey
        if (changed) {
            lastKey = key
            player?.ring(phase)
            updateNotification("${BreathState.LABELS[phase]} · ${roundText(roundIdx + 1)}")
        }
        if (changed || left != lastSecond) {
            lastSecond = left
            publish(
                BreathState(
                    running = true, phase = phase, phaseStart = now - within, phaseMs = durMs[phase],
                    secondsLeft = left, round = roundIdx + 1, totalRounds = totalRounds,
                )
            )
        }
    }

    /** Natural end: ring the closing chime, let it fade, then stop. */
    private fun finish(rounds: Int) {
        finishing = true
        handler.removeCallbacks(tick)
        Prefs.setLastRounds(this, rounds)
        player?.ring(Chimes.END_SOUND)
        publish(
            BreathState(
                running = true, phase = BreathState.PHASE_DONE,
                phaseStart = SystemClock.elapsedRealtime(), round = rounds,
                totalRounds = totalRounds, lastRounds = rounds,
            )
        )
        updateNotification("Well done · $rounds rounds")
        handler.postDelayed({ shutdown() }, Chimes.TAIL_MS)
    }

    /** Stopped by you (widget, app, notification, headphones). */
    private fun stopSession() {
        if (running && !finishing) {
            val t = SystemClock.elapsedRealtime() - startAt
            Prefs.setLastRounds(this, if (t > 0) (t / cycleMs).toInt() else 0)
        }
        shutdown()
    }

    private fun shutdown() {
        releaseAll()
        publish(BreathState(lastRounds = Prefs.lastRounds(this)))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseAll() {
        handler.removeCallbacksAndMessages(null)
        if (!running) return
        running = false
        finishing = false
        player?.close()
        player = null
        session.setPlaybackState(playback(PlaybackState.STATE_STOPPED))
        session.isActive = false
        abandonFocus()
        unregisterNoisy()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun publish(s: BreathState) {
        state = s
        for (l in listeners) l(s)
        BreathWidget.render(this, s)
    }

    private fun roundText(r: Int) = if (totalRounds > 0) "Round $r of $totalRounds" else "Round $r"

    private fun currentText(): String {
        val s = state
        return if (s.phase in 0..3) "${BreathState.LABELS[s.phase]} · ${roundText(s.round)}" else "Box breathing"
    }

    // ---- audio focus and headphones ----

    private fun requestFocus() {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(audioAttrs)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> stopSession()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player?.muted = true
                    AudioManager.AUDIOFOCUS_GAIN -> player?.muted = false
                }
            }, handler)
            .build()
        am.requestAudioFocus(req)
        focusRequest = req
    }

    private fun abandonFocus() {
        focusRequest?.let { (getSystemService(AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        val f = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(noisy, f)
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        try {
            unregisterReceiver(noisy)
        } catch (_: Exception) {
        }
        noisyRegistered = false
    }

    private fun playback(st: Int): PlaybackState = PlaybackState.Builder()
        .setActions(
            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        )
        .setState(st, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
        .build()

    // ---- notification ----

    private fun goForeground(text: String) {
        val n = buildNotification(text)
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTE_ID, n)
        }
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTE_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 2, intent(this, ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_breath)
            .setContentTitle("Box breathing")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stop), "Stop", stop
                ).build()
            )
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0)
            )
            .build()
    }
}
