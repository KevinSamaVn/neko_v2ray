package com.v2ray.ang.vm

import android.app.Application
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.LogBook
import com.v2ray.ang.handler.LogGroup
import com.v2ray.ang.handler.LogMessage
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LogcatViewModel(application: Application) : BaseViewModel(application) {

    sealed interface LogcatViewModelEvent : ViewModelEvent {
        data class ShareLogcat(val uri: Uri, val title: String) : LogcatViewModelEvent
    }

    private val _messages = MutableStateFlow<List<LogMessage>>(emptyList())
    private val isRead = MutableStateFlow(false)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** Null until the log was read. */
    val groups: StateFlow<List<LogGroup>?> = combine(_messages, _searchQuery, isRead) { messages, query, read ->
        val wanted = query.trim()
        if (!read) null else LogBook.group(if (wanted.isEmpty()) messages else messages.filter { it.raw.contains(wanted, ignoreCase = true) })
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun loadLogcat() = attempt {
        _messages.value = withContext(Dispatchers.IO) { LogBook.read(app) }
        isRead.value = true
    }

    fun clearLogcat() = attempt {
        withContext(Dispatchers.IO) { LogBook.clear(app) }
        _messages.value = emptyList()
    }

    fun copyLogcat() {
        // The clipboard refuses anything near a megabyte.
        Utils.setClipboard(app, LogBook.export(localizedContext, _messages.value.take(1_000)))
        toast(R.string.toast_success)
    }

    private fun attempt(block: suspend () -> Unit) {
        if (isLoading.value) return
        launchLoading {
            try {
                block()
            } catch (e: IOException) {
                LogUtil.e(AppConfig.TAG, "Failed to run logcat", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun fileName(): String = "NekoV2ray_log_${SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())}.txt"

    fun saveLogcat(target: Uri) = attempt {
        withContext(Dispatchers.IO) {
            val out = app.contentResolver.openOutputStream(target, "wt") ?: throw IOException("No access to the file")
            out.use { it.write(LogBook.export(localizedContext, _messages.value).toByteArray()) }
        }
        toastSuccess(R.string.log_saved)
    }

    fun shareLogcat(cacheDir: File) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val shareDir = File(cacheDir, "shared_logs").apply { mkdirs() }
                shareDir.listFiles()?.forEach { it.delete() }
                val logFile = File(shareDir, fileName())
                logFile.writeText(LogBook.export(localizedContext, _messages.value), Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.cache", logFile)
                _viewModelEvent.send(LogcatViewModelEvent.ShareLogcat(uri, logFile.name))
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to share Logcat", e)
                toastError(R.string.toast_failure)
            }
        }
    }

    fun filter(content: String?) {
        _searchQuery.value = content ?: ""
    }
}
