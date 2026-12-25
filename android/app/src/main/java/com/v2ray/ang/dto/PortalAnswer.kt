package com.v2ray.ang.dto

/** What the portal answers. [plans] is null while it cannot tell them, which is not "no plans". */
data class PortalAnswer(
    val token: String? = null,
    val user: PortalUser? = null,
    val plans: List<PortalPlan>? = null,
    val ended: List<EndedPlan>? = null,
    val need_otp: Boolean = false,
    val login: Boolean = false,
    val error: String? = null,
)

data class PortalUser(val username: String? = null, val name: String? = null, val avatar: PortalAvatar? = null)

/** [seed] draws the pixel cat. [image] names the picture the user chose instead; it changes with the picture. */
data class PortalAvatar(val seed: String? = null, val image: String? = null)

/** A plan the app cannot use, and [why]: expired, disabled, gone or empty (the order holds no UUID). */
data class EndedPlan(val name: String? = null, val why: String? = null)

/** A plan of the account that still runs. Its [id] stays when the UUID is replaced. */
data class PortalPlan(
    val id: String? = null,
    val name: String? = null,
    val url: String? = null,
    val expires: Long = 0,
    val used: Long = 0,
    val quota: Long = 0,
)
