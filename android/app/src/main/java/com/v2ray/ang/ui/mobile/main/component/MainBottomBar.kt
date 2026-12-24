package com.v2ray.ang.ui.mobile.main.component

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.compose.DelayTag
import com.v2ray.ang.ui.mobile.compose.NightInk
import com.v2ray.ang.util.Speed
import com.v2ray.ang.ui.mobile.compose.bouncy
import com.v2ray.ang.ui.mobile.compose.sparks
import com.v2ray.ang.ui.mobile.compose.spriteFrame
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.pixelBorder
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.tour.TourSpot
import com.v2ray.ang.ui.mobile.tour.tourSpot

private val BAR_MAX_WIDTH = 480.dp

/**
 * Connection panel at the bottom of the main screen, within reach of the thumb: what is going on, the
 * speed while connected, a button to test the running server or else all of them, and the large connect button. On wide screens it is capped at
 * [BAR_MAX_WIDTH] and centered.
 */
@Composable
fun MainBottomBar(
    displayText: String,
    isRunning: Boolean,
    speed: Speed,
    delayMillis: Long?,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val pixel = LocalPixelColors.current
    PixelPanel(
        modifier = modifier
            .widthIn(max = BAR_MAX_WIDTH)
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
        solid = true,
        contentPadding = PaddingValues(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatusLamp(isRunning)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(if (isRunning) R.string.main_status_on else R.string.main_status_off),
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isRunning) pixel.ping else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    // Always two lines tall, so the panel does not jump when a longer result arrives.
                    AnimatedContent(
                        targetState = displayText,
                        transitionSpec = {
                            (fadeIn(tween(160)) + slideInVertically { it / 3 }) togetherWith fadeOut(tween(90))
                        },
                        label = "status"
                    ) { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            minLines = 2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (delayMillis != null) DelayTag(delayMillis)
                SoundToggle()
            }
            AnimatedVisibility(visible = isRunning) {
                Row(Modifier.tourSpot(TourSpot.Speed), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpeedBox(R.drawable.ic_speed_down_24dp, R.string.main_download, speed.down, pixel.mint, Modifier.weight(1f))
                    SpeedBox(R.drawable.ic_speed_up_24dp, R.string.main_upload, speed.up, pixel.sky, Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton(
                    onClick = { onAction(if (isRunning) MainAction.TestCurrentServer else MainAction.TestRealAllServers) },
                    color = pixel.sky,
                    minHeight = 56.dp,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .tourSpot(TourSpot.Test)
                ) {
                    Icon(
                        painterResource(R.drawable.ic_stopwatch_24dp),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        stringResource(R.string.main_test),
                        modifier = Modifier.weight(1f, fill = false),
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
                PixelButton(
                    onClick = { onAction(MainAction.ToggleService) },
                    color = if (isRunning) pixel.pink else pixel.gold,
                    minHeight = 56.dp,
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier
                        .weight(1.05f)
                        .tourSpot(TourSpot.Connect)
                        .sparks(isRunning)
                ) {
                    Icon(
                        painterResource(if (isRunning) R.drawable.ic_stop_24dp else R.drawable.ic_play_24dp),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        stringResource(if (isRunning) R.string.main_disconnect else R.string.main_connect),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** What comes in or goes out through the VPN each second. */
@Composable
private fun SpeedBox(@DrawableRes icon: Int, @StringRes label: Int, bytesPerSecond: Long, color: Color, modifier: Modifier) {
    val name = stringResource(label)
    val value = bytesPerSecond.toSpeedString()
    Row(
        modifier = modifier
            .background(NightInk)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = "$name $value" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, color = color, maxLines = 1)
        }
    }
}

/** Switches the interface sounds on and off. */
@Composable
private fun SoundToggle() {
    val on by SoundFx.enabled.collectAsStateWithLifecycle()
    val pop = remember { Animatable(1f) }
    LaunchedEffect(on) {
        pop.snapTo(0.7f)
        pop.animateTo(1f, bouncy())
    }
    IconButton(onClick = { SoundFx.setEnabled(!on) }, modifier = Modifier.tourSpot(TourSpot.Sound)) {
        Icon(
            painterResource(if (on) R.drawable.ic_sound_on_24dp else R.drawable.ic_sound_off_24dp),
            contentDescription = stringResource(if (on) R.string.sound_effects_on else R.string.sound_effects_off),
            tint = if (on) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }
        )
    }
}

/**
 * Cat face. Connected, it is green, looks around and blinks; otherwise it sleeps and breathes.
 */
@Composable
private fun StatusLamp(isRunning: Boolean) {
    val pixel = LocalPixelColors.current
    val blinking = spriteFrame(2600, 140, 900, 140) % 2 == 1
    val raised = spriteFrame(700, 700) == 1
    val awake = isRunning && !blinking
    val fill by animateColorAsState(if (isRunning) pixel.mint else MaterialTheme.colorScheme.surfaceVariant, tween(300), label = "lamp")
    val hop = remember { Animatable(0f) }
    LaunchedEffect(isRunning) {
        if (isRunning) {
            hop.animateTo(1f, tween(130))
            hop.animateTo(0f, bouncy())
        }
    }
    Box(
        modifier = Modifier
            .graphicsLayer { translationY = -hop.value * 10.dp.toPx() }
            .size(44.dp)
            .background(fill)
            .border(pixelBorder()),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painterResource(if (awake) R.drawable.ic_stat_proxy else R.drawable.ic_stat_name),
            contentDescription = null,
            tint = if (isRunning) pixel.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .offset(y = if (raised) (-1).dp else 1.dp)
                .size(28.dp)
        )
    }
}
