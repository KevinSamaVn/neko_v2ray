package com.v2ray.ang.enums

import androidx.annotation.StringRes
import com.v2ray.ang.R

/**
 * Enum defining different notification channels.
 * Each channel has a unique channelId, notificationId, and display name.
 *
 * Android never lets an app change the sound of a channel, so another sound needs another channelId.
 */
enum class NotificationChannelType(
    val channelId: String,
    @StringRes val channelNameRes: Int,
    val notificationId: Int,
    /** News for the user, told with a sound and gone after a while. The others are silent. */
    val isNews: Boolean = false
) {
    SUBSCRIPTION_UPDATE(
        channelId = "subscription_update_channel",
        channelNameRes = R.string.notification_channel_subscription_updates,
        notificationId = 13
    ),
    CORE_TEST(
        channelId = "core_test_channel",
        channelNameRes = R.string.notification_channel_connection_checks,
        notificationId = 12
    ),
    AUTO_CONNECT(
        channelId = "auto_connect_2",
        channelNameRes = R.string.notification_channel_auto_connect,
        notificationId = 14,
        isNews = true
    ),
    AUTO_DISCONNECT(
        channelId = "auto_disconnect_2",
        channelNameRes = R.string.notification_channel_auto_disconnect,
        notificationId = 15,
        isNews = true
    ),
    NEW_SERVERS(
        channelId = "new_servers_2",
        channelNameRes = R.string.notification_channel_new_servers,
        notificationId = 16,
        isNews = true
    )
}
