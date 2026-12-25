package com.v2ray.ang.handler

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.EndedPlan
import com.v2ray.ang.dto.PortalAnswer
import com.v2ray.ang.dto.PortalAvatar
import com.v2ray.ang.dto.PortalPlan
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The customer account of you.nekovpn.org, whose running plans are kept as subscriptions of the app.
 * Optional: subscriptions the user added stay theirs, also when one of them turns out to be a plan.
 */
object NekoAccount {
    /** [ended] is set when the user has to sign in again; the plans stay until then. */
    data class State(
        val user: String,
        val name: String,
        val synced: Long,
        val ended: Boolean,
        val problem: Problem? = null,
        val avatar: Avatar? = null,
        val unusable: List<EndedPlan> = emptyList(),
    )

    /** The cat of [seed], or the picture in [file]. */
    data class Avatar(val seed: String, val file: File? = null)

    /** Either a text of the portal or one of the app. */
    data class Problem(val text: String? = null, @StringRes val res: Int = 0)

    sealed interface Outcome {
        /** [problem] is set when the plans could not all be fetched; the next sync tries again. */
        data class Done(val plans: Int, val added: Int, val gone: Int, val problem: Problem? = null) : Outcome
        data object NeedOtp : Outcome
        data class Failed(val problem: Problem) : Outcome
    }

    internal class Changes(val remove: List<String>, val save: List<SubscriptionCache>, val fetch: List<SubscriptionCache>, val unusable: Boolean)

    private const val USER = "user"
    private const val NAME = "name"
    private const val TOKEN = "token"
    private const val SYNCED = "synced"
    private const val SEED = "seed"
    private const val IMAGE = "image"
    private const val UNUSABLE = "unusable"
    private const val SYNC_EVERY = 10 * 60_000L
    private const val RETRY_AFTER = 60_000L

    // Not in MMKV, whose files are part of the backups the user shares.
    private val prefs: SharedPreferences by lazy {
        AngApplication.application.getSharedPreferences("neko_account", Context.MODE_PRIVATE)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    @Volatile
    private var nextSync = 0L

    private val _state by lazy { MutableStateFlow(load()) }
    val state: StateFlow<State?> by lazy { _state.asStateFlow() }

    /** Grows with every change to the subscriptions, so that an open screen shows them. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun load(): State? {
        val user = prefs.getString(USER, null) ?: return null
        return State(
            user = user,
            name = prefs.getString(NAME, null) ?: user,
            synced = prefs.getLong(SYNCED, 0),
            ended = prefs.getString(TOKEN, null) == null,
            avatar = prefs.getString(SEED, null)?.let { seed -> Avatar(seed, prefs.getString(IMAGE, null)?.let(::pictureFile)?.takeIf(File::exists)) },
            unusable = prefs.getString(UNUSABLE, null)
                ?.let { runCatching { JsonUtil.fromJson(it, Array<EndedPlan>::class.java)?.toList() }.getOrNull() }.orEmpty(),
        )
    }

    private fun pictureFile(image: String) = File(AngApplication.application.filesDir, "neko_avatar_${image.filter(Char::isLetterOrDigit)}")

    private fun forgetPictures(except: File? = null) {
        AngApplication.application.filesDir.listFiles { file -> file.name.startsWith("neko_avatar_") && file != except }?.forEach(File::delete)
    }

    /** Fetched once per picture. Without it the cat is shown, and the next sync tries again. */
    private fun followAvatar(avatar: PortalAvatar?) {
        val seed = avatar?.seed ?: return
        val image = avatar.image?.ifBlank { null }
        prefs.edit(commit = true) {
            putString(SEED, seed)
            putString(IMAGE, image)
        }
        val file = image?.let(::pictureFile)
        forgetPictures(except = file)
        if (file == null || file.exists()) return
        val token = prefs.getString(TOKEN, null)?.let(TokenVault::open) ?: return
        runCatching { NekoPortal.picture(token)?.let(file::writeBytes) }.onFailure { file.delete() }
    }

    suspend fun signIn(user: String, password: String, otp: String): Outcome = working {
        val body = mapOf("username" to user, "password" to password, "otp" to otp, "device" to "${Build.MANUFACTURER} ${Build.MODEL}".take(60))
        val reply = NekoPortal.ask("login", body = body)
        val token = reply.answer.token
        when {
            reply.kind == NekoPortal.Kind.NeedOtp && otp.isEmpty() -> Outcome.NeedOtp
            reply.kind != NekoPortal.Kind.Ok || token.isNullOrEmpty() -> Outcome.Failed(problemOf(reply))
            else -> {
                val name = reply.answer.user?.username ?: user
                if (_state.value?.user.let { it != null && it != name }) follow(emptyList())
                prefs.edit(commit = true) {
                    clear()
                    putString(USER, name)
                    putString(NAME, reply.answer.user?.name?.ifBlank { null } ?: name)
                    putString(TOKEN, TokenVault.seal(token))
                }
                _state.value = load()
                follow(reply.answer)
            }
        }
    }

    suspend fun sync(): Outcome = working { syncNow() }

    /** For whenever the app comes to the front. */
    fun syncIfOld() {
        if (_state.value?.ended != false || SystemClock.elapsedRealtime() < nextSync) return
        nextSync = SystemClock.elapsedRealtime() + RETRY_AFTER
        scope.launch { sync() }
    }

    /** Works without the portal, except for ending the sessions of the other devices. */
    suspend fun signOut(everywhere: Boolean): Problem? {
        val outcome = working {
            val token = prefs.getString(TOKEN, null)?.let(TokenVault::open)
            if (token != null) {
                val reply = NekoPortal.ask(if (everywhere) "logout-all" else "logout", token, emptyMap())
                if (everywhere && reply.kind != NekoPortal.Kind.Ok && reply.kind != NekoPortal.Kind.SignedOut) {
                    return@working Outcome.Failed(problemOf(reply))
                }
            }
            val done = follow(emptyList())
            prefs.edit(commit = true) { clear() }
            forgetPictures()
            _state.value = null
            done
        }
        return (outcome as? Outcome.Failed)?.problem
    }

    private suspend fun working(block: () -> Outcome): Outcome = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                block()
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Neko account failed", e)
                Outcome.Failed(Problem(res = R.string.toast_failure))
            }
        }
    }

    private fun syncNow(): Outcome {
        nextSync = SystemClock.elapsedRealtime() + RETRY_AFTER
        val token = prefs.getString(TOKEN, null)?.let(TokenVault::open) ?: return signedOut()
        val reply = NekoPortal.ask("sync", token)
        return when (reply.kind) {
            NekoPortal.Kind.Ok -> follow(reply.answer)
            NekoPortal.Kind.SignedOut -> signedOut()
            else -> problemOf(reply).let { problem ->
                _state.update { it?.copy(problem = problem) }
                Outcome.Failed(problem)
            }
        }
    }

    private fun signedOut(): Outcome {
        prefs.edit(commit = true) { remove(TOKEN) }
        _state.value = load()
        return Outcome.Failed(Problem(res = R.string.account_ended))
    }

    private fun problemOf(reply: NekoPortal.Reply) = reply.answer.error?.ifBlank { null }?.let { Problem(text = it) }
        ?: Problem(res = R.string.account_unreachable)

    /** Nothing is taken away when the portal could not tell the plans. */
    private fun follow(answer: PortalAnswer): Outcome {
        val done = answer.plans?.let(::follow) ?: Outcome.Done(0, 0, 0, Problem(res = R.string.account_busy))
        if (answer.plans != null) prefs.edit(commit = true) { putString(UNUSABLE, JsonUtil.toJson(answer.ended.orEmpty())) }
        followAvatar(answer.user?.avatar)
        if (done.problem == null) {
            prefs.edit(commit = true) { putLong(SYNCED, System.currentTimeMillis()) }
            nextSync = SystemClock.elapsedRealtime() + SYNC_EVERY
        }
        _state.value = load()?.copy(problem = done.problem)
        return done
    }

    private fun follow(plans: List<PortalPlan>): Outcome.Done {
        val used = inUse()
        val before = MmkvManager.decodeSubscriptions()
        val changes = match(before, plans)
        changes.remove.forEach(SettingsManager::removeSubscriptionWithDefault)
        changes.save.forEach { MmkvManager.encodeSubscription(it.guid, it.subscription) }
        // A plan the app could not take in is told, not passed over.
        var failed = changes.unusable
        changes.fetch.forEach { cache ->
            val usage = cache.subscription.usageInfo
            if (AngConfigManager.updateConfigViaSub(cache).failureCount > 0) failed = true
            // A link without usage headers has just wiped what the account knows.
            else if (cache.subscription.usageInfo == null) {
                cache.subscription.usageInfo = usage
                MmkvManager.encodeSubscription(cache.guid, cache.subscription)
            }
        }
        if (changes.remove.isNotEmpty() || changes.save.isNotEmpty()) {
            openPlanIfEmpty()
            _revision.update { it + 1 }
        }

        // A running VPN has to follow: a plan that is gone or has another UUID no longer lets it through.
        val now = inUse()
        when {
            used == null || used == now -> Unit
            now == null -> LauncherManager.stopService(AngApplication.application)
            else -> LauncherManager.restartService(AngApplication.application)
        }
        val added = changes.fetch.count { new -> new.subscription.lastUpdated > 0 && before.none { it.guid == new.guid } }
        return Outcome.Done(plans.size, added, changes.remove.size, if (failed) Problem(res = R.string.account_not_all) else null)
    }

    /** Someone who has just signed in should not come back to an empty tab next to the plans. */
    private fun openPlanIfEmpty() {
        val subscriptions = MmkvManager.decodeSubscriptions()
        val open = MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, "").orEmpty()
        if (open.isEmpty() && MmkvManager.decodeSettingsBool(AppConfig.PREF_GROUP_ALL_DISPLAY)) return
        val shown = subscriptions.find { it.guid == open } ?: subscriptions.firstOrNull() ?: return
        if (MmkvManager.decodeServerList(shown.guid).isNotEmpty()) return
        subscriptions.find { it.subscription.accountPlan != null && MmkvManager.decodeServerList(it.guid).isNotEmpty() }
            ?.let { MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, it.guid) }
    }

    private fun inUse(): ProfileItem? = MmkvManager.getSelectServer()?.let(MmkvManager::decodeServerConfig)?.copy(addedTime = 0)

    private fun bare(url: String) = url.substringBefore('#')

    /** What brings the subscriptions of the account in step with its plans. */
    internal fun match(
        subscriptions: List<SubscriptionCache>,
        plans: List<PortalPlan>,
        isValid: (String) -> Boolean = Utils::isValidSubUrl,
    ): Changes {
        val usable = plans.filter { !it.id.isNullOrBlank() && isValid(it.url.orEmpty()) }
        fun isKnown(sub: SubscriptionCache) = plans.any { it.id == sub.subscription.accountPlan }

        // A subscription with the address of a plan is that plan, whoever added it.
        val byPlan = usable.associateWith { plan ->
            subscriptions.find { it.subscription.accountPlan == plan.id }
                ?: subscriptions.find { bare(it.subscription.url) == bare(plan.url.orEmpty()) && !isKnown(it) }
        }
        val taken = byPlan.values.mapNotNull { it?.guid }.toSet()
        val left = subscriptions.filter { it.subscription.accountPlan != null && !isKnown(it) && it.guid !in taken }
        val (own, remove) = left.partition { it.subscription.accountOwn }
        val save = own.mapTo(mutableListOf()) { SubscriptionCache(it.guid, it.subscription.copy(accountPlan = null, accountOwn = false)) }
        val fetch = mutableListOf<SubscriptionCache>()
        byPlan.forEach { (plan, known) ->
            val url = plan.url.orEmpty()
            if (known == null) {
                val item = SubscriptionItem(remarks = plan.name?.ifBlank { null } ?: "Neko ${plan.id}", url = url, accountPlan = plan.id)
                item.usageInfo = usage(null, plan)
                SubscriptionCache(Utils.getUuid(), item).let { save += it; fetch += it }
                return@forEach
            }
            val old = known.subscription
            val item = old.copy(
                usageInfo = usage(old.usageInfo, plan),
                accountPlan = plan.id,
                accountOwn = old.accountOwn || old.accountPlan == null
            )
            // Kept as "never updated" until its servers came, so that a failure is tried again.
            if (bare(item.url) != bare(url)) {
                item.url = url
                item.lastUpdated = -1
            }
            val cache = SubscriptionCache(known.guid, item)
            if (item.lastUpdated <= 0) fetch += cache
            if (item != old) save += cache
        }
        return Changes(remove.map { it.guid }, save, fetch, usable.size < plans.size)
    }

    private fun usage(known: SubscriptionUsageInfo?, plan: PortalPlan) =
        (known ?: SubscriptionUsageInfo()).copy(upload = 0, download = plan.used, total = plan.quota, expire = plan.expires)
}
