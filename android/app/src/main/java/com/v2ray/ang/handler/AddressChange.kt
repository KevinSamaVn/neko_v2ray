package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.SpoofSni
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.util.Utils

/** Gives several servers another address in one go. */
object AddressChange {

    data class Candidate(val guid: String, val name: String, val address: String, val type: String, val group: String, val isMain: Boolean)

    private val DOMAIN = Regex("^([a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?\\.)+[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$", RegexOption.IGNORE_CASE)
    private val DIGITS_AND_DOTS = Regex("[0-9.]+")

    /** The address to store for what the user typed, or null when it is neither a domain nor an IP address. */
    fun parse(input: String): String? {
        val text = input.trim().removeSuffix(".")
        if (text.startsWith("[") && !text.endsWith("]")) return null
        val bare = text.removeSurrounding("[", "]")
        return when {
            bare.isEmpty() || bare.length > 253 -> null
            Utils.isPureIpAddress(bare) -> bare
            // A mistyped IPv4 address, not a domain.
            DIGITS_AND_DOTS.matches(bare) -> null
            text == bare && DOMAIN.matches(bare) -> bare
            else -> null
        }
    }

    /** VLESS over WebSocket with TLS, the kind whose address is changed most. */
    fun isMain(profile: ProfileItem) = profile.configType == EConfigType.VLESS &&
        profile.network == NetworkType.WS.type && profile.security == AppConfig.TLS

    fun canChange(profile: ProfileItem) =
        !profile.configType.isComplexType() && profile.configType != EConfigType.CUSTOM_OUTBOUND && !profile.server.isNullOrBlank()

    /** Puts [address] into [profile] and keeps the name the server is asked for in TLS. */
    fun apply(profile: ProfileItem, address: String) {
        val before = profile.server.orEmpty().trim()
        // Without an SNI the old address was sent as the name, which the new one may not answer to.
        if (profile.security == AppConfig.TLS && profile.sni.isNullOrBlank() &&
            !SpoofSni.isDomain(profile.host.nullIfBlank()) && SpoofSni.isDomain(before)
        ) profile.sni = before
        profile.server = address
        if (profile.spoof.isNullOrBlank()) profile.spoofMethod = null
        profile.description = AngConfigManager.generateDescription(profile)
    }

    /** Every server whose address can be changed, [isMain] ones first. Reads the storage. */
    fun candidates(): List<Candidate> {
        val groups = MmkvManager.decodeSubscriptions().associate { it.guid to it.subscription.remarks }
        return MmkvManager.decodeAllServerList().distinct().mapNotNull { guid ->
            val profile = MmkvManager.decodeServerConfig(guid)?.takeIf(::canChange) ?: return@mapNotNull null
            Candidate(
                guid = guid,
                name = profile.remarks,
                address = profile.server.orEmpty(),
                type = listOfNotNull(profile.configType.name, profile.network.nullIfBlank(), profile.security.nullIfBlank())
                    .joinToString(" / ").uppercase(),
                group = groups[profile.subscriptionId].orEmpty(),
                isMain = isMain(profile)
            )
        }.sortedBy { !it.isMain }
    }

    /** Stores [address] in the servers [guids] and returns how many were changed. */
    fun save(guids: Collection<String>, address: String): Int {
        val changed = guids.filter { guid ->
            val profile = MmkvManager.decodeServerConfig(guid)?.takeIf(::canChange) ?: return@filter false
            apply(profile, address)
            MmkvManager.encodeServerConfig(guid, profile)
            true
        }
        // The times were measured on the old address.
        MmkvManager.clearAllTestDelayResults(changed)
        return changed.size
    }
}
