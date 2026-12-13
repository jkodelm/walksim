package com.walksim.app.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.walksim.app.MainActivity
import com.walksim.app.R
import com.walksim.app.data.prefs.SettingsStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow

class Alerts(
    private val context: Context,
    private val settings: SettingsStore,
    private val messages: MutableSharedFlow<UiMessage>,
    private val appVisible: StateFlow<Boolean>,
) {
    private val nm = NotificationManagerCompat.from(context)

    fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CH_TRACKING, context.getString(R.string.channel_tracking), NotificationManager.IMPORTANCE_LOW).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CH_DESTINATION, context.getString(R.string.channel_destination), NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CH_CIRCLE, context.getString(R.string.channel_circle), NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(false)
            }
        )
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_MAP)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun updateTracking(stop: PendingIntent, gpsOn: Boolean) = notify(ID_TRACKING, trackingNotification(stop, gpsOn))

    fun trackingNotification(stop: PendingIntent, gpsOn: Boolean = true): Notification =
        NotificationCompat.Builder(context, CH_TRACKING)
            .setSmallIcon(R.drawable.ic_stat_walk)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(if (gpsOn) R.string.notif_tracking else R.string.notif_waiting_gps))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp())
            .addAction(0, context.getString(R.string.notif_stop), stop)
            .build()

    fun circleCompleted(radiusM: Int) {
        if (settings.current.vibrateOnCircle) vibrate(longArrayOf(0, 250, 150, 250))
        if (appVisible.value) {
            messages.tryEmit(UiMessage.CircleCompleted(radiusM))
        } else {
            notify(
                ID_CIRCLE,
                NotificationCompat.Builder(context, CH_CIRCLE)
                    .setSmallIcon(R.drawable.ic_stat_walk)
                    .setContentTitle(context.getString(R.string.circle_completed_title))
                    .setContentText(context.getString(R.string.circle_completed_text))
                    .setAutoCancel(true)
                    .setContentIntent(openApp())
                    .build(),
            )
        }
    }

    fun destinationReached(id: String, name: String) {
        if (settings.current.vibrateOnDestination) vibrate(longArrayOf(0, 600))
        if (!appVisible.value) {
            notify(
                ID_DESTINATION_BASE + (id.hashCode() and 0xFFFF),
                NotificationCompat.Builder(context, CH_DESTINATION)
                    .setSmallIcon(R.drawable.ic_stat_walk)
                    .setContentTitle(context.getString(R.string.destination_reached_title))
                    .setContentText(name)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_EVENT)
                    .setAutoCancel(true)
                    .setContentIntent(openApp())
                    .build(),
            )
        }
    }

    private fun notify(id: Int, n: Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        runCatching { nm.notify(id, n) }
    }

    private fun vibrate(pattern: LongArray) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        runCatching { vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1)) }
    }

    companion object {
        const val CH_TRACKING = "tracking"
        const val CH_DESTINATION = "destination_reached"
        const val CH_CIRCLE = "circle_completed"
        const val ID_TRACKING = 1
        const val ID_CIRCLE = 2
        const val ID_DESTINATION_BASE = 1000
    }
}
