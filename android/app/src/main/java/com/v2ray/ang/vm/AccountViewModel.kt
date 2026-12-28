package com.v2ray.ang.vm

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.StringRes
import androidx.core.graphics.scale
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.R
import com.v2ray.ang.dto.PortalBackup
import com.v2ray.ang.dto.PortalOrder
import com.v2ray.ang.handler.AccountBackup
import com.v2ray.ang.handler.AppUpdate
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.handler.NekoCat
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.compose.catPicture
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AccountViewModel(application: Application) : BaseViewModel(application) {
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()

    private val _needOtp = MutableStateFlow(false)
    val needOtp: StateFlow<Boolean> = _needOtp.asStateFlow()

    /** null until they came. */
    private val _orders = MutableStateFlow<List<PortalOrder>?>(null)
    val orders: StateFlow<List<PortalOrder>?> = _orders.asStateFlow()

    private val _more = MutableStateFlow(false)
    val more: StateFlow<Boolean> = _more.asStateFlow()

    private val _ordersProblem = MutableStateFlow<String?>(null)
    val ordersProblem: StateFlow<String?> = _ordersProblem.asStateFlow()

    /** The order whose window is open. */
    private val _order = MutableStateFlow<PortalOrder?>(null)
    val order: StateFlow<PortalOrder?> = _order.asStateFlow()

    private val _orderProblem = MutableStateFlow<String?>(null)
    val orderProblem: StateFlow<String?> = _orderProblem.asStateFlow()

    /** The open window for changing the avatar. [kind] is null until the user picked something, else as in [NekoAccount.setAvatar]. */
    data class AvatarEdit(val kind: String? = null, val value: String = "", val file: File? = null, val problem: String? = null)

    private val _avatarEdit = MutableStateFlow<AvatarEdit?>(null)
    val avatarEdit: StateFlow<AvatarEdit?> = _avatarEdit.asStateFlow()

    private val _askRestore = MutableStateFlow<PortalBackup?>(null)
    val askRestore: StateFlow<PortalBackup?> = _askRestore.asStateFlow()

    private val _backupProblem = MutableStateFlow<String?>(null)
    val backupProblem: StateFlow<String?> = _backupProblem.asStateFlow()

    fun loadBackup() {
        viewModelScope.launch { _backupProblem.value = AccountBackup.look()?.let(::text) }
    }

    fun askRestore(backup: PortalBackup?) {
        _askRestore.value = backup
    }

    fun makeBackup() = backupWork(R.string.backup_made) { AccountBackup.make() }

    fun deleteBackup(backup: PortalBackup) = backupWork(R.string.backup_deleted) { AccountBackup.delete(backup) }

    /** [onDone] lets the screen take over the restored look. */
    fun restoreBackup(backup: PortalBackup, onDone: () -> Unit) = backupWork(R.string.backup_restored) {
        AccountBackup.restore(backup).also {
            if (it != null) return@also
            onDone()
            // The plans may have changed since the backup.
            NekoAccount.sync(all = true)
        }
    }

    private fun backupWork(@StringRes done: Int, work: suspend () -> NekoAccount.Problem?) {
        if (isLoading.value) return
        launchLoading {
            val problem = work()
            _backupProblem.value = problem?.let(::text)
            if (problem == null) toastSuccess(done) else SoundFx.play(SoundFx.Sound.Error)
        }
    }

    fun loadOrders(next: Boolean = false) {
        val known = if (next) _orders.value.orEmpty() else emptyList()
        viewModelScope.launch {
            val (answer, problem) = NekoAccount.ask("orders?offset=${known.size}")
            _ordersProblem.value = problem?.let(::text)
            if (answer == null) return@launch
            // An order placed meanwhile shifts the list, so one may come twice.
            _orders.value = (known + answer.orders.orEmpty()).distinctBy { it.id }
            _more.value = answer.more
        }
    }

    fun openOrder(order: PortalOrder) {
        _order.value = order
        _orderProblem.value = null
        viewModelScope.launch {
            val (answer, problem) = NekoAccount.ask("order?id=${order.id}")
            if (_order.value?.id != order.id) return@launch
            if (answer?.order != null) _order.value = answer.order else _orderProblem.value = problem?.let(::text) ?: getString(R.string.account_unreachable)
        }
    }

    fun closeOrder() {
        _order.value = null
    }

    fun openAvatarEditor() {
        _avatarEdit.value = AvatarEdit()
    }

    fun closeAvatarEditor() {
        if (!isLoading.value) _avatarEdit.value = null
    }

    fun randomCat() = pickAvatar("rand", String(CharArray(10) { "abcdefghijklmnopqrstuvwxyz0123456789".random() }))

    fun defaultCat() = pickAvatar("reset", "")

    private fun pickAvatar(kind: String, value: String, file: File? = null) = _avatarEdit.update { AvatarEdit(kind, value, file) }

    /** Fetches the picture, so that the user sees it before anyone else does. */
    fun tryPicture(link: String) {
        if (isLoading.value) return
        if (link.length > 300 || !link.startsWith("https://") || !Utils.isValidUrl(link)) return avatarProblem(getString(R.string.avatar_bad_link))
        launchLoading {
            val file = File(app.cacheDir, "avatar_${System.currentTimeMillis()}")
            val isPicture = withContext(Dispatchers.IO) {
                app.cacheDir.listFiles { old -> old.name.startsWith("avatar_") }?.forEach(File::delete)
                AppUpdate.ports().any { HttpUtil.downloadToFile(AppUpdate.request(link, it), file, 6L shl 20) == HttpUtil.DownloadResult.Success } &&
                    pictureType(file) != null
            }
            if (isPicture) pickAvatar("url", link, file) else avatarProblem(getString(R.string.avatar_no_picture))
        }
    }

    private fun avatarProblem(text: String) {
        SoundFx.play(SoundFx.Sound.Error)
        _avatarEdit.update { it?.copy(problem = text) }
    }

    fun saveAvatar() {
        val edit = _avatarEdit.value ?: return
        if (isLoading.value) return
        if (edit.kind == null) return closeAvatarEditor()
        launchLoading {
            val problem = NekoAccount.setAvatar(edit.kind, edit.value)
            if (problem != null) return@launchLoading avatarProblem(text(problem))
            _avatarEdit.value = null
            toastSuccess(R.string.account_avatar_done)
        }
    }

    /** Puts the picture among those of the phone. False when this Android wants to be told where, see [writeAvatar]. */
    fun saveAvatarToGallery(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val (name, type) = avatarName()
        val entry = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Neko v2ray")
        }
        viewModelScope.launch(Dispatchers.IO) {
            val target = runCatching { app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, entry) }.getOrNull()
            if (target == null || !write(target)) {
                target?.let { app.contentResolver.delete(it, null, null) }
                toastError(R.string.toast_failure)
            } else toastSuccess(R.string.avatar_saved)
        }
        return true
    }

    /** Such as image/jpeg; null when it is no picture. */
    private fun pictureType(file: File): String? =
        BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }.outMimeType

    fun writeAvatar(target: Uri) {
        viewModelScope.launch(Dispatchers.IO) { if (write(target)) toastSuccess(R.string.avatar_saved) else toastError(R.string.toast_failure) }
    }

    /** The picture as it is, with the ending that fits it, or the cat as PNG. */
    fun avatarName(): Pair<String, String> {
        val type = NekoAccount.state.value?.avatar?.file?.let(::pictureType) ?: "image/png"
        return "Neko_avatar_${System.currentTimeMillis() / 1000}.${type.substringAfter('/').replace("jpeg", "jpg")}" to type
    }

    private fun write(target: Uri): Boolean = runCatching {
        val avatar = NekoAccount.state.value?.avatar ?: return false
        val out = app.contentResolver.openOutputStream(target) ?: return false
        out.use {
            if (avatar.file != null) avatar.file.inputStream().use { file -> file.copyTo(it) }
            else catPicture(avatar.seed).scale(NekoCat.WIDTH * 40, NekoCat.HEIGHT * 40, filter = false).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        true
    }.getOrDefault(false)

    fun text(problem: NekoAccount.Problem): String = problem.text ?: getString(problem.res)

    fun signIn(user: String, password: String, otp: String) {
        if (isLoading.value) return
        if (user.isBlank() || password.isEmpty()) {
            _problem.value = getString(R.string.account_missing)
            return
        }
        _problem.value = null
        launchLoading {
            when (val outcome = NekoAccount.signIn(user.trim(), password, if (_needOtp.value) otp.trim() else "")) {
                NekoAccount.Outcome.NeedOtp -> _needOtp.value = true
                is NekoAccount.Outcome.Failed -> fail(outcome.problem)
                is NekoAccount.Outcome.Done -> {
                    _needOtp.value = false
                    changed()
                    // A backup from another phone is offered at once.
                    AccountBackup.look()
                    _askRestore.value = AccountBackup.list.value?.firstOrNull()?.takeUnless(AccountBackup::isOwn)
                    SoundFx.play(SoundFx.Sound.Success)
                    val problem = outcome.problem
                    when {
                        problem != null -> toast(text(problem))
                        outcome.plans == 0 -> toastSuccess(R.string.account_no_running)
                        else -> toastSuccess(getString(R.string.account_signed_in, outcome.plans))
                    }
                }
            }
        }
    }

    fun sync() {
        if (isLoading.value) return
        loadOrders()
        syncPlans()
    }

    /** From the window of an order, where the reason of a failure has to show as well. */
    fun syncPlans() {
        if (isLoading.value) return
        _orderProblem.value = null
        launchLoading {
            when (val outcome = NekoAccount.sync(all = true)) {
                is NekoAccount.Outcome.Done -> {
                    changed()
                    val problem = outcome.problem
                    when {
                        problem != null -> toast(text(problem))
                        outcome.added + outcome.gone > 0 -> toastSuccess(getString(R.string.account_sync_done, outcome.added, outcome.gone))
                        else -> toastSuccess(R.string.account_sync_same)
                    }
                }

                // The reason stays on the screen.
                is NekoAccount.Outcome.Failed -> {
                    SoundFx.play(SoundFx.Sound.Error)
                    if (_order.value != null) _orderProblem.value = text(outcome.problem)
                }

                NekoAccount.Outcome.NeedOtp -> Unit
            }
        }
    }

    fun signOut(everywhere: Boolean) {
        if (isLoading.value) return
        launchLoading {
            val problem = NekoAccount.signOut(everywhere)
            changed()
            _orders.value = null
            if (problem != null) toastError(text(problem)) else SoundFx.play(SoundFx.Sound.Delete)
        }
    }

    private fun changed() = SettingsChangeManager.makeSetupGroupTab()

    private fun fail(problem: NekoAccount.Problem) {
        SoundFx.play(SoundFx.Sound.Error)
        _problem.value = text(problem)
    }
}
