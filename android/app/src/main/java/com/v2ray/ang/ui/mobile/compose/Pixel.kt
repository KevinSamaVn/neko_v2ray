package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.SoundFx

/** One "pixel" of the 8-bit look. Outlines, corner steps and shadows are multiples of it. */
val PixelUnit = 3.dp

/**
 * Rectangle whose corners are cut in two square steps, like a sprite's rounded corner.
 * [step] is the size of one step.
 */
class PixelShape(private val step: Dp = PixelUnit) : CornerBasedShape(
    CornerSize(step * 2), CornerSize(step * 2), CornerSize(step * 2), CornerSize(step * 2)
) {
    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize
    ): CornerBasedShape = PixelShape(step)

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection
    ): Outline {
        // The corners arrive in pixels and already limited to half of the box.
        val s = minOf(topStart, topEnd, bottomEnd, bottomStart) / 2
        return Outline.Generic(steppedPath(0f, 0f, size.width, size.height, s))
    }

    override fun equals(other: Any?) = other is PixelShape && other.step == step
    override fun hashCode() = step.hashCode()
    override fun toString() = "PixelShape($step)"
}

private fun steppedPath(left: Float, top: Float, right: Float, bottom: Float, s: Float) = Path().apply {
    moveTo(left + 2 * s, top)
    lineTo(right - 2 * s, top)
    lineTo(right - 2 * s, top + s)
    lineTo(right - s, top + s)
    lineTo(right - s, top + 2 * s)
    lineTo(right, top + 2 * s)
    lineTo(right, bottom - 2 * s)
    lineTo(right - s, bottom - 2 * s)
    lineTo(right - s, bottom - s)
    lineTo(right - 2 * s, bottom - s)
    lineTo(right - 2 * s, bottom)
    lineTo(left + 2 * s, bottom)
    lineTo(left + 2 * s, bottom - s)
    lineTo(left + s, bottom - s)
    lineTo(left + s, bottom - 2 * s)
    lineTo(left, bottom - 2 * s)
    lineTo(left, top + 2 * s)
    lineTo(left + s, top + 2 * s)
    lineTo(left + s, top + s)
    lineTo(left + 2 * s, top + s)
    close()
}

private val DefaultPixelShape = PixelShape()

/**
 * Draws an outlined sprite box: hard shadow, stepped outline, fill, and a lighter top edge.
 * The parts do not overlap, so a see-through fill shows only what is behind the box.
 */
private fun DrawScope.drawPixelFrame(fill: Color, border: Color, shine: Color, shadow: Color, shadowSize: Float) {
    val u = PixelUnit.toPx()
    val bottom = size.height - shadowSize
    val outer = steppedPath(0f, 0f, size.width, bottom, u)
    val inner = steppedPath(u, u, size.width - u, bottom - u, u / 2)
    if (shadowSize > 0f) {
        val cast = steppedPath(0f, shadowSize, size.width, size.height, u)
        drawPath(if (fill.alpha < 1f) Path.combine(PathOperation.Difference, cast, outer) else cast, shadow)
    }
    if (fill.alpha < 1f) {
        drawPath(Path().apply { addPath(outer); addPath(inner); fillType = PathFillType.EvenOdd }, border)
    } else {
        drawPath(outer, border)
    }
    drawPath(inner, fill)
    if (shine.alpha > 0f) {
        drawRect(shine, Offset(3 * u, u), Size(size.width - 6 * u, u))
    }
}

@Composable
fun pixelBorder(): BorderStroke = BorderStroke(PixelUnit, LocalPixelColors.current.ink)

/** Outline, entrance and touch sounds shared by every dialog. */
@Composable
fun Modifier.pixelDialogBorder(): Modifier = popIn().touchSounds().border(pixelBorder(), DefaultPixelShape)

/** How solid windows are: below 1 while the user's own picture is behind the screens. */
val LocalPanelAlpha = compositionLocalOf { 1f }

/** An 8-bit window. One that can be tapped sinks into its shadow. [solid] ones hide what is behind. */
@Composable
fun PixelPanel(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color = LocalPixelColors.current.ink,
    onClick: (() -> Unit)? = null,
    solid: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val pixel = LocalPixelColors.current
    val panelAlpha = LocalPanelAlpha.current
    val fill by animateColorAsState(if (solid) color else color.copy(alpha = color.alpha * panelAlpha), tween(220), label = "panel")
    val outline by animateColorAsState(borderColor, tween(220), label = "outline")
    val interaction = remember { MutableInteractionSource() }
    val press by interaction.pressAmount()
    Box(
        modifier = modifier
            .graphicsLayer {
                val p = press
                translationY = p * PixelUnit.toPx()
                val s = 1f - 0.015f * p
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                drawPixelFrame(fill, outline, pixel.shine, pixel.shadow, PixelUnit.toPx())
            }
            .padding(bottom = PixelUnit)
            .clip(DefaultPixelShape)
            .then(
                if (onClick != null) Modifier.clickable(
                    interactionSource = interaction, indication = LocalIndication.current, onClick = onClick
                ) else Modifier
            )
            .padding(PixelUnit)
            .padding(contentPadding),
        content = content
    )
}

/** Full-width window with the page's usual margins. */
@Composable
fun PixelCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    content: @Composable BoxScope.() -> Unit
) = PixelPanel(
    modifier = modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 4.dp),
    color = color,
    contentPadding = PaddingValues(vertical = 4.dp),
    content = content
)

/** A chunky button that sinks into its shadow while pressed. */
@Composable
fun PixelButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = LocalPixelColors.current.gold,
    contentColor: Color = LocalPixelColors.current.onAccent,
    enabled: Boolean = true,
    minHeight: Dp = 48.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp),
    content: @Composable RowScope.() -> Unit
) {
    val pixel = LocalPixelColors.current
    val interaction = remember { MutableInteractionSource() }
    val press by interaction.pressAmount()
    val fill by animateColorAsState(if (enabled) color else MaterialTheme.colorScheme.surfaceVariant, tween(250), label = "button")
    val textColor = if (enabled) contentColor else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = minHeight)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .graphicsLayer {
                // The face moves down onto its shadow, which stays where it is; then it springs back.
                val p = press
                translationY = p * PixelUnit.toPx()
                scaleX = 1f - 0.03f * p
                scaleY = 1f - 0.03f * p
            }
            .drawBehind {
                drawPixelFrame(fill, pixel.ink, pixel.shine, pixel.shadow, PixelUnit.toPx() * (1f - press.coerceIn(0f, 1f)))
            }
            .padding(bottom = PixelUnit)
            .padding(PixelUnit)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides textColor) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

/** Square on/off switch. With a null [onCheckedChange] the enclosing row handles the taps. */
@Composable
fun PixelSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val pixel = LocalPixelColors.current
    val scheme = MaterialTheme.colorScheme
    val track by animateColorAsState(
        when {
            !enabled -> scheme.surfaceVariant
            checked -> pixel.mint
            else -> scheme.outlineVariant
        }, tween(200), label = "track"
    )
    val knobAt by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 900f), label = "knob")
    // Covers taps on the row around the switch too, whoever handles them.
    var shown by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) {
        if (checked != shown) SoundFx.play(if (checked) SoundFx.Sound.ToggleOn else SoundFx.Sound.ToggleOff)
        shown = checked
    }
    val knob = if (enabled) Color(0xFFFFF7E3) else scheme.surfaceContainerHigh
    val ink = if (enabled) pixel.ink else pixel.ink.copy(alpha = 0.5f)
    Box(
        modifier = modifier
            .then(
                if (onCheckedChange != null) Modifier.toggleable(
                    value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange
                ) else Modifier
            )
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(width = 48.dp, height = 27.dp)
                .drawBehind {
                    val u = PixelUnit.toPx()
                    drawPath(steppedPath(0f, 0f, size.width, size.height, u), ink)
                    clipPath(steppedPath(u, u, size.width - u, size.height - u, u / 2)) {
                        drawRect(track)
                        val side = size.height - 2 * u
                        val at = if (layoutDirection == LayoutDirection.Ltr) knobAt else 1f - knobAt
                        val x = u + (size.width - 2 * u - side) * at
                        // The knob, with its own outline toward the track.
                        drawRect(ink, Offset(x - u, u), Size(side + 2 * u, side))
                        drawRect(knob, Offset(x, u), Size(side, side))
                    }
                }
        )
    }
}

/** Small square tag, such as the protocol of a server. */
@Composable
fun PixelTag(text: String, color: Color, modifier: Modifier = Modifier, contentColor: Color = LocalPixelColors.current.onAccent) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = contentColor,
        maxLines = 1,
        modifier = modifier
            .background(color)
            .padding(horizontal = 6.dp, vertical = 1.dp)
    )
}

/** Dark ground for what has to be readable over anything, a picture included. */
val NightInk = Color(0xFF1D1230)

/** Answer time of a server on a light tag: green, yellow when slow, red when very slow or without an answer. */
@Composable
fun DelayTag(delayMillis: Long, modifier: Modifier = Modifier) {
    val (ground, ink) = when {
        delayMillis !in 0..999 -> Color(0xFFFFE0E4) to Color(0xFFB3152F)
        delayMillis >= 400 -> Color(0xFFFFF2C4) to Color(0xFF855000)
        else -> Color(0xFFDDFBE9) to Color(0xFF0B6B43)
    }
    Text(
        text = if (delayMillis < 0) stringResource(R.string.server_test_failed) else stringResource(R.string.server_test_delay_value, delayMillis),
        style = MaterialTheme.typography.bodyMedium,
        color = ink,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .background(ground, RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 1.dp)
    )
}
