package com.v2ray.ang.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppResources
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.receiver.AutoConnectReceiver
import com.v2ray.ang.service.AutoConnectService
import com.v2ray.ang.ui.mobile.compose.pixelDialogBorder
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Each version of the app offers this once; later on the user finds it at the resource files. */
val isResourceCheckDue get() = MmkvManager.decodeSettingsInt(AppConfig.PREF_RESOURCES_CHECKED, 0) != BuildConfig.VERSION_CODE

/** Asks first, since a repair may download some 25 MB, then checks, tells what it found, and repairs. */
@Composable
fun ResourceDialog(onClosed: () -> Unit) {
    val onClose = {
        MmkvManager.encodeSettings(AppConfig.PREF_RESOURCES_CHECKED, BuildConfig.VERSION_CODE)
        onClosed()
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<Int?>(null) }
    var report by remember { mutableStateOf<AppResources.Report?>(null) }
    var repaired by remember { mutableStateOf(false) }
    var needsWifi by remember { mutableStateOf(false) }

    fun run(message: Int, work: () -> AppResources.Report) {
        needsWifi = AutoConnectReceiver.link(context) != AutoConnectService.Link.WIFI
        if (needsWifi) return SoundFx.play(SoundFx.Sound.Error)
        busy = message
        scope.launch {
            val found = withContext(Dispatchers.IO) { work() }
            // Long enough to be read.
            delay(600)
            report = found
            busy = null
            SoundFx.play(if (found.isFine) SoundFx.Sound.Success else SoundFx.Sound.Error)
        }
    }

    val found = report
    val lines = when {
        busy != null -> listOf(stringResource(busy!!))
        needsWifi -> listOf(stringResource(R.string.resources_need_wifi))
        found == null -> listOf(stringResource(R.string.resources_question))
        found.isFine -> listOf(stringResource(if (repaired) R.string.resources_repaired else R.string.resources_fine))
        else -> listOfNotNull(
            stringResource(R.string.resources_missing, (found.data + found.programs).joinToString()),
            if (found.data.isEmpty()) null else stringResource(if (repaired) R.string.resources_failed else R.string.resources_can_repair),
            if (found.programs.isEmpty()) null else stringResource(R.string.resources_programs)
        )
    }
    AlertDialog(
        modifier = Modifier.pixelDialogBorder(),
        onDismissRequest = { if (busy == null) onClose() },
        title = { Text(stringResource(R.string.resources_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (busy == null) when {
                found == null -> TextButton(onClick = { run(R.string.resources_checking) { AppResources.check(context) } }) { Text(stringResource(R.string.resources_check)) }
                found.isFine -> TextButton(onClick = onClose) { Text(stringResource(R.string.action_ok)) }
                found.data.isNotEmpty() -> TextButton(onClick = {
                    repaired = true
                    run(R.string.resources_repairing) { AppResources.repair(context) }
                }) { Text(stringResource(R.string.resources_repair)) }
                else -> TextButton(onClick = { Utils.openUri(context, AppConfig.NEKO_RELEASES_URL) }) { Text(stringResource(R.string.resources_download_app)) }
            }
        },
        dismissButton = {
            if (busy == null && found?.isFine != true) TextButton(onClick = onClose) { Text(stringResource(R.string.battery_prompt_later)) }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}
