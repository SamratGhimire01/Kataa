package app.kataa.triggers

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** What could stop a reminder from arriving on time, and the settings page that fixes each one. */
object Reliability {
    data class Problem(val title: String, val why: String, val fix: Intent)

    fun problems(context: Context): List<Problem> = buildList {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) add(Problem("Notifications are off", "Reminders cannot show up at all.",
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)))
        if (Build.VERSION.SDK_INT >= 31 && !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
            add(Problem("Alarms & reminders is not allowed", "Without it Android may delay reminders by several minutes.",
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))))
        if (!context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName))
            add(Problem("Battery saver may delay reminders", "Set Kataa to \"Unrestricted\" (or \"Don't optimize\") so the phone does not put it to sleep.",
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)))
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent())
            add(Problem("Alarm screen is not allowed", "Alarms will ring but cannot open over the lock screen.",
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))))
    }

    /** One line for Settings: "All good" or the list of problems. */
    fun summary(context: Context): String {
        val p = problems(context)
        val brand = Build.MANUFACTURER.lowercase()
        val extra = if (brand in setOf("xiaomi", "redmi", "poco", "oppo", "realme", "vivo", "huawei", "honor", "oneplus", "samsung"))
            "\nOn $brand phones also allow \"Autostart\" / \"Run in background\" for Kataa in the phone's battery or app settings, and lock Kataa in the recent-apps list." else ""
        return (if (p.isEmpty()) "All good: reminders can ring on time." else p.joinToString("\n") { "• ${it.title}. ${it.why}" }) + extra
    }
}
