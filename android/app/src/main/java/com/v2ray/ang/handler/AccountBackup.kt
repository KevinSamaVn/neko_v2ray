package com.v2ray.ang.handler

import android.content.Context
import android.os.Build
import android.util.Base64
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.PortalAnswer
import com.v2ray.ang.dto.PortalBackup
import com.v2ray.ang.handler.NekoAccount.Problem
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The two backups the portal keeps for the Neko account. Made every day by itself, but never over the backup of
 * another phone or of an earlier install: someone who has just signed in on a new phone still wants that one.
 */
object AccountBackup {
    private const val EVERY = 24 * 3600_000L

    /** The portal keeps and takes no more, see app-api.php. */
    private const val KEPT = 2
    private const val MAX_BYTES = 700_000L

    /** The web server in front of the portal may refuse requests of more than 16 KB. */
    private const val PIECE = 12_000
    private const val TRIES = 3
    private val lock = Mutex()

    /** Newest first. Null while unknown. */
    private val _list = MutableStateFlow<List<PortalBackup>?>(null)
    val list: StateFlow<List<PortalBackup>?> = _list.asStateFlow()

    val isAutomatic get() = MmkvManager.decodeSettingsBool(AppConfig.PREF_ACCOUNT_BACKUP, true)

    /** Whether this install made it, or has restored it. */
    fun isOwn(backup: PortalBackup) = backup.at in NekoAccount.backups

    internal fun isDue(list: List<PortalBackup>, own: Set<Long>, now: Long): Boolean {
        val last = list.filter { it.at in own }.maxOfOrNull { it.at } ?: return list.size < KEPT
        return now - last * 1000 >= EVERY
    }

    /** Which one goes when another comes: the older own one, else the oldest. 0 while there is room. */
    internal fun replaced(list: List<PortalBackup>, own: Set<Long>): Long =
        if (list.size < KEPT) 0 else (list.filter { it.at in own }.ifEmpty { list }).minOf { it.at }

    suspend fun look(): Problem? {
        val (answer, problem) = NekoAccount.ask("backup")
        return problem ?: take(answer)
    }

    fun forget() {
        _list.value = null
    }

    suspend fun makeIfDue() {
        if (!isAutomatic || MmkvManager.decodeAllServerList().isEmpty()) return
        // Asked only once a day, except while the backups of another phone are in the way.
        if (System.currentTimeMillis() - (NekoAccount.backups.maxOrNull() ?: 0) * 1000 < EVERY) return
        if (look() != null) return
        if (isDue(_list.value ?: return, NekoAccount.backups, System.currentTimeMillis())) make()?.let { LogUtil.w(AppConfig.TAG, "Account backup failed: ${it.text}") }
    }

    suspend fun make(): Problem? = withFile { file ->
        look()?.let { return@withFile it }
        if (!BackupArchive.write(app.cacheDir, file, withWebDav = false)) return@withFile Problem(res = R.string.toast_failure)
        if (file.length() > MAX_BYTES) return@withFile Problem(res = R.string.backup_too_large)
        val pieces = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP).chunked(PIECE)
        val upload = mapOf(
            "upload" to Utils.getUuid(), "parts" to pieces.size.toString(), "device" to "${Build.MANUFACTURER} ${Build.MODEL}".take(60),
            "over" to replaced(_list.value.orEmpty(), NekoAccount.backups).toString()
        )
        LogUtil.i(AppConfig.TAG, "Account backup: ${file.length()} bytes in ${pieces.size} parts")
        var last: PortalAnswer? = null
        pieces.forEachIndexed { part, piece ->
            // The portal takes the same part twice, for when only its answer was lost.
            for (attempt in 1..TRIES) {
                val (answer, problem) = NekoAccount.ask("backup", upload + mapOf("part" to part.toString(), "piece" to piece))
                last = answer
                if (answer != null) break
                if (attempt == TRIES || problem?.isLost != true) return@withFile problem
                delay(1000L * attempt)
            }
        }
        take(last)?.let { return@withFile it }
        _list.value?.firstOrNull()?.let { own(it.at) }
        null
    }

    suspend fun restore(backup: PortalBackup): Problem? = withFile { file ->
        val (answer, problem) = NekoAccount.ask("backup?data=1&at=${backup.at}")
        val data = answer?.backup?.data ?: return@withFile problem ?: Problem(res = R.string.backup_none)
        file.writeBytes(Base64.decode(data, Base64.DEFAULT))
        val webDav = MmkvManager.decodeWebDavConfig()
        if (!BackupArchive.restore(app, file)) return@withFile Problem(res = R.string.toast_failure)
        webDav?.let(MmkvManager::encodeWebDavConfig)
        own(backup.at)
        null
    }

    suspend fun delete(backup: PortalBackup): Problem? {
        val (answer, problem) = NekoAccount.ask("backup", mapOf("delete" to backup.at.toString()))
        if (answer == null) return problem
        // Without this the next day would bring it back.
        if (answer.backups?.isEmpty() == true) MmkvManager.encodeSettings(AppConfig.PREF_ACCOUNT_BACKUP, false)
        return take(answer)
    }

    private fun own(at: Long) {
        NekoAccount.backups = NekoAccount.backups.filterTo(HashSet()) { known -> _list.value?.any { it.at == known } == true } + at
    }

    /** A portal that does not tell a list still runs the first edition, which cannot take the parts. */
    private fun take(answer: PortalAnswer?): Problem? {
        _list.value = answer?.backups ?: return Problem(res = R.string.backup_old_portal)
        return null
    }

    private val app: Context get() = AngApplication.application

    private suspend fun withFile(work: suspend (File) -> Problem?): Problem? = withContext(Dispatchers.IO) {
        lock.withLock {
            val file = File.createTempFile("account_", ".zip", app.cacheDir)
            try {
                work(file)
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Account backup failed", e)
                Problem(res = R.string.toast_failure)
            } finally {
                file.delete()
            }
        }
    }
}
