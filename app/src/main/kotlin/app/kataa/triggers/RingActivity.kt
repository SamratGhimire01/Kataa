package app.kataa.triggers

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** The alarm screen: shown over the lock screen while a reminder rings. Big Done and Snooze buttons. */
class RingActivity : Activity() {
    /** Every reminder ringing right now (kept current when another one starts to ring while this screen is open). */
    private var ids: LongArray = LongArray(0)
    private lateinit var titleView: TextView
    private lateinit var textView: TextView
    private val stopped = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) { finish() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); show(intent)
    }

    private fun show(i: Intent) {
        ids = i.getLongArrayExtra("ids") ?: ids
        titleView.text = i.getStringExtra("title") ?: "Reminder"
        textView.text = i.getStringExtra("text") ?: ""
    }

    override fun onDestroy() { runCatching { unregisterReceiver(stopped) }; super.onDestroy() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.content.ContextCompat.registerReceiver(this, stopped, android.content.IntentFilter(RingService.ACTION_STOPPED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true); setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        fun send(action: String, minutes: Int = 0) {
            sendBroadcast(Intent(this, ReminderActionReceiver::class.java).setAction(action).putExtra("ids", ids)
                .putExtra("notification", RingService.NOTIFICATION_ID).putExtra("minutes", minutes))
            finish()
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1020")); setPadding(dp(28), dp(28), dp(28), dp(28))
            titleView = TextView(context).apply { textSize = 18f; setTextColor(Color.parseColor("#9AA4C0")); gravity = Gravity.CENTER }
            addView(titleView)
            textView = TextView(context)
            addView(textView.apply {
                textSize = 34f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(0, dp(24), 0, dp(48))
            })
            show(intent)
            addView(Button(context).apply { text = "Done"; textSize = 22f; setOnClickListener { send(ReminderActionReceiver.DONE) } },
                LinearLayout.LayoutParams(-1, dp(72)))
            addView(Button(context).apply { text = "Snooze 10 minutes"; textSize = 18f; setOnClickListener { send(ReminderActionReceiver.SNOOZE, 10) } },
                LinearLayout.LayoutParams(-1, dp(64)).apply { topMargin = dp(16) })
        })
    }
}
