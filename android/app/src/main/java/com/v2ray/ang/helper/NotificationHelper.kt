package com.v2ray.ang.helper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.enums.NotificationChannelType
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.main.MainActivity
import com.v2ray.ang.util.LogUtil
import kotlin.concurrent.thread

/**
 * Unified notification helper for different notification channels.
 * Supports both regular notifications and foreground service notifications.
 *
 * Performance: NotificationManager is cached. Builder is created once per update.
 * Safe for high-frequency updates (100+ times/second).
 */
object NotificationHelper {

    /** News leave by themselves after this long. */
    const val NEWS_MS = 30_000L
    private const val HEARD_WITHIN_MS = 2000L

    /** Of the first 1.0.10, with other sounds. */
    private val OLD_CHANNELS = listOf("auto_connect_channel", "auto_disconnect_channel", "new_servers_channel")

    // Cached instances for performance
    private var cachedNotificationManager: NotificationManager? = null
    private val builderCache = mutableMapOf<Int, NotificationCompat.Builder>()

    /**
     * Notify with a regular notification (non-foreground).
     *
     * @param channelType The notification channel type (defines channelId, notificationId, etc.)
     * @param context The context for building the notification
     * @param title The notification title
     * @param content The notification content text
     */
    fun notify(
        channelType: NotificationChannelType,
        context: Context,
        title: String,
        content: String,
        onTap: PendingIntent? = null
    ) {
        ensureChannelCreated(channelType, context)
        val notificationManager = getNotificationManager(context)
        val builder = buildNotificationBuilder(channelType, context, title, content).apply { onTap?.let(::setContentIntent) }
        val isNew = isNew(channelType, context)
        notificationManager.notify(channelType.notificationId, builder.build())
        if (isNew) ensureHeard(channelType, context)
    }

    /**
     * Update an existing notification's content.
     * Optimized for high-frequency updates (100+/sec).
     * Reuses cached Builder to minimize allocation overhead.
     *
     * @param channelType The notification channel type
     * @param context The context
     * @param content The new content text
     */
    fun updateNotification(
        channelType: NotificationChannelType,
        context: Context,
        title: String,
        content: String
    ) {
        val notificationManager = getNotificationManager(context)

        // Get or create builder from cache
        val builder = builderCache.getOrPut(channelType.notificationId) {
            buildNotificationBuilder(channelType, context, title, content)
        }

        // Update only the content text (fast operation)
        builder.setContentText(content)
        if (channelType.isNews) builder.setStyle(NotificationCompat.BigTextStyle().bigText(content))
        notificationManager.notify(channelType.notificationId, builder.build())
    }

    /**
     * Start a foreground service with a notification.
     *
     * @param service The service to set as foreground
     * @param channelType The notification channel type
     * @param title The notification title
     * @param content The notification content text
     * @param action An optional action retained when the notification is updated
     */
    fun startForeground(
        service: Service,
        channelType: NotificationChannelType,
        title: String,
        content: String,
        action: NotificationCompat.Action? = null
    ) {
        ensureChannelCreated(channelType, service)
        val builder = buildNotificationBuilder(channelType, service, title, content, action)
        builderCache[channelType.notificationId] = builder
        val isNew = isNew(channelType, service)
        service.startForeground(channelType.notificationId, builder.build())
        if (isNew) ensureHeard(channelType, service)
    }

    /**
     * Stop the foreground notification for a service.
     *
     * @param service The service to stop foreground on
     */
    fun stopForeground(service: Service) {
        service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
    }

    /**
     * Cancel a notification and clean up cached builder.
     *
     * @param channelType The notification channel type
     * @param context The context
     */
    fun cancel(
        channelType: NotificationChannelType,
        context: Context
    ) {
        getNotificationManager(context).cancel(channelType.notificationId)
        builderCache.remove(channelType.notificationId)  // Clean up cache
    }

    // ====== Private helper methods ======

    private fun getNotificationManager(context: Context): NotificationManager {
        if (cachedNotificationManager == null) {
            cachedNotificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        }
        return cachedNotificationManager!!
    }

    private fun ensureChannelCreated(channelType: NotificationChannelType, context: Context) {
        if (channelType.isNews && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) OLD_CHANNELS.forEach(getNotificationManager(context)::deleteNotificationChannel)
        ensureNotificationChannel(
            context = context,
            channelId = channelType.channelId,
            channelNameRes = channelType.channelNameRes,
            importance = if (channelType.isNews) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW,
        ) {
            if (channelType.isNews) setSound(soundUri(context), Notification.AUDIO_ATTRIBUTES_DEFAULT)
        }
    }

    /** By name: the number of a resource changes with every version, but Android keeps the address. */
    private fun soundUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/raw/${context.resources.getResourceEntryName(R.raw.neko_notice)}")

    private fun hasSound() = MmkvManager.decodeSettingsBool(AppConfig.PREF_SOUND_EFFECTS, true)

    /** Android sounds only for the first of several with the same number. */
    private fun isNew(channelType: NotificationChannelType, context: Context) = channelType.isNews &&
        runCatching { getNotificationManager(context).activeNotifications.none { it.id == channelType.notificationId } }.getOrDefault(true)

    /**
     * Some makers (Oppo, realme, Xiaomi) keep the notifications of new apps silent until the user finds the switch. When
     * Android has not played the sound, the app does, by the volume and the quiet times of notifications.
     */
    private fun ensureHeard(channelType: NotificationChannelType, context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !hasSound()) return
        val app = context.applicationContext
        thread {
            try {
                val manager = getNotificationManager(app)
                val channel = manager.getNotificationChannel(channelType.channelId)
                if (!manager.areNotificationsEnabled() || channel == null || channel.importance == NotificationManager.IMPORTANCE_NONE) return@thread
                // What the user has chosen stays.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && channel.hasUserSetImportance() && channel.importance < NotificationManager.IMPORTANCE_DEFAULT) return@thread
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && channel.hasUserSetSound()) return@thread
                val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val until = SystemClock.elapsedRealtime() + HEARD_WITHIN_MS
                while (SystemClock.elapsedRealtime() < until) {
                    if (audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION }) return@thread
                    Thread.sleep(40)
                }
                LogUtil.i(AppConfig.TAG, "Notification: Android kept silent, the app plays the sound")
                val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                val player = MediaPlayer.create(app, R.raw.neko_notice, attributes, audio.generateAudioSessionId()) ?: return@thread
                player.start()
                Thread.sleep(player.duration + 300L)
                player.release()
            } catch (e: Exception) {
                LogUtil.w(AppConfig.TAG, "Notification: no sound", e)
            }
        }
    }

    /**
     * Creates a channel or updates only its localized name.
     *
     * Android lets apps rename an existing channel, while its behavior remains under user control.
     */
    internal fun ensureNotificationChannel(
        context: Context,
        channelId: String,
        @StringRes channelNameRes: Int,
        importance: Int,
        configureNewChannel: NotificationChannel.() -> Unit = {},
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val localizedName = AppLocaleManager.localizedContext(context).getString(channelNameRes)
        val existingChannel = notificationManager.getNotificationChannel(channelId)
        if (existingChannel == null) {
            NotificationChannel(channelId, localizedName, importance)
                .apply {
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    configureNewChannel()
                }
                .also(notificationManager::createNotificationChannel)
        } else if (existingChannel.name.toString() != localizedName) {
            existingChannel.name = localizedName
            notificationManager.createNotificationChannel(existingChannel)
        }
    }

    private fun buildNotificationBuilder(
        channelType: NotificationChannelType,
        context: Context,
        title: String,
        content: String,
        action: NotificationCompat.Action? = null
    ): NotificationCompat.Builder {
        val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            channelType.channelId
        } else {
            ""
        }

        val displayTitle = title.ifEmpty { context.getString(R.string.app_name) }
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_name)
            .setContentTitle(displayTitle)
            .setContentText(content)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .apply {
                action?.let(::addAction)
                if (!channelType.isNews) return@apply
                setPriority(NotificationCompat.PRIORITY_HIGH)
                setCategory(NotificationCompat.CATEGORY_STATUS)
                setStyle(NotificationCompat.BigTextStyle().bigText(content))
                setAutoCancel(true)
                setTimeoutAfter(NEWS_MS)
                setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                if (hasSound()) setSound(soundUri(context)) else setSilent(true)
                val open = Intent(context, MainActivity::class.java)
                setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
    }
}
