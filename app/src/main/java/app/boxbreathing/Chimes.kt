package app.boxbreathing

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Synthesizes the chimes once per session, so nothing needs to be bundled.
 * Each phase has its own note, so you can tell the phase by ear with eyes closed:
 * in = D4, hold = F#4, out = A3, hold = E4. The end of a session rings a low G3.
 */
object Chimes {
    const val RATE = 44100
    const val END_SOUND = 4
    /** How long to keep the service alive after the closing chime. */
    const val TAIL_MS = 7000L

    private val NOTES = doubleArrayOf(293.66, 369.99, 220.0, 329.63, 196.0)

    private class Partial(val ratio: Double, val amp: Double, val decay: Double)
    private class Voice(
        val seconds: Double,
        val attack: Double,
        val beat: Double,
        val wet: Double,
        val partials: List<Partial>,
    )

    private val VOICES = arrayOf(
        // Singing bowl: inharmonic partials, slow beating, long warm decay.
        Voice(
            7.0, 0.006, 0.8, 0.28, listOf(
                Partial(1.00, 1.00, 5.0),
                Partial(2.76, 0.50, 3.2),
                Partial(5.40, 0.25, 2.0),
                Partial(8.93, 0.12, 1.2),
                Partial(12.6, 0.05, 0.3),
            )
        ),
        // Bell: brighter, near-harmonic, medium decay.
        Voice(
            5.0, 0.002, 0.4, 0.22, listOf(
                Partial(1.00, 1.00, 3.0),
                Partial(2.00, 0.60, 2.2),
                Partial(3.00, 0.35, 1.4),
                Partial(4.16, 0.25, 0.9),
                Partial(5.43, 0.15, 0.6),
            )
        ),
        // Soft: slow attack, almost a pure tone.
        Voice(
            4.5, 0.08, 0.3, 0.30, listOf(
                Partial(1.00, 1.00, 2.6),
                Partial(2.00, 0.18, 1.6),
                Partial(3.00, 0.05, 1.0),
            )
        ),
    )

    @Volatile private var cacheVoice = -1
    @Volatile private var cache: Array<FloatArray>? = null

    /** Five sounds: one per phase, then the closing chime. Slow (about a second); call off the main thread. */
    fun sounds(voice: Int): Array<FloatArray> {
        val v = voice.coerceIn(0, VOICES.size - 1)
        cache?.let { if (cacheVoice == v) return it }
        val made = Array(NOTES.size) { synth(NOTES[it], VOICES[v]) }
        cache = made
        cacheVoice = v
        return made
    }

    private fun synth(freq: Double, v: Voice): FloatArray {
        val n = (v.seconds * RATE).toInt()
        val out = FloatArray(n)
        for (p in v.partials) {
            val f1 = freq * p.ratio
            val f2 = f1 + v.beat * p.ratio.coerceAtMost(3.0)
            if (f2 > RATE * 0.45) continue
            val w1 = 2 * PI * f1 / RATE
            val w2 = 2 * PI * f2 / RATE
            val k = exp(-1.0 / (p.decay * RATE))
            var env = p.amp
            for (i in 0 until n) {
                out[i] += (env * (sin(w1 * i) + 0.6 * sin(w2 * i + 0.7))).toFloat()
                env *= k
            }
        }
        // Soft attack so the strike never clicks.
        val att = v.attack * RATE
        for (i in 0 until n) out[i] = (out[i] * (1.0 - exp(-i / att))).toFloat()

        reverb(out, v.wet)

        // Fade the very end to silence.
        val fade = (0.5 * RATE).toInt()
        for (i in n - fade until n) out[i] *= (n - i).toFloat() / fade

        normalize(out, 0.7f)
        return out
    }

    /** Small Schroeder room: four damped combs into three allpasses. */
    private fun reverb(x: FloatArray, wet: Double) {
        val n = x.size
        val w = FloatArray(n)
        for (d in intArrayOf(1557, 1617, 1491, 1422)) {
            val buf = FloatArray(d)
            var idx = 0
            var lp = 0f
            for (i in 0 until n) {
                val y = buf[idx]
                lp = y * 0.7f + lp * 0.3f
                buf[idx] = x[i] + lp * 0.82f
                w[i] += y
                idx = if (idx + 1 == d) 0 else idx + 1
            }
        }
        for (d in intArrayOf(225, 556, 441)) allpass(w, d, 0.5f)
        val dry = (1.0 - wet).toFloat()
        val wf = (wet * 0.25).toFloat()
        for (i in 0 until n) x[i] = x[i] * dry + w[i] * wf
    }

    private fun allpass(b: FloatArray, d: Int, g: Float) {
        val buf = FloatArray(d)
        var idx = 0
        for (i in b.indices) {
            val bo = buf[idx]
            val y = -b[i] + bo
            buf[idx] = b[i] + bo * g
            b[i] = y
            idx = if (idx + 1 == d) 0 else idx + 1
        }
    }

    private fun normalize(x: FloatArray, target: Float) {
        var peak = 0f
        for (s in x) peak = maxOf(peak, abs(s))
        if (peak <= 0f) return
        val g = target / peak
        for (i in x.indices) x[i] *= g
    }
}
