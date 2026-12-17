package app.boxbreathing

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/** Home screen widget: tap anywhere to start or stop. Shows the phase, the seconds and the rounds. */
class BreathWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        render(context, BreathService.state)
    }

    companion object {
        fun render(ctx: Context, s: BreathState) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val cn = ComponentName(ctx, BreathWidget::class.java)
            if (mgr.getAppWidgetIds(cn).isEmpty()) return

            val v = RemoteViews(ctx.packageName, R.layout.widget_breath)
            val toggle = PendingIntent.getForegroundService(
                ctx, 10, BreathService.intent(ctx, BreathService.ACTION_TOGGLE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val open = PendingIntent.getActivity(
                ctx, 11,
                Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.widget_root, toggle)
            v.setOnClickPendingIntent(R.id.w_settings, open)

            val minutes = Prefs.minutes(ctx)
            val planned = Prefs.rounds(Prefs.durations(ctx), minutes)
            var color = 0xFFB9C7DC.toInt()
            var showProgress = false

            when {
                !s.running -> {
                    v.setTextViewText(R.id.w_phase, "Tap to breathe")
                    v.setTextViewText(R.id.w_count, if (planned > 0) "$planned" else "∞")
                    v.setTextViewText(
                        R.id.w_round,
                        if (planned > 0) "rounds · $minutes min" else "rounds · no limit"
                    )
                    v.setTextViewText(R.id.w_button, "Start")
                }
                s.phase == BreathState.PHASE_READY -> {
                    v.setTextViewText(R.id.w_phase, "Get ready")
                    v.setTextViewText(R.id.w_count, "${s.secondsLeft}")
                    v.setTextViewText(
                        R.id.w_round,
                        if (s.totalRounds > 0) "${s.totalRounds} rounds" else "no limit"
                    )
                    v.setTextViewText(R.id.w_button, "Stop")
                }
                s.phase == BreathState.PHASE_DONE -> {
                    v.setTextViewText(R.id.w_phase, "Well done")
                    v.setTextViewText(R.id.w_count, "✓")
                    v.setTextViewText(R.id.w_round, "${s.round} rounds")
                    v.setTextViewText(R.id.w_button, "Done")
                    color = BreathState.ACCENT
                }
                else -> {
                    color = BreathState.COLORS[s.phase]
                    v.setTextViewText(R.id.w_phase, BreathState.LABELS[s.phase])
                    v.setTextViewText(R.id.w_count, "${s.secondsLeft}")
                    v.setTextViewText(
                        R.id.w_round,
                        if (s.totalRounds > 0) "Round ${s.round} of ${s.totalRounds}" else "Round ${s.round}"
                    )
                    v.setTextViewText(R.id.w_button, "Stop")
                    if (s.totalRounds > 0) {
                        showProgress = true
                        v.setProgressBar(
                            R.id.w_progress, s.totalRounds * 4,
                            (s.round - 1) * 4 + s.phase + 1, false
                        )
                    }
                }
            }
            v.setTextColor(R.id.w_phase, color)
            v.setViewVisibility(R.id.w_progress, if (showProgress) View.VISIBLE else View.GONE)
            mgr.updateAppWidget(cn, v)
        }
    }
}
