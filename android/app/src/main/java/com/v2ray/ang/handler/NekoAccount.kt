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
import com.v2ray.ang.enums.NotificationChannelType
import com.v2ray.ang.helper.NotificationHelper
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

    /** The cat of [seed], or the picture in [file], which came from [link]. [cat] is the one the account began with. */
    data class Avatar(val seed: String, val file: File? = null, val link: String? = null, val cat: String = seed)

    /** Either a text of the portal or one of the app. [isLost] when asking again may help. */
    data class Problem(val text: String? = null, @StringRes val res: Int = 0, val isLost: Boolean = false)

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
    private const val LINK = "link"
    private const val CAT = "cat"
    private const val BACKUPS = "backups"
    private const val TOLD = "told"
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
            avatar = prefs.getString(SEED, null)?.let { seed ->
                val file = prefs.getString(IMAGE, null)?.let(::pictureFile)?.takeIf(File::exists)
                Avatar(seed, file, prefs.getString(LINK, null), prefs.getString(CAT, null) ?: seed)
            },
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
            putString(LINK, avatar.link?.ifBlank { null })
            putString(CAT, avatar.cat?.ifBlank { null })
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

    /** [all] fetches the servers of every plan anew; otherwise only of those with another link. */
    suspend fun sync(all: Boolean = false): Outcome = working { syncNow(all) }

    /** The backups of the account that this install made or restored, by their time on the portal. */
    var backups: Set<Long>
        get() = prefs.getStringSet(BACKUPS, null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() }
        set(value) = prefs.edit(commit = true) { putStringSet(BACKUPS, value.mapTo(HashSet()) { it.toString() }) }

    /** The plans whose servers have changed since they were fetched. */
    private val _newServers = MutableStateFlow<List<String>>(emptyList())
    val newServers: StateFlow<List<String>> = _newServers.asStateFlow()

    /** Until the next look, which comes with the next sync. */
    fun laterNewServers() {
        _newServers.value = emptyList()
    }

    /** What has to be done from time to time, whether the app is open or not. */
    suspend fun lookAfter() {
        if (_state.value?.ended != false) return
        if (sync() is Outcome.Done) lookForNewServers()
        AccountBackup.makeIfDue()
    }

    /** The servers in use stay until the user agrees, so this only asks. */
    private suspend fun lookForNewServers() = withContext(Dispatchers.IO) {
        val changed = mutableListOf<Pair<String, String>>()
        MmkvManager.decodeSubscriptions().filter { it.subscription.accountPlan != null && it.subscription.lastUpdated > 0 }.forEach { known ->
            val mark = AngConfigManager.updateConfigViaSub(known, onlyMark = true).mark ?: return@forEach
            // Someone may have updated it meanwhile.
            val now = MmkvManager.decodeSubscription(known.guid) ?: return@forEach
            when (now.serversMark) {
                null -> MmkvManager.encodeSubscription(known.guid, now.copy(serversMark = mark))
                mark -> Unit
                else -> changed += now.remarks to mark
            }
        }
        _newServers.value = changed.map { it.first }
        val told = changed.joinToString { it.second }
        if (changed.isEmpty() || prefs.getString(TOLD, null) == told) return@withContext
        prefs.edit(commit = true) { putString(TOLD, told) }
        val context = AppLocaleManager.localizedContext(AngApplication.application)
        val names = changed.joinToString { it.first }
        NotificationHelper.notify(NotificationChannelType.NEW_SERVERS, context, context.getString(R.string.new_servers_title), context.getString(R.string.new_servers_text, names))
    }

    /** The answer of the portal to one more question, or why there is none. */
    suspend fun ask(path: String, body: Map<String, String>? = null): Pair<PortalAnswer?, Problem?> = withContext(Dispatchers.IO) {
        val token = prefs.getString(TOKEN, null)?.let(TokenVault::open) ?: return@withContext null to Problem(res = R.string.account_ended)
        val reply = NekoPortal.ask(path, token, body)
        if (reply.kind == NekoPortal.Kind.SignedOut) signedOut()
        if (reply.kind == NekoPortal.Kind.Ok) reply.answer to null else null to problemOf(reply)
    }

    /** Changes it on the website too. [kind] is url with a link, rand with the seed of a cat, or reset. */
    suspend fun setAvatar(kind: String, value: String): Problem? {
        val (answer, problem) = ask("avatar", mapOf("kind" to kind, "val" to value))
        if (answer == null) return problem
        val outcome = working {
            followAvatar(answer.user?.avatar)
            _state.value = load()
            Outcome.Done(0, 0, 0)
        }
        return (outcome as? Outcome.Failed)?.problem
    }

    /** For whenever the app comes to the front. */
    fun syncIfOld() {
        if (_state.value?.ended != false || SystemClock.elapsedRealtime() < nextSync) return
        nextSync = SystemClock.elapsedRealtime() + RETRY_AFTER
        AccountTask.schedule(AngApplication.application)
        scope.launch { lookAfter() }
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
            _newServers.value = emptyList()
            AccountBackup.forget()
            AccountTask.cancel(AngApplication.application)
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

    private fun syncNow(all: Boolean): Outcome {
        nextSync = SystemClock.elapsedRealtime() + RETRY_AFTER
        val token = prefs.getString(TOKEN, null)?.let(TokenVault::open) ?: return signedOut()
        val reply = NekoPortal.ask("sync", token)
        return when (reply.kind) {
            NekoPortal.Kind.Ok -> follow(reply.answer, all)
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
        // Told apart from no answer at all: the phone's network is fine then.
        ?: if (reply.code >= 400) Problem(text = AppLocaleManager.localizedContext(AngApplication.application).getString(R.string.account_web_error, reply.code), isLost = reply.code >= 500)
        else Problem(res = R.string.account_unreachable, isLost = true)

    /** Nothing is taken away when the portal could not tell the plans. */
    private fun follow(answer: PortalAnswer, all: Boolean = false): Outcome {
        val done = answer.plans?.let { follow(it, all) } ?: Outcome.Done(0, 0, 0, Problem(res = R.string.account_busy))
        if (answer.plans != null) prefs.edit(commit = true) { putString(UNUSABLE, JsonUtil.toJson(answer.ended.orEmpty())) }
        followAvatar(answer.user?.avatar)
        if (done.problem == null) {
            prefs.edit(commit = true) { putLong(SYNCED, System.currentTimeMillis()) }
            nextSync = SystemClock.elapsedRealtime() + SYNC_EVERY
        }
        _state.value = load()?.copy(problem = done.problem)
        return done
    }

    private fun follow(plans: List<PortalPlan>, all: Boolean = false): Outcome.Done {
        val used = inUse()
        val before = MmkvManager.decodeSubscriptions()
        val changes = match(before, plans)
        changes.save.forEach { MmkvManager.encodeSubscription(it.guid, it.subscription) }
        val fetch = if (!all) changes.fetch else MmkvManager.decodeSubscriptions().filter { it.subscription.accountPlan != null && it.guid !in changes.remove }
        val missing = fetch.filter { AngConfigManager.updateConfigViaSub(it).failureCount > 0 }
        // What replaces a subscription has to be there before it goes. Until then the next sync tries again.
        val remove = if (missing.isEmpty()) changes.remove else changes.remove.filter { guid ->
            val old = before.first { it.guid == guid }.subscription.accountPlan
            plans.none { it.id == old?.substringBefore('/') }
        }
        keepSelection(remove)
        remove.forEach(SettingsManager::removeSubscriptionWithDefault)
        if (all && missing.isEmpty()) _newServers.value = emptyList()
        if (remove.isNotEmpty() || changes.save.isNotEmpty() || fetch.isNotEmpty()) {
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
        // A plan the app could not take in is told, not passed over.
        val problem = if (changes.unusable || missing.isNotEmpty()) Problem(res = R.string.account_not_all) else null
        return Outcome.Done(plans.size, added, remove.size, problem)
    }

    /** The server in use may lie in a subscription that goes; the same one in another of the account takes its place. */
    private fun keepSelection(remove: List<String>) {
        val selected = MmkvManager.getSelectServer() ?: return
        val profile = MmkvManager.decodeServerConfig(selected)?.takeIf { it.subscriptionId in remove } ?: return
        val others = MmkvManager.decodeSubscriptions().filter { it.subscription.accountPlan != null && it.guid !in remove }
            .flatMap { MmkvManager.decodeServerList(it.guid) }
            .mapNotNull { guid -> MmkvManager.decodeServerConfig(guid)?.let { guid to it } }.toMap()
        ProfileReplacement.findSelectedReplacement(others, selected, profile)?.let(MmkvManager::setSelectServer)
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

    private fun inUse(): ProfileItem? = MmkvManager.getSelectServer()?.let(MmkvManager::decodeServerConfig)?.copy(addedTime = 0, subscriptionId = "")

    private fun bare(url: String) = url.substringBefore('#')

    /**
     * Every group of servers (TikTok, VNPT, Viettel) becomes a subscription of its own. A plan without any server
     * at the moment keeps what it had.
     */
    private fun byGroup(subscriptions: List<SubscriptionCache>, plan: PortalPlan): List<PortalPlan> {
        val groups = plan.groups ?: return listOf(plan)
        val known = subscriptions.mapNotNull { it.subscription.takeIf { sub -> sub.accountPlan?.startsWith("${plan.id}/") == true } }
        if (groups.isEmpty()) return known.map { plan.copy(id = it.accountPlan, url = it.url) }.ifEmpty { listOf(plan) }
        return groups.map { plan.copy(id = "${plan.id}/${it.key}", name = it.key?.uppercase(), url = it.url) }
    }

    /** What brings the subscriptions of the account in step with its plans. */
    internal fun match(
        subscriptions: List<SubscriptionCache>,
        plans: List<PortalPlan>,
        isValid: (String) -> Boolean = Utils::isValidSubUrl,
    ): Changes {
        val wanted = plans.filter { !it.id.isNullOrBlank() }.flatMap { byGroup(subscriptions, it) }
        val usable = wanted.filter { isValid(it.url.orEmpty()) }
        fun isKnown(sub: SubscriptionCache) = wanted.any { it.id == sub.subscription.accountPlan }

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
        val names = subscriptions.filterNot { it in remove }.mapTo(mutableSetOf()) { it.subscription.remarks }
        byPlan.forEach { (plan, known) ->
            val url = plan.url.orEmpty()
            if (known == null) {
                val base = plan.name?.ifBlank { null } ?: "Neko ${plan.id}"
                // Someone with two plans gets "TIKTOK" and "TIKTOK 2".
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first(names::add)
                val item = SubscriptionItem(remarks = name, url = url, accountPlan = plan.id)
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
        return Changes(remove.map { it.guid }, save, fetch, usable.size < wanted.size || wanted.isEmpty() && plans.isNotEmpty())
    }

    private fun usage(known: SubscriptionUsageInfo?, plan: PortalPlan) =
        (known ?: SubscriptionUsageInfo()).copy(upload = 0, download = plan.used, total = plan.quota, expire = plan.expires)
}
