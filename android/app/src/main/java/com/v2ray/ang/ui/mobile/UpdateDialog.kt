package com.v2ray.ang.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

/** Offers a newer release with what it changes. */
@Composable
fun UpdateDialog(release: AppUpdate.Release, onLater: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        modifier = Modifier.pixelDialogBorder(),
        // Only the buttons close it, so that a stray tap does not hide it.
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
                if (release.apk != null) Text(stringResource(R.string.app_update_hint), color = LocalPixelColors.current.accentText)
            }
        },
        confirmButton = {
            PixelButton(onClick = { Utils.openUri(context, release.apk ?: release.page) }) { Text(stringResource(R.string.update_now)) }
        },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.app_update_later)) } },
        containerColor = MaterialTheme.colorScheme.surface
    )
}
