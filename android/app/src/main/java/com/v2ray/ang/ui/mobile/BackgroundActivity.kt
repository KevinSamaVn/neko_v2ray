package com.v2ray.ang.ui.mobile

import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.R
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AppBackground
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppBackgroundImage
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelCard
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.pixelBorder
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A screen that can put a picture behind all screens. */
abstract class PictureActivity : HelperBaseComponentActivity() {

    protected var loading by mutableStateOf(false)
        private set

    // The system's photo picker needs no permission to read the gallery.
    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) install { AppBackground.setFromGallery(this, uri) }
    }

    protected fun pickPicture() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    protected fun clearPicture() {
        lifecycleScope.launch { AppBackground.clear(this@PictureActivity) }
    }

    protected fun install(work: suspend () -> AppBackground.Result) {
        if (loading) return
        loading = true
        lifecycleScope.launch {
            val result = try {
                work()
            } finally {
                loading = false
            }
            when (result) {
                AppBackground.Result.Done -> toastSuccess(R.string.background_done)
                AppBackground.Result.BadLink -> toastError(R.string.background_error_link)
                AppBackground.Result.DownloadFailed -> toastError(R.string.background_error_download)
                AppBackground.Result.NotAnImage -> toastError(R.string.background_error_image)
                AppBackground.Result.TooLarge -> toastError(R.string.background_error_large)
            }
        }
    }
}

/** Chooses the picture behind the screens: from the gallery or from a link. */
class BackgroundActivity : PictureActivity() {

    @Composable
    override fun ScreenContent() {
        BackgroundScreen(
            isLoading = loading,
            onBackClick = ::finish,
            onGallery = ::pickPicture,
            onLink = { link -> install { AppBackground.setFromLink(this, link) } },
            onClear = ::clearPicture
        )
    }
}

@Composable
fun BackgroundScreen(
    isLoading: Boolean,
    onBackClick: () -> Unit,
    onGallery: () -> Unit,
    onLink: (String) -> Unit,
    onClear: () -> Unit
) {
    val state by AppBackground.state.collectAsStateWithLifecycle()
    val pixel = LocalPixelColors.current
    var link by rememberSaveable { mutableStateOf("") }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(title = stringResource(R.string.background_title), onBackClick = onBackClick, isLoading = isLoading)
        }
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            PixelCard {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .border(pixelBorder())
                            .clipToBounds(),
                        contentAlignment = Alignment.Center
                    ) {
                        val file = state.file
                        if (file != null) {
                            AppBackgroundImage(file, pixel.page, state.dim / 100f)
                        } else {
                            Text(stringResource(R.string.background_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PixelButton(onClick = onGallery, enabled = !isLoading, modifier = Modifier.weight(1f)) {
                            Icon(painterResource(R.drawable.ic_image_24dp), contentDescription = null, modifier = Modifier.size(24.dp))
                            Text(stringResource(R.string.background_gallery), maxLines = 1)
                        }
                        PixelButton(
                            onClick = onClear,
                            enabled = state.file != null && !isLoading,
                            color = pixel.pink,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(painterResource(R.drawable.ic_delete_24dp), contentDescription = null, modifier = Modifier.size(24.dp))
                            Text(stringResource(R.string.background_clear), maxLines = 1)
                        }
                    }
                }
            }
            PixelCard {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = link,
                        onValueChange = { link = it },
                        label = { Text(stringResource(R.string.background_link)) },
                        placeholder = { Text("https://…/anh.png") },
                        supportingText = { Text(stringResource(R.string.background_link_hint)) },
                        isError = link.isNotBlank() && !AppBackground.isImageLink(link),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                    PixelButton(
                        onClick = { onLink(link) },
                        enabled = !isLoading && AppBackground.isImageLink(link),
                        color = pixel.sky,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(painterResource(R.drawable.ic_link_24dp), contentDescription = null, modifier = Modifier.size(24.dp))
                        Text(stringResource(R.string.background_link_use), maxLines = 1)
                    }
                }
            }
            PixelCard {
                Column {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row {
                            Text(stringResource(R.string.background_dim), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text("${state.dim}%", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.secondary)
                        }
                        Text(
                            stringResource(R.string.background_dim_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = state.dim.toFloat(),
                            onValueChange = { AppBackground.setDim(it.roundToInt()) },
                            valueRange = 0f..AppBackground.MAX_DIM.toFloat(),
                            enabled = state.file != null,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.secondary,
                                activeTrackColor = MaterialTheme.colorScheme.secondary
                            )
                        )
                    }
                    SettingsSwitchItem(
                        title = stringResource(R.string.background_theme),
                        summary = stringResource(
                            if (state.file != null && state.seed == null) R.string.background_theme_grey else R.string.background_theme_hint
                        ),
                        checked = state.useImageColor,
                        enabled = state.file != null && state.seed != null,
                        onCheckedChange = AppBackground::setUseImageColor
                    )
                }
            }
            NavigationBarsSpacer()
        }
    }
}
