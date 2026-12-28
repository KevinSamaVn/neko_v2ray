package com.v2ray.ang.dto

/** What the portal answers. [plans] is null while it cannot tell them, which is not "no plans". */
data class PortalAnswer(
    val token: String? = null,
    val user: PortalUser? = null,
    val plans: List<PortalPlan>? = null,
    val ended: List<EndedPlan>? = null,
    val orders: List<PortalOrder>? = null,
    val more: Boolean = false,
    val order: PortalOrder? = null,
    val backup: PortalBackup? = null,
    val backups: List<PortalBackup>? = null,
    val need_otp: Boolean = false,
    val login: Boolean = false,
    val error: String? = null,
)

/** One of the two backups of the account; [at] in seconds, which is also its name. [data] is the ZIP file in Base64, when asked for. */
data class PortalBackup(val at: Long = 0, val size: Int = 0, val device: String? = null, val data: String? = null)

data class PortalUser(val username: String? = null, val name: String? = null, val avatar: PortalAvatar? = null)

/**
 * [seed] draws the pixel cat. [image] names the picture the user chose instead, which lies at [link]; it changes
 * with the picture. [cat] is the seed everyone starts with.
 */
data class PortalAvatar(val seed: String? = null, val image: String? = null, val link: String? = null, val cat: String? = null)

/** A plan the app cannot use, and [why]: expired, disabled, gone or empty (the order holds no UUID). */
data class EndedPlan(val name: String? = null, val why: String? = null)

/** A plan of the account that still runs. Its [id] stays when the UUID is replaced. [groups] is null on a website that is not yet updated. */
data class PortalPlan(
    val id: String? = null,
    val name: String? = null,
    val url: String? = null,
    val expires: Long = 0,
    val used: Long = 0,
    val quota: Long = 0,
    val groups: List<ConfigGroup>? = null,
)

/** An order as the website shows it. The fields from [ends] on come only with a single order. Times are as the shop wrote them. */
data class PortalOrder(
    val id: Int = 0,
    val trans_id: String? = null,
    val product: String? = null,
    val plan: String? = null,
    val quantity: Int = 0,
    val amount: Double = 0.0,
    val status: String? = null,
    val created: String? = null,
    val completed: String? = null,
    val renewed: Int = 0,
    val alerts: List<OrderAlert>? = null,
    val ends: String? = null,
    val lifetime: Boolean = false,
    val keys: List<OrderKey>? = null,
    val texts: List<String>? = null,
    val renewals: List<OrderRenewal>? = null,
)

/** [kind] is expire, with [left] seconds, or data, with [pct] used. [level] 2 means it is over. */
data class OrderAlert(val kind: String? = null, val level: Int = 0, val left: Long = 0, val pct: Int = 0)

/** A UUID of an order. [status] is the one of the panel, or "gone", or "busy" while the panel does not answer. */
data class OrderKey(
    val uuid: String? = null,
    val url: String? = null,
    val count: Int = 0,
    val groups: List<ConfigGroup>? = null,
    val region: String? = null,
    val tier: String? = null,
    val status: String? = null,
    val days: Int = 0,
    val expires: Long = 0,
    val used: Long = 0,
    val quota: Long = 0,
)

/** Servers of one mobile plan, with a subscription link of their own. */
data class ConfigGroup(val key: String? = null, val label: String? = null, val count: Int = 0, val url: String? = null)

data class OrderRenewal(
    val trans_id: String? = null,
    val uuid8: String? = null,
    val days: Int = 0,
    val kind: String? = null,
    val amount: Double = 0.0,
    val status: String? = null,
    val refunded: Boolean = false,
    val at: String? = null,
    val expires: String? = null,
)
