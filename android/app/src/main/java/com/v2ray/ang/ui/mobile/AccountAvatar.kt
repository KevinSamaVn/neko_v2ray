package com.v2ray.ang.ui.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.compose.Foldable
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.NekoAvatar
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelUnit
import com.v2ray.ang.ui.mobile.compose.pixelDialogBorder
import com.v2ray.ang.ui.mobile.compose.sparks
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.AccountViewModel.AvatarEdit
import kotlinx.coroutines.launch

/** Swings in with a flash, a ring and sparks each time [times] changes, as on the website; 0 is rest. */
fun Modifier.poppedBy(times: Int): Modifier = composed {
    val size = remember { Animatable(1f) }
    val flash = remember { Animatable(1f) }
    LaunchedEffect(times) {
        if (times == 0) return@LaunchedEffect
        size.snapTo(0f)
        flash.snapTo(0f)
        launch { flash.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
        size.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    val ring = LocalPixelColors.current.gold
    sparks(times)
        .drawWithContent {
            drawContent()
            val t = flash.value
            if (t >= 1f) return@drawWithContent
            val grown = 26.dp.toPx() * t
            drawRect(ring, Offset(-grown, -grown), Size(this.size.width + 2 * grown, this.size.height + 2 * grown), alpha = 1f - t, style = Stroke(PixelUnit.toPx() * 2))
        }
        .graphicsLayer {
            val s = 0.6f + 0.4f * size.value
            scaleX = s
            scaleY = s
            rotationZ = (1f - size.value) * -14f
        }
        .drawWithContent {
            drawContent()
            if (flash.value < 1f) drawRect(Color.White, alpha = (1f - flash.value) * 0.8f)
        }
}

/** The avatar as large as the screen allows, with what one can do with it. */
@Composable
fun AvatarDialog(avatar: NekoAccount.Avatar, onSave: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val pixel = LocalPixelColors.current
    var opened by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { opened = 1 }
    AlertDialog(
        modifier = Modifier.pixelDialogBorder(),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.avatar_title)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NekoAvatar(avatar, 232.dp, Modifier.padding(vertical = 12.dp).poppedBy(opened))
                PixelButton(onClick = onSave, color = pixel.mint, modifier = Modifier.fillMaxWidth()) {
                    Icon(painterResource(R.drawable.ic_cloud_download_24dp), null, Modifier.size(22.dp))
                    Text(stringResource(R.string.avatar_save))
                }
                val link = avatar.link?.takeIf { avatar.file != null }
                PixelButton(
                    onClick = {
                        Utils.setClipboard(context, link.orEmpty())
                        context.toastSuccess(R.string.toast_success)
                    },
                    enabled = link != null, color = pixel.sky, modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(painterResource(R.drawable.ic_copy), null, Modifier.size(22.dp))
                    Text(stringResource(R.string.avatar_copy))
                }
                if (link == null) Text(stringResource(R.string.avatar_no_link), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

/** The window "Đổi avatar" of the website: another cat, the first cat, or a picture from a link, seen before it is saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AvatarEditor(
    current: NekoAccount.Avatar?,
    edit: AvatarEdit,
    isLoading: Boolean,
    onRandom: () -> Unit,
    onDefault: () -> Unit,
    onTry: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val pixel = LocalPixelColors.current
    var link by rememberSaveable { mutableStateOf(current?.link.orEmpty()) }
    var showHow by rememberSaveable { mutableStateOf(false) }
    val seed = current?.seed.orEmpty()
    val shown = when (edit.kind) {
        "rand" -> NekoAccount.Avatar(edit.value)
        "reset" -> NekoAccount.Avatar(current?.cat ?: seed)
        "url" -> NekoAccount.Avatar(seed, edit.file)
        else -> current
    }
    var changes by remember { mutableIntStateOf(0) }
    LaunchedEffect(edit.kind, edit.value, edit.file) {
        if (edit.kind == null) return@LaunchedEffect
        changes++
        SoundFx.play(if (edit.kind == "url") SoundFx.Sound.Success else SoundFx.Sound.Select)
    }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(edit.problem) {
        if (edit.problem != null) listOf(-9f, 8f, -6f, 4f, 0f).forEach { shake.animateTo(it, tween(55)) }
    }
    AlertDialog(
        modifier = Modifier.pixelDialogBorder(),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.account_avatar)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NekoAvatar(shown, 128.dp, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 14.dp).poppedBy(changes))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PixelButton(onClick = onRandom, enabled = !isLoading, color = pixel.gold) { Text("★ " + stringResource(R.string.avatar_random)) }
                    PixelButton(onClick = onDefault, enabled = !isLoading, color = pixel.mint) { Text(stringResource(R.string.avatar_default)) }
                }
                Text(stringResource(R.string.avatar_or_link), style = MaterialTheme.typography.titleSmall)
                Row(
                    Modifier.graphicsLayer { translationX = shake.value.dp.toPx() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val name = stringResource(R.string.avatar_or_link)
                    val clear = stringResource(R.string.avatar_clear)
                    OutlinedTextField(
                        value = link,
                        onValueChange = { link = it.take(300) },
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = name },
                        singleLine = true,
                        enabled = !isLoading,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        placeholder = { Text("https://... (.png .jpg .gif)", style = MaterialTheme.typography.bodySmall, maxLines = 1) },
                        trailingIcon = if (link.isEmpty()) null else {
                            {
                                IconButton(onClick = {
                                    link = ""
                                    SoundFx.play(SoundFx.Sound.Close)
                                }, modifier = Modifier.semantics { contentDescription = clear }) { Text("✕") }
                            }
                        },
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onTry(link.trim()) })
                    )
                    PixelButton(onClick = { onTry(link.trim()) }, enabled = !isLoading, color = pixel.sky) {
                        Text(stringResource(if (isLoading) R.string.avatar_loading else R.string.avatar_try))
                    }
                }
                AnimatedVisibility(edit.problem != null) {
                    Text(edit.problem.orEmpty(), color = pixel.pingBad, style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    (if (showHow) "▾ " else "▸ ") + stringResource(R.string.avatar_how),
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            showHow = !showHow
                            SoundFx.play(if (showHow) SoundFx.Sound.Open else SoundFx.Sound.Close)
                        }
                        .heightIn(min = 40.dp)
                        .padding(vertical = 10.dp),
                    style = MaterialTheme.typography.titleSmall, color = pixel.accentText
                )
                Foldable(showHow) { Text(stringResource(R.string.avatar_steps), style = MaterialTheme.typography.bodyMedium) }
                Text(stringResource(R.string.avatar_where), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.avatar_warning), style = MaterialTheme.typography.bodySmall, color = pixel.pingBad)
            }
        },
        confirmButton = {
            PixelButton(onClick = onSave, enabled = !isLoading && edit.kind != null, color = pixel.pink) { Text(stringResource(R.string.avatar_store)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !isLoading) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surface
    )
}
