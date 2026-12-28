package com.v2ray.ang.core

import com.google.gson.JsonObject
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig.OutboundBean.StreamSettingsBean
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil

/**
 * Spoof SNI: the core first sends a decoy TLS ClientHello naming another domain, with a TTL too low
 * to reach the server, and the kernel then retransmits the same bytes with the real ClientHello.
 *
 * Only the "decoy222" method is generated. The other methods of the core inject packets through raw
 * sockets, which an Android app cannot open.
 */
object SpoofSni {

    const val METHOD_DECOY222 = "decoy222"
    private const val METHOD_LOW_TTL = "low-ttl"

    /** Stored instead of a method when the user switched off what [isPreset] would switch on. */
    const val METHOD_OFF = "off"

    /**
     * Servers with this address get a decoy without being asked: this very domain, with [PRESET_TTL].
     * Like every TTL given here it is only tried first. Where it does not work the core measures one.
     */
    const val PRESET_DOMAIN = "www.speedtest.net"
    const val PRESET_TTL = 1

    private val TTL_RANGE = 1..255
    private val DOMAIN = Regex("^([a-z0-9_]([a-z0-9_-]*[a-z0-9_])?\\.)+[a-z]([a-z0-9-]*[a-z0-9])?$", RegexOption.IGNORE_CASE)

    /** Transports whose TLS runs directly on a TCP connection. */
    private val TCP_NETWORKS = setOf(
        NetworkType.TCP.type,
        "raw",
        NetworkType.WS.type,
        NetworkType.HTTP_UPGRADE.type,
        NetworkType.XHTTP.type,
        NetworkType.HTTP.type,
        NetworkType.H2.type,
        NetworkType.GRPC.type
    )

    enum class Problem { BAD_DOMAIN, SAME_AS_SNI, NEEDS_SNI, NEEDS_TCP, HAS_TCP_MASK, BAD_TTL }

    fun isDomain(value: String?): Boolean = value != null && value.length <= 253 && DOMAIN.matches(value)

    /** The TTL applies to these methods only; the core refuses it for the others. */
    private fun methodUsesTtl(method: String?) = method == METHOD_DECOY222 || method == METHOD_LOW_TTL

    /** Fills the spoof fields of [config] from share-link values. */
    fun read(config: ProfileItem, spoof: String?, method: String?, count: String?, ttl: String?) {
        val domain = spoof?.trim().nullIfBlank()
        config.spoof = domain
        config.spoofMethod = if (domain == null) null else method.nullIfBlank()
        config.spoofCount = if (domain == null) null else count?.toIntOrNull()?.takeIf { it > 0 }
        config.spoofTtl = if (domain == null) null else ttl?.toIntOrNull()?.takeIf { it in TTL_RANGE }
    }

    /** Says why [spoof] cannot be used on this connection, or null when it can. */
    fun findProblem(
        spoof: String,
        serverName: String?,
        network: String?,
        alpn: List<String>?,
        finalMask: Any?,
        ttl: Int?
    ): Problem? = when {
        !isDomain(spoof) -> Problem.BAD_DOMAIN
        !isDomain(serverName) -> Problem.NEEDS_SNI
        spoof.equals(serverName, ignoreCase = true) -> Problem.SAME_AS_SNI
        network.nullIfBlank() ?: NetworkType.TCP.type !in TCP_NETWORKS -> Problem.NEEDS_TCP
        alpn == listOf("h3") -> Problem.NEEDS_TCP
        hasTcpMask(finalMask) -> Problem.HAS_TCP_MASK
        ttl != null && ttl !in TTL_RANGE -> Problem.BAD_TTL
        else -> null
    }

    private fun hasPresetAddress(profile: ProfileItem) =
        profile.server?.trim()?.removeSuffix(".").equals(PRESET_DOMAIN, ignoreCase = true)

    /** Whether [profile] has no decoy of its own and gets the one for [PRESET_DOMAIN]. */
    fun isPreset(profile: ProfileItem): Boolean =
        profile.security == AppConfig.TLS && profile.spoof.isNullOrBlank() && profile.spoofMethod != METHOD_OFF &&
            hasPresetAddress(profile) && findProblem(profile, PRESET_DOMAIN, PRESET_TTL) == null

    /** The phone's Linux version, and whether the core has to test it before each new network. It decides by itself. */
    val kernel: Pair<String, Boolean> by lazy {
        val version = System.getProperty("os.version").orEmpty().takeWhile { it.isDigit() || it == '.' }
        version to isOldKernel(version)
    }

    /** Linux before 4.17 may send a copy of the decoy, which then can no longer be swapped. */
    fun isOldKernel(version: String): Boolean {
        val (major, minor) = (version.split('.').map { it.toIntOrNull() ?: 0 } + listOf(0, 0))
        return major < 4 || major == 4 && minor < 17
    }

    /** Whether [apply] would add a decoy, as far as the profile alone tells. */
    fun isUsed(profile: ProfileItem, auto: Boolean): Boolean = profile.security == AppConfig.TLS && (
        !profile.spoof.isNullOrBlank() || isPreset(profile) ||
            auto && profile.spoofMethod != METHOD_OFF && profile.server?.trim()?.removeSuffix(".").let { isDomain(it) && findProblem(profile, it.orEmpty(), null) == null }
        )

    /** Checks a profile as the server editor is about to save it. */
    fun findProblem(profile: ProfileItem): Problem? {
        val spoof = profile.spoof.nullIfBlank() ?: return null
        if (profile.security != AppConfig.TLS) return null
        return findProblem(profile, spoof, profile.spoofTtl)
    }

    private fun findProblem(profile: ProfileItem, spoof: String, ttl: Int?): Problem? {
        val serverName = profile.sni.nullIfBlank() ?: profile.host.nullIfBlank()?.takeIf(::isDomain) ?: profile.server
        return findProblem(
            spoof, serverName, profile.network, splitAlpn(profile.alpn),
            profile.finalMask.nullIfBlank()?.let(JsonUtil::parseString), ttl
        )
    }

    /**
     * Adds the decoy to the TLS settings of [stream].
     *
     * The profile's own decoy domain wins. With [auto] on, a profile without one that connects to a
     * domain other than its SNI uses that domain; [PRESET_DOMAIN] does so with [auto] off too.
     * A connection the decoy cannot run on is left as is.
     */
    fun apply(stream: StreamSettingsBean, profile: ProfileItem, auto: Boolean) {
        if (stream.security != AppConfig.TLS) return
        val tls = stream.tlsSettings ?: return
        val own = profile.spoof?.trim().nullIfBlank()
        if (own == null && profile.spoofMethod == METHOD_OFF) return
        val preset = own == null && hasPresetAddress(profile)
        val spoof = own
            ?: profile.server?.trim()?.removeSuffix(".")?.lowercase()?.takeIf { (auto || preset) && isDomain(it) }
            ?: return
        val ttl = if (preset) PRESET_TTL
        else profile.spoofTtl.takeIf { own != null && methodUsesTtl(profile.spoofMethod ?: METHOD_DECOY222) }
        val problem = findProblem(spoof, tls.serverName, stream.network, tls.alpn, stream.finalmask, ttl)
        if (problem != null) {
            if (own != null) LogUtil.w(AppConfig.TAG, "Spoof SNI is not applied to '${profile.remarks}': $problem")
            return
        }
        tls.spoof = spoof
        tls.spoofMethod = METHOD_DECOY222
        tls.spoofTTL = ttl
    }

    fun clear(stream: StreamSettingsBean?) {
        val tls = stream?.tlsSettings ?: return
        tls.spoof = null
        tls.spoofMethod = null
        tls.spoofTTL = null
    }

    private fun splitAlpn(alpn: String?): List<String>? =
        alpn?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }

    private fun hasTcpMask(finalMask: Any?): Boolean {
        val json = when (finalMask) {
            null -> return false
            is JsonObject -> finalMask
            else -> JsonUtil.parseString(JsonUtil.toJson(finalMask)) as? JsonObject ?: return false
        }
        val tcp = json.get("tcp") ?: return false
        return tcp.isJsonArray && tcp.asJsonArray.size() > 0
    }
}
