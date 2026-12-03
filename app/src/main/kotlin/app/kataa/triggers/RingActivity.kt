package app.kataa.triggers

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import app.kataa.ui.Look
import app.kataa.ui.Motion
import app.kataa.ui.NebulaView
import app.kataa.ui.Ui

/**
 * The alarm screen: shown over the lock screen while a reminder rings. The look's own colors as a deep
 * gradient, ripples around the orb, a huge time, the reminder in big words, slide to finish, snooze below.
 */
class RingActivity : Activity() {
    /** Every reminder ringing right now (kept current when another one starts to ring while this screen is open). */
    private var ids: LongArray = LongArray(0)
    private lateinit var titleView: TextView
    private lateinit var textView: TextView
    private val rippleAnimators = ArrayList<ValueAnimator>()
    private val stopped = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { finish() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); show(intent)
    }

    private fun show(i: Intent) {
        ids = i.getLongArrayExtra("ids") ?: ids
        titleView.text = i.getStringExtra("title") ?: "Reminder"
        textView.text = i.getStringExtra("text") ?: ""
    }

    override fun onDestroy() {
        rippleAnimators.forEach { it.cancel() }
        runCatching { unregisterReceiver(stopped) }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.content.ContextCompat.registerReceiver(this, stopped, android.content.IntentFilter(RingService.ACTION_STOPPED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true); setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val look = Look.current(this)
        val ui = Ui(this, look)
        fun send(action: String, minutes: Int = 0) {
            sendBroadcast(Intent(this, ReminderActionReceiver::class.java).setAction(action).putExtra("ids", ids)
                .putExtra("notification", RingService.NOTIFICATION_ID).putExtra("minutes", minutes))
            finish()
        }
        // A deep, saturated gradient from the look's own colors. White text always reads on it.
        val base = if (look.light) 0xFF3B2470.toInt() else look.bg
        val top = NebulaView.mix(look.accent2, base, if (look.light) 0.25f else 0.45f)
        val mid = NebulaView.mix(look.accent, base, 0.78f)
        val bg = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, mid, base))

        val root = FrameLayout(this).apply { background = bg }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(ui.dpi(28f), ui.dpi(72f), ui.dpi(28f), ui.dpi(48f))
        }
        column.addView(ui.text(13f, 800, 0xD9FFFFFF.toInt(), Gravity.CENTER).apply {
            text = "KATAA REMINDER"; letterSpacing = 0.2f
        }, LinearLayout.LayoutParams(-1, -2))

        // The orb with three ripples that grow and fade, out of step with each other.
        val stage = FrameLayout(this)
        val orbSize = ui.dpi(230f)
        for (k in 0 until 3) {
            val ring = View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(ui.dpi(1.5f), 0x99FFFFFF.toInt()); setColor(Color.TRANSPARENT) }
                alpha = 0f
            }
            stage.addView(ring, FrameLayout.LayoutParams(ui.dpi(150f), ui.dpi(150f), Gravity.CENTER))
            rippleAnimators += ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2600; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
                startDelay = k * 860L
                addUpdateListener {
                    val f = it.animatedValue as Float
                    ring.scaleX = 0.7f + f * 1.9f; ring.scaleY = ring.scaleX; ring.alpha = (1f - f) * 0.65f
                }
                start()
            }
        }
        val orb = NebulaView(this).apply { this.look = look; setState(NebulaView.State.THINK) }
        stage.addView(orb, FrameLayout.LayoutParams(orbSize, orbSize, Gravity.CENTER))
        column.addView(stage, LinearLayout.LayoutParams(-1, ui.dpi(300f)).apply { topMargin = ui.dpi(8f) })

        val clock = TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 76f)
            typeface = look.font(context, 800); setTextColor(Color.WHITE); includeFontPadding = false
            gravity = Gravity.CENTER; letterSpacing = -0.04f
        }
        column.addView(clock, LinearLayout.LayoutParams(-1, -2))
        titleView = ui.text(18f, 700, 0xCCFFFFFF.toInt(), Gravity.CENTER)
        column.addView(titleView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dpi(6f) })
        textView = ui.text(32f, 800, Color.WHITE, Gravity.CENTER)
        column.addView(textView, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = ui.dpi(14f) })
        show(intent)

        column.addView(SlideToFinish(this, ui) { send(ReminderActionReceiver.DONE) }, LinearLayout.LayoutParams(-1, ui.dpi(72f)))
        column.addView(ui.text(17f, 800, Color.WHITE, Gravity.CENTER).apply {
            text = "Snooze 10 minutes"; setPadding(0, ui.dpi(18f), 0, ui.dpi(4f))
            setOnClickListener { send(ReminderActionReceiver.SNOOZE, 10) }
            ui.pressable(this)
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
    }

    /** A frosted track with a white knob. Drag it to the end to finish; let go early and it springs back. */
    private class SlideToFinish(context: Context, ui: Ui, private val onDone: () -> Unit) : FrameLayout(context) {
        private val knob = FrameLayout(context)
        private val hint: TextView
        private var startX = 0f
        private var startTx = 0f
        private var done = false

        init {
            background = GradientDrawable().apply {
                cornerRadius = ui.dp(36f); setColor(0x33FFFFFF); setStroke(ui.dpi(1f), 0x66FFFFFF)
            }
            hint = ui.text(17f, 800, Color.WHITE, Gravity.CENTER).apply { text = "Slide to finish" }
            addView(hint, LayoutParams(-1, -1).apply { leftMargin = ui.dpi(64f) })
            val k = ui.dpi(60f)
            knob.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            knob.elevation = ui.dp(6f)
            knob.addView(ui.text(26f, 800, 0xFF111111.toInt(), Gravity.CENTER).apply { text = "›" }, LayoutParams(-1, -1))
            addView(knob, LayoutParams(k, k, Gravity.CENTER_VERTICAL).apply { leftMargin = ui.dpi(6f) })
        }

        private fun travel() = (width - knob.width - 2 * (knob.layoutParams as LayoutParams).leftMargin).toFloat().coerceAtLeast(1f)

        override fun onInterceptTouchEvent(e: MotionEvent) = true

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (done) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = e.rawX; startTx = knob.translationX; parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> {
                    knob.translationX = (startTx + e.rawX - startX).coerceIn(0f, travel())
                    hint.alpha = 1f - knob.translationX / travel()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (e.actionMasked == MotionEvent.ACTION_UP && knob.translationX >= travel() * 0.85f) {
                        done = true
                        knob.animate().translationX(travel()).setDuration(120).withEndAction { onDone() }.start()
                    } else {
                        knob.animate().translationX(0f).setDuration(420).setInterpolator(Motion.spring).start()
                        hint.animate().alpha(1f).setDuration(300).start()
                    }
                }
            }
            return true
        }
    }
}
