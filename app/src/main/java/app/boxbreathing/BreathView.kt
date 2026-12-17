package app.boxbreathing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** The box: a glowing ball travels the edges, and a soft circle grows and shrinks with the breath. */
class BreathView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    var state = BreathState()
        set(v) {
            val newPhase = v.phase != field.phase || v.phaseStart != field.phaseStart
            if (newPhase && v.phase in 0..BreathState.PHASE_DONE) rippleStart = SystemClock.elapsedRealtime()
            field = v
            invalidate()
        }

    private var rippleStart = 0L
    private val d = resources.displayMetrics.density

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * d
        color = 0x33FFFFFF
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * d
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * d
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 17 * d
    }
    private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 52 * d
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.DEFAULT_BOLD
    }

    override fun onDraw(c: Canvas) {
        val s = state
        val now = SystemClock.elapsedRealtime()
        val size = min(width, height) * 0.80f
        val h = size / 2f
        val cx = width / 2f
        val cy = height / 2f
        val l = cx - h
        val t = cy - h
        val r = cx + h
        val b = cy + h
        val phase = s.phase

        val p = when {
            phase in 0..3 && s.phaseMs > 0 -> ((now - s.phaseStart).toFloat() / s.phaseMs).coerceIn(0f, 1f)
            else -> 0f
        }
        val color = if (phase in 0..3) BreathState.COLORS[phase] else BreathState.ACCENT

        // The box, and the edge being traced right now.
        c.drawRoundRect(l, t, r, b, 8 * d, 8 * d, boxPaint)
        edgePaint.color = color
        when (phase) {
            0 -> c.drawLine(l, b, l, b - p * size, edgePaint)
            1 -> c.drawLine(l, t, l + p * size, t, edgePaint)
            2 -> c.drawLine(r, t, r, t + p * size, edgePaint)
            3 -> c.drawLine(r, b, r - p * size, b, edgePaint)
        }

        // Breath circle: grows on the in-breath, rests full, shrinks on the out-breath.
        val e = ease(p)
        val scale = when (phase) {
            0 -> 0.35f + 0.65f * e
            1 -> 1f
            2 -> 1f - 0.65f * e
            else -> 0.35f
        }
        val rad = max(h * 0.62f * scale, 1f)
        fillPaint.shader = RadialGradient(
            cx, cy, rad, intArrayOf(alpha(color, 0x50), alpha(color, 0x0C)), null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, rad, fillPaint)

        // The ball rides the edges: up the left, across the top, down the right, back along the bottom.
        val bx: Float
        val by: Float
        when (phase) {
            0 -> { bx = l; by = b - p * size }
            1 -> { bx = l + p * size; by = t }
            2 -> { bx = r; by = t + p * size }
            3 -> { bx = r - p * size; by = b }
            else -> { bx = l; by = b }
        }
        val glow = 24 * d
        ballPaint.shader = RadialGradient(
            bx, by, glow, intArrayOf(alpha(color, 0x99), alpha(color, 0)), null, Shader.TileMode.CLAMP
        )
        c.drawCircle(bx, by, glow, ballPaint)
        ballPaint.shader = null
        ballPaint.color = color
        c.drawCircle(bx, by, 9 * d, ballPaint)

        // A ring spreads from the ball each time the chime rings.
        val rt = now - rippleStart
        val rippling = rippleStart > 0 && rt < RIPPLE_MS
        if (rippling) {
            val f = rt / RIPPLE_MS.toFloat()
            ripplePaint.color = alpha(color, (190 * (1 - f)).toInt())
            c.drawCircle(bx, by, 10 * d + 44 * d * f, ripplePaint)
        }

        // Words in the middle.
        val label = when (phase) {
            in 0..3 -> BreathState.LABELS[phase]
            BreathState.PHASE_READY -> "Get ready"
            BreathState.PHASE_DONE -> "Well done"
            else -> "Ready when you are"
        }
        val count = when (phase) {
            in 0..3, BreathState.PHASE_READY -> "${s.secondsLeft}"
            BreathState.PHASE_DONE -> "✓"
            else -> ""
        }
        labelPaint.color = if (phase in 0..3) color else 0xFFB9C7DC.toInt()
        if (count.isEmpty()) {
            c.drawText(label, cx, cy + 6 * d, labelPaint)
        } else {
            c.drawText(label, cx, cy - 30 * d, labelPaint)
            c.drawText(count, cx, cy + 26 * d, countPaint)
        }

        if (s.running || rippling) postInvalidateOnAnimation()
    }

    private fun ease(p: Float) = ((1 - cos(PI * p)) / 2).toFloat()

    private fun alpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    companion object {
        private const val RIPPLE_MS = 1200L
    }
}
