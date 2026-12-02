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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true); setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val ids = intent.getLongArrayExtra("ids") ?: LongArray(0)
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        fun send(action: String, minutes: Int = 0) {
            sendBroadcast(Intent(this, ReminderActionReceiver::class.java).setAction(action).putExtra("ids", ids)
                .putExtra("notification", RingService.NOTIFICATION_ID).putExtra("minutes", minutes))
            finish()
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1020")); setPadding(dp(28), dp(28), dp(28), dp(28))
            addView(TextView(context).apply { text = intent.getStringExtra("title") ?: "Reminder"; textSize = 18f; setTextColor(Color.parseColor("#9AA4C0")); gravity = Gravity.CENTER })
            addView(TextView(context).apply {
                text = intent.getStringExtra("text") ?: ""; textSize = 34f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                setPadding(0, dp(24), 0, dp(48))
            })
            addView(Button(context).apply { text = "Done"; textSize = 22f; setOnClickListener { send(ReminderActionReceiver.DONE) } },
                LinearLayout.LayoutParams(-1, dp(72)))
            addView(Button(context).apply { text = "Snooze 10 minutes"; textSize = 18f; setOnClickListener { send(ReminderActionReceiver.SNOOZE, 10) } },
                LinearLayout.LayoutParams(-1, dp(64)).apply { topMargin = dp(16) })
        })
    }
}
