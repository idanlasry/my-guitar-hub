package app.boxbreathing

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.ceil
import kotlin.math.pow

/** All user settings live here. The widget and the service read them at start. */
object Prefs {
    const val MIN_SEC = 2
    const val MAX_SEC = 12
    const val VOICE_BOWL = 0
    const val VOICE_BELL = 1
    const val VOICE_SOFT = 2

    private fun sp(c: Context): SharedPreferences =
        c.getSharedPreferences("breath", Context.MODE_PRIVATE)

    fun durations(c: Context): IntArray = IntArray(4) { sp(c).getInt("p$it", 6) }

    fun setDuration(c: Context, phase: Int, sec: Int) {
        sp(c).edit().putInt("p$phase", sec.coerceIn(MIN_SEC, MAX_SEC)).apply()
    }

    /** Minutes per session. 0 means no limit (until stopped, with a 60 minute safety cap). */
    fun minutes(c: Context): Int = sp(c).getInt("minutes", 5)
    fun setMinutes(c: Context, m: Int) = sp(c).edit().putInt("minutes", m).apply()

    fun voice(c: Context): Int = sp(c).getInt("voice", VOICE_BOWL)
    fun setVoice(c: Context, v: Int) = sp(c).edit().putInt("voice", v).apply()

    /** 0..100 */
    fun volume(c: Context): Int = sp(c).getInt("volume", 70)
    fun setVolume(c: Context, v: Int) = sp(c).edit().putInt("volume", v.coerceIn(0, 100)).apply()

    fun lastRounds(c: Context): Int = sp(c).getInt("lastRounds", 0)
    fun setLastRounds(c: Context, r: Int) = sp(c).edit().putInt("lastRounds", r).apply()

    /** Full rounds in a session. 0 means no limit. A session always ends on a full round. */
    fun rounds(durations: IntArray, minutes: Int): Int {
        if (minutes <= 0) return 0
        val cycle = durations.sum().coerceAtLeast(1)
        return ceil(minutes * 60.0 / cycle).toInt().coerceAtLeast(1)
    }

    /** Volume slider to linear gain, on a curve that feels even to the ear. */
    fun gain(volumePct: Int): Float = (volumePct.coerceIn(0, 100) / 100.0).pow(1.6).toFloat()
}
