package app.boxbreathing

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var breath: BreathView
    private lateinit var startBtn: Button
    private lateinit var roundText: TextView
    private lateinit var info: TextView
    private val valueViews = arrayOfNulls<TextView>(4)

    private val handler = Handler(Looper.getMainLooper())
    private var preview: ChimePlayer? = null
    private val closePreview = Runnable {
        preview?.close()
        preview = null
    }
    private val listener: (BreathState) -> Unit = { render(it) }

    private val lengthIds = linkedMapOf(2 to R.id.len2, 5 to R.id.len5, 10 to R.id.len10, 0 to R.id.lenInf)
    private val voiceIds = linkedMapOf(
        Prefs.VOICE_BOWL to R.id.vBowl, Prefs.VOICE_BELL to R.id.vBell, Prefs.VOICE_SOFT to R.id.vSoft
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        breath = findViewById(R.id.breath)
        startBtn = findViewById(R.id.start)
        roundText = findViewById(R.id.round)
        info = findViewById(R.id.info)

        buildPhaseRows()

        findViewById<RadioGroup>(R.id.lengthGroup).apply {
            check(lengthIds[Prefs.minutes(this@MainActivity)] ?: R.id.len5)
            setOnCheckedChangeListener { _, id ->
                lengthIds.entries.firstOrNull { it.value == id }?.let { Prefs.setMinutes(this@MainActivity, it.key) }
                settingsChanged()
            }
        }
        findViewById<RadioGroup>(R.id.voiceGroup).apply {
            check(voiceIds[Prefs.voice(this@MainActivity)] ?: R.id.vBowl)
            setOnCheckedChangeListener { _, id ->
                voiceIds.entries.firstOrNull { it.value == id }?.let { Prefs.setVoice(this@MainActivity, it.key) }
                playPreview()
                settingsChanged()
            }
        }
        findViewById<Button>(R.id.preview).setOnClickListener { playPreview() }
        findViewById<SeekBar>(R.id.volume).apply {
            progress = Prefs.volume(this@MainActivity)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) Prefs.setVolume(this@MainActivity, value)
                }

                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {
                    playPreview()
                    settingsChanged()
                }
            })
        }

        startBtn.setOnClickListener {
            val action = if (BreathService.state.running) BreathService.ACTION_STOP else BreathService.ACTION_START
            startForegroundService(BreathService.intent(this, action))
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        refreshInfo()
    }

    override fun onStart() {
        super.onStart()
        BreathService.listeners.add(listener)
        render(BreathService.state)
    }

    override fun onStop() {
        BreathService.listeners.remove(listener)
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(closePreview)
        closePreview.run()
        super.onDestroy()
    }

    private fun render(s: BreathState) {
        breath.state = s
        startBtn.text = if (s.running) "Stop" else "Start"
        roundText.text = when {
            !s.running -> if (s.lastRounds > 0) "Last session: ${s.lastRounds} rounds" else ""
            s.phase == BreathState.PHASE_READY -> "Get comfortable"
            s.phase == BreathState.PHASE_DONE -> "${s.round} rounds done"
            s.totalRounds > 0 -> "Round ${s.round} of ${s.totalRounds}"
            else -> "Round ${s.round}"
        }
        refreshInfo()
    }

    private fun buildPhaseRows() {
        val box = findViewById<LinearLayout>(R.id.phaseRows)
        val names = arrayOf("Breathe in", "Hold (full)", "Breathe out", "Hold (empty)")
        val d = Prefs.durations(this)
        for (i in 0..3) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(BreathState.COLORS[i])
                }
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(12) })
            row.addView(TextView(this).apply {
                text = names[i]
                textSize = 16f
                setTextColor(0xFFE8EEF7.toInt())
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(stepButton("−") { change(i, -1) }, LinearLayout.LayoutParams(dp(44), dp(44)))
            val value = TextView(this).apply {
                text = "${d[i]}"
                textSize = 19f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFFFFFFF.toInt())
            }
            valueViews[i] = value
            row.addView(value, LinearLayout.LayoutParams(dp(52), LinearLayout.LayoutParams.WRAP_CONTENT))
            row.addView(stepButton("+") { change(i, +1) }, LinearLayout.LayoutParams(dp(44), dp(44)))
            box.addView(row)
        }
    }

    private fun stepButton(label: String, onTap: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(0xFF7CC0FF.toInt())
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(1), 0xFF2A4266.toInt())
        }
        isClickable = true
        setOnClickListener { onTap() }
    }

    private fun change(phase: Int, delta: Int) {
        val now = Prefs.durations(this)[phase]
        val next = (now + delta).coerceIn(Prefs.MIN_SEC, Prefs.MAX_SEC)
        Prefs.setDuration(this, phase, next)
        valueViews[phase]?.text = "$next"
        settingsChanged()
    }

    private fun settingsChanged() {
        refreshInfo()
        // Keep the widget's planned rounds in step with the settings.
        if (!BreathService.state.running) BreathWidget.render(this, BreathService.state)
    }

    private fun refreshInfo() {
        val d = Prefs.durations(this)
        val cycle = d.sum()
        val minutes = Prefs.minutes(this)
        val rounds = Prefs.rounds(d, minutes)
        val base = if (rounds > 0) {
            val secs = rounds * cycle
            "One round is $cycle seconds, so $rounds rounds (${secs / 60}:${"%02d".format(secs % 60)})."
        } else {
            "One round is $cycle seconds. No limit: runs until you stop it, up to 60 minutes."
        }
        info.text = if (BreathService.state.running) "$base\nChanges apply from your next session." else base
    }

    private fun playPreview() {
        handler.removeCallbacks(closePreview)
        preview?.close()
        val p = ChimePlayer(Prefs.volume(this), Prefs.voice(this))
        p.ring(0)
        preview = p
        handler.postDelayed(closePreview, Chimes.TAIL_MS + 1500)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
