package com.v2ray.ang.vm

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.TuneResult
import com.v2ray.ang.extension.serializable
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(application: Application) : BaseViewModel(application) {

    private companion object {
        const val TUNE_TIMEOUT_MS = 70_000L
    }

    private val _systemVpnSettingsAvailable = MutableStateFlow(false)
    val systemVpnSettingsAvailable = _systemVpnSettingsAvailable.asStateFlow()

    private val _tuneStatus = MutableStateFlow<String?>(null)

    /** Progress or result of [tuneConnection], null before the first run. */
    val tuneStatus = _tuneStatus.asStateFlow()
    private var tuneReceiver: BroadcastReceiver? = null

    /** Measures the selected server and has the app use whichever way of connecting is faster. */
    fun tuneConnection() {
        if (tuneReceiver != null) return
        val app = getApplication<Application>()
        val guid = MmkvManager.getSelectServer()
        if (guid.isNullOrEmpty()) {
            toastError(R.string.app_tile_first_use)
            return
        }
        _tuneStatus.value = app.getString(R.string.tune_running)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.getIntExtra("key", 0) != AppConfig.MSG_TUNE_RESULT) return
                finishTuning(intent.serializable<TuneResult>("content"))
            }
        }
        tuneReceiver = receiver
        ContextCompat.registerReceiver(app, receiver, IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY), Utils.receiverFlags())
        MessageHelper.sendMsg2TestService(app, TestServiceMessage(AppConfig.MSG_TUNE_START, serverGuids = listOf(guid)))
        viewModelScope.launch {
            delay(TUNE_TIMEOUT_MS)
            if (tuneReceiver === receiver) finishTuning(null)
        }
    }

    private fun finishTuning(result: TuneResult?) {
        stopTuneReceiver()
        val app = getApplication<Application>()
        fun time(millis: Long) = if (millis >= 0) "$millis ms" else app.getString(R.string.tune_no_answer)
        _tuneStatus.value = when {
            result == null || result.supported && result.plainMillis < 0 && result.muxMillis < 0 -> app.getString(R.string.tune_failed)
            !result.supported -> app.getString(R.string.tune_not_needed)
            else -> {
                SettingsChangeManager.makeRestartService()
                app.getString(
                    if (result.muxChosen) R.string.tune_mux_better else R.string.tune_plain_better,
                    time(result.plainMillis), time(result.muxMillis)
                )
            }
        }
    }

    private fun stopTuneReceiver() {
        tuneReceiver?.let { getApplication<Application>().unregisterReceiver(it) }
        tuneReceiver = null
    }

    override fun onCleared() {
        stopTuneReceiver()
        super.onCleared()
    }

    suspend fun refreshSystemVpnSettingsAvailability() {
        _systemVpnSettingsAvailable.value = withContext(Dispatchers.IO) {
            // Android exposes the VPN page, not a direct link to the Always-on VPN switch.
            Intent(Settings.ACTION_VPN_SETTINGS).resolveActivity(getApplication<Application>().packageManager) != null
        }
    }

    fun openSystemVpnSettings(context: Context) {
        try {
            context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (error: ActivityNotFoundException) {
            reportSystemVpnSettingsFailure(error)
        } catch (error: SecurityException) {
            reportSystemVpnSettingsFailure(error)
        }
    }

    fun openModeHelp(context: Context) {
        Utils.openUri(context, AppConfig.APP_WIKI_MODE)
    }

    private fun reportSystemVpnSettingsFailure(error: RuntimeException) {
        LogUtil.e(AppConfig.TAG, "Cannot open system VPN settings", error)
        toastError(R.string.toast_system_vpn_settings_unavailable)
    }

    /**
     * Checks for root access and requests it if necessary.
     * Updates [isLoading] during the process.
     */
    fun checkAndRequestRoot(onSuccess: () -> Unit) {
        launchLoading {
            val hasRoot = withContext(Dispatchers.IO) {
                RootManager.refresh()
            }
            if (hasRoot) {
                onSuccess()
            } else {
                toastError(R.string.toast_root_required)
            }
        }
    }

    /**
     * Validates if the given string is a valid observatory duration.
     * Shows error toast if invalid.
     * @return The trimmed value if valid, null otherwise.
     */
    fun validateObservatoryDuration(value: String): String? {
        val duration = value.trim()
        return if (AppConfig.OBSERVATORY_DURATION_PATTERN.matches(duration)) {
            duration
        } else {
            toastError(R.string.toast_invalid_observatory_duration)
            null
        }
    }

    /**
     * Validates if the given string is a valid observatory sampling value.
     * Shows error toast if invalid.
     * @return The value if valid, null otherwise.
     */
    fun validateObservatorySampling(value: String): String? {
        val sampling = value.trim().toIntOrNull()?.takeIf { it > 0 }
        return if (sampling != null) {
            sampling.toString()
        } else {
            toastError(R.string.toast_invalid_observatory_sampling)
            null
        }
    }
}
