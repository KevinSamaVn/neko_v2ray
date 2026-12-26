package com.v2ray.ang.dto

data class GroupMapItem(
    var id: String,
    var remarks: String,
    val info: SubscriptionSummary? = null,
)

/** What the main screen tells about a subscription below its tab. */
data class SubscriptionSummary(
    /** Host whose icon stands for the subscription; empty without a link. */
    val host: String,
    /** Website as shown, and the link behind it. */
    val website: String,
    val websiteUrl: String?,
    val used: Long,
    /** 0 means no limit, -1 not told. */
    val total: Long,
    /** Unix seconds; 0 means the time has not started to run, -1 not told. */
    val expire: Long,
    /** False when the site sent no account data at all. */
    val hasUsage: Boolean,
)
