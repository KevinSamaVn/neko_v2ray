package com.v2ray.ang.dto.entities

data class SubscriptionItem(
    var remarks: String = "",
    var url: String = "",
    var enabled: Boolean = true,
    val addedTime: Long = System.currentTimeMillis(),
    var lastUpdated: Long = -1,
    var autoUpdate: Boolean = false,
    var updateInterval: Long = 1440, // in minutes, default to 24 hours
    var prevProfile: String? = null,
    var nextProfile: String? = null,
    var filter: String? = null,
    var allowInsecureUrl: Boolean = false,
    var userAgent: String? = null,
    var requestHeaders: String? = null,
    var usageInfo: SubscriptionUsageInfo? = null,
    /** The plan of the Neko account this belongs to; null when the user added it. */
    val accountPlan: String? = null,
    /** The user had added it before the account was known, so it stays when the plan or the account goes. */
    val accountOwn: Boolean = false,
    /** Stands for the VLESS servers the link gave last, see SubscriptionMark. */
    var serversMark: String? = null,
)

