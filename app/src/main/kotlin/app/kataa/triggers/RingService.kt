package app.kataa.triggers

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import app.kataa.ui.Look
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.kataa.R

/**
 * Rings like an alarm clock: loops the phone's alarm sound on the alarm volume (so silent mode and Do Not Disturb
 * do not hide it), vibrates, and shows a full-screen alarm screen over the lock screen with Done and Snooze.
 * Stops on Done, Snooze, or by itself after [MAX_RING_MS]; the reminder then keeps nagging if it is a nag.
 */
class RingService : Service() {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val ids = linkedSetOf<Long>()
    private val lines = linkedSetOf<String>()
    private var title = "Reminder"
    private var place = false
    private var cycle = 0
    private var running = false
    private val PLACE_CYCLES = 3

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopRinging(); return START_NOT_STICKY }
        intent?.getLongArrayExtra("ids")?.forEach { ids += it }
        intent?.getStringExtra("text")?.let { lines += it }
        title = intent?.getStringExtra("title") ?: title
        val newPlace = intent?.getBooleanExtra("place", false) ?: false
        // A place card arriving while a time reminder rings must not shorten the time reminder's rounds.
        val alreadyRinging = running
        if (alreadyRinging && newPlace && !place) {
            Notifier.ensureChannels(this)
            getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
            return START_NOT_STICKY
        }
        place = newPlace
        running = true
        Notifier.ensureChannels(this)
        val n = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIFICATION_ID, n)
        cycle = 0
        handler.removeCallbacksAndMessages(null)
        ringCycle()
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val idArray = ids.toLongArray()
        val body = lines.joinToString("\n")
        val full = PendingIntent.getActivity(
            this, 7, Intent(this, RingActivity::class.java).putExtra("title", title).putExtra("text", body).putExtra("ids", idArray)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, Notifier.CH_ALARM)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(lines.lastOrNull().orEmpty())
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true).setAutoCancel(false)
            .setContentIntent(full).setFullScreenIntent(full, true)
            .addAction(Notifier.action(this, "Done", ReminderActionReceiver.DONE, NOTIFICATION_ID, idArray))
            .addAction(Notifier.action(this, "Snooze 10 min", ReminderActionReceiver.SNOOZE, NOTIFICATION_ID, idArray, minutes = 10))
            .build()
    }

    /**
     * Rings for a while, rests, rings again (4 rounds, about 10 minutes) until Done or Snooze, so clearing the
     * notification or missing the first ring does not lose the reminder. Place reminders ring once, shorter.
     */
    private fun ringCycle() {
        // Each new round shows the card again (a re-posted notification re-opens the full-screen intent).
        if (cycle > 0) runCatching { getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION_ID, notification()) }
        startSound()
        val ringMs = if (place) PLACE_RING_MS else RING_MS
        handler.postDelayed({
            silence()
            cycle++
            if (cycle >= (if (place) PLACE_CYCLES else MAX_CYCLES)) stopRinging(keepNotification = true)
            else handler.postDelayed({ ringCycle() }, REST_MS)
        }, ringMs)
    }

    private fun silence() {
        runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        runCatching { vibrator().cancel() }
        if (previousVolume >= 0) { runCatching { getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, previousVolume, 0) }; previousVolume = -1 }
    }

    private fun vibrator(): Vibrator =
        if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)

    private fun startSound() {
        if (player != null) return
        // The user's two switches decide what silent and vibrate mean (both on by default): the alarm stream is
        // separate from the ringer, so a reminder can still ring when the phone is on vibrate or silent.
        val am = getSystemService(AudioManager::class.java)
        when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> if (!Look.ringInSilent(this)) return
            AudioManager.RINGER_MODE_VIBRATE -> if (!Look.ringInVibrate(this)) { vibrate(); return }
        }
        raiseAlarmVolume(am)
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@RingService, uri)
                isLooping = true
                prepare(); start()
            }
        }.getOrNull()
        vibrate()
    }

    private var previousVolume = -1

    /** A muted alarm stream would make "ring on silent" a lie, so lift it to a clear level and put it back afterwards. */
    private fun raiseAlarmVolume(am: AudioManager) {
        runCatching {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val now = am.getStreamVolume(AudioManager.STREAM_ALARM)
            if (now < max * 0.6) { previousVolume = now; am.setStreamVolume(AudioManager.STREAM_ALARM, (max * 0.7).toInt().coerceAtLeast(1), 0) }
        }
    }

    private fun vibrate() {
        runCatching {
            vibrator().vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun stopRinging(keepNotification: Boolean = false) {
        running = false
        handler.removeCallbacksAndMessages(null)
        silence()
        if (!keepNotification) sendBroadcast(Intent(ACTION_STOPPED).setPackage(packageName))
        stopForeground(if (keepNotification) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() { handler.removeCallbacksAndMessages(null); silence(); super.onDestroy() }

    companion object {
        const val ACTION_STOPPED = "app.kataa.action.RING_STOPPED"
        const val ACTION_STOP = "app.kataa.action.STOP_RING"
        const val NOTIFICATION_ID = 4242
        private const val RING_MS = 60 * 1000L
        private const val PLACE_RING_MS = 20 * 1000L
        private const val REST_MS = 2 * 60 * 1000L
        private const val MAX_CYCLES = 4

        fun start(context: Context, title: String, text: String, ids: LongArray, place: Boolean = false) {
            context.startForegroundService(
                Intent(context, RingService::class.java).putExtra("title", title).putExtra("text", text).putExtra("ids", ids).putExtra("place", place),
            )
        }

        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, RingService::class.java).setAction(ACTION_STOP)) }
        }
    }
}
