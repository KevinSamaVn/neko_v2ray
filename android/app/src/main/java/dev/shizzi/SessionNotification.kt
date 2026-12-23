package dev.shizzi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.HotspotActivity

@RequiresApi(Build.VERSION_CODES.R)
class SessionNotification(private val context: Context) {

    fun build(state: SessionUiState, isStopping: Boolean): Notification {
        createChannel()
        val text = bodyFor(state, isStopping)
        return Notification.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.hotspot_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat_proxy)
            .setContentIntent(
                PendingIntent.getActivity(context, 0, Intent(context, HotspotActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            .setOngoing(state.status != UiStatus.ERROR)
            .addAction(stopAction())
            .build()
    }

    private fun bodyFor(state: SessionUiState, isStopping: Boolean): String = when {
        state.lastError.isNotEmpty() -> context.getString(SessionError.describe(state.lastError))
        state.isWaitingForShizuku -> context.getString(R.string.hotspot_waiting_shizuku)
        state.status == UiStatus.LOADING ->
            context.getString(if (isStopping) R.string.hotspot_stopping else R.string.hotspot_starting)

        state.status == UiStatus.CONNECTED -> context.getString(
            R.string.hotspot_notification_on,
            state.clientCount,
            Traffic.format(state.traffic.down),
            Traffic.format(state.traffic.up),
        )

        else -> context.getString(R.string.hotspot_off)
    }

    private fun stopAction(): Notification.Action = Notification.Action.Builder(
        null,
        context.getString(R.string.hotspot_stop),
        PendingIntent.getService(
            context,
            1,
            Intent(context, SessionService::class.java).setAction(SessionService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        ),
    ).build()

    private fun createChannel() {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.hotspot_title), NotificationManager.IMPORTANCE_LOW)
        )
    }

    private companion object {
        const val CHANNEL_ID = "neko-hotspot"
    }
}
