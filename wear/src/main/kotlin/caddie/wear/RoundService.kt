package caddie.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the round going (GPS, auto-advance to the next tee) when the screen turns off
 * or the player opens another app. It shows as an ongoing activity on the watch face,
 * so one tap goes back to the round. It is only ever started from the open app.
 */
class RoundService : LifecycleService() {
    private var watching = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val controller = (application as CaddieApp).controller
        val round = controller.state.value.round
        if (round == null) { stopSelf(); return START_NOT_STICKY }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_round), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_flag)
            .setContentTitle(round.course.name)
            .setContentText("Round in progress")
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setOngoing(true)
            .setSilent(true)
        OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_flag)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate(round.course.name).build())
            .build()
            .apply(applicationContext)

        // Add the health type only when a workout permission is granted; Android refuses it otherwise.
        var type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        if (Build.VERSION.SDK_INT >= 34 && controller.workoutPermitted()) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        ServiceCompat.startForeground(this, NOTIFICATION_ID, builder.build(), type)

        // Stop when the round ends.
        if (watching) return START_NOT_STICKY
        watching = true
        lifecycleScope.launch {
            controller.state.map { it.roundActive }.distinctUntilChanged().collect { active ->
                if (!active) { ServiceCompat.stopForeground(this@RoundService, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "round"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, RoundService::class.java))
        }
    }
}
