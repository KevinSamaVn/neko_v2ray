package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.SpoofSni
import com.v2ray.ang.dto.entities.ProfileItem

/** What the user answered to the terms. Without a yes, Spoof SNI and servers behind certain addresses stay off. */
object Terms {
    enum class Answer { NONE, YES, NO }

    /** Parts of the addresses of TikTok, VNPT and Speedtest. */
    private val ADDRESSES = listOf("tiktok", "byteoversea", "ibytedtos", "ibyteimg", "ttwstatic", "muscdn", "vnpt", "vinaphone", "speedtest", "ookla")

    val answer: Answer get() = Answer.entries.getOrElse(MmkvManager.decodeSettingsInt(AppConfig.PREF_TERMS, 0)) { Answer.NONE }

    fun answer(accepted: Boolean) = MmkvManager.encodeSettings(AppConfig.PREF_TERMS, (if (accepted) Answer.YES else Answer.NO).ordinal)

    /** Someone who updated and has not opened the app since was not asked yet, and keeps what worked before. */
    val isRefused get() = answer == Answer.NO

    fun covers(address: String?) = address != null && ADDRESSES.any { address.contains(it, ignoreCase = true) }

    fun covers(profile: ProfileItem, autoSpoof: Boolean) = covers(profile.server) || SpoofSni.isUsed(profile, autoSpoof)

    /** For a configuration the user wrote, whose outbounds are not known one by one. */
    fun coversText(config: String) = covers(config) || Regex("\"spoof\"\\s*:\\s*\"[^\"]").containsMatchIn(config)
}
