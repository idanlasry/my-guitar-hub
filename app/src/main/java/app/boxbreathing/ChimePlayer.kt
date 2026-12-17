package app.boxbreathing

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.max
import kotlin.math.min

/**
 * One continuous audio stream that mixes chimes so they overlap and ring out naturally.
 * Playing a steady stream (silence between chimes) also keeps the headphone buttons
 * pointed at this app for the whole session.
 */
class ChimePlayer(volumePct: Int, private val voice: Int) {
    @Volatile var muted = false
    @Volatile private var alive = true
    private val gain = Prefs.gain(volumePct)
    private val queue = ConcurrentLinkedQueue<Int>()

    init {
        Thread({ loop() }, "chimes").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    /** Ring sound [i]. Safe from any thread. */
    fun ring(i: Int) {
        queue.add(i)
    }

    fun close() {
        alive = false
    }

    private fun loop() {
        // Build the sounds on this thread. The 3 second "get ready" covers the wait.
        val sounds = Chimes.sounds(voice)

        var track: AudioTrack? = null
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(Chimes.RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val minBuf = AudioTrack.getMinBufferSize(
                Chimes.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val t = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(max(minBuf * 2, CHUNK * 4))
                .build()
            track = t

            val mix = FloatArray(CHUNK)
            val out = ShortArray(CHUNK)
            val voices = ArrayList<IntArray>() // [soundIndex, position]
            t.play()
            while (alive) {
                while (true) {
                    val i = queue.poll() ?: break
                    if (i in sounds.indices) voices.add(intArrayOf(i, 0))
                }
                java.util.Arrays.fill(mix, 0f)
                val it = voices.iterator()
                while (it.hasNext()) {
                    val v = it.next()
                    val snd = sounds[v[0]]
                    val n = min(CHUNK, snd.size - v[1])
                    for (k in 0 until n) mix[k] += snd[v[1] + k]
                    v[1] += n
                    if (v[1] >= snd.size) it.remove()
                }
                val g = if (muted) 0f else gain
                for (k in 0 until CHUNK) {
                    val x = (mix[k] * g).coerceIn(-1f, 1f)
                    out[k] = (x * 32767f).toInt().toShort()
                }
                // Blocks, which paces this loop. A negative result means the audio
                // output is gone, so stop instead of spinning.
                if (t.write(out, 0, CHUNK) < 0) break
            }
        } catch (_: Exception) {
        } finally {
            try {
                track?.pause()
                track?.flush()
            } catch (_: Exception) {
            }
            track?.release()
        }
    }

    companion object {
        private const val CHUNK = 1024
    }
}
