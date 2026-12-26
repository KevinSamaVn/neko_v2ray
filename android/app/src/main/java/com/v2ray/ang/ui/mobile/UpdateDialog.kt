package com.v2ray.ang.ui.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppUpdate
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.pixelDialogBorder
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Offers a newer release with what it changes. */
@Composable
fun UpdateDialog(release: AppUpdate.Release, onLater: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pixel = LocalPixelColors.current
    var isLoading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var share by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isLoading) {
        while (isActive && isLoading) {
            share = AppUpdate.file(context).length().toFloat() / (release.apk?.size ?: 1).coerceAtLeast(1)
            delay(200)
        }
    }
    AlertDialog(
        modifier = Modifier.pixelDialogBorder(),
        // Only the buttons close it, so that a stray tap does not end the download.
        onDismissRequest = {},
        title = { Text(stringResource(R.string.app_update_title, release.version)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.app_update_message, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
                if (release.notes.isNotEmpty()) Text(
                    release.notes,
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium
                )
                AnimatedVisibility(isLoading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.app_update_loading, (share * 100).toInt().coerceIn(0, 100)), color = pixel.accentText)
                        LinearProgressIndicator({ share.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    }
                }
                AnimatedVisibility(failed) { Text(stringResource(R.string.app_update_failed), color = pixel.pingBad) }
            }
        },
        confirmButton = {
            PixelButton(
                enabled = !isLoading,
                onClick = {
                    val apk = release.apk
                    if (apk == null || failed) Utils.openUri(context, release.page) else scope.launch {
                        share = 0f
                        isLoading = true
                        failed = !AppUpdate.install(context, apk)
                        isLoading = false
                    }
                }
            ) { Text(stringResource(if (failed) R.string.app_update_open_page else R.string.update_now)) }
        },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.app_update_later)) } },
        containerColor = MaterialTheme.colorScheme.surface
    )
}
