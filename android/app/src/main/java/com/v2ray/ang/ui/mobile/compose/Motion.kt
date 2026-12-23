package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import com.v2ray.ang.handler.SoundFx
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Quick with a small bounce: presses, knobs and things that pop in. */
fun <T> bouncy() = spring<T>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

/** 0 at rest, 1 while pressed. */
@Composable
fun InteractionSource.pressAmount(): State<Float> {
    val pressed by collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) tween(50) else bouncy(),
        label = "press"
    )
}

/** Rows drop in one after the other when their screen opens. Runs once, not again while scrolling. */
fun Modifier.dropIn(index: Int, enabled: Boolean = true): Modifier = composed {
    var done by rememberSaveable { mutableStateOf(!enabled) }
    if (done) return@composed Modifier
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index.coerceAtMost(12) * 35L)
        shown.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
        done = true
    }
    graphicsLayer {
        alpha = shown.value.coerceIn(0f, 1f)
        translationY = (1f - shown.value) * 28f * density
    }
}

/** Dialogs pop up like a speech bubble in a game. */
fun Modifier.popIn(): Modifier = composed {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        SoundFx.play(SoundFx.Sound.Open)
        shown.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium))
    }
    graphicsLayer {
        val s = 0.8f + 0.2f * shown.value
        scaleX = s
        scaleY = s
        alpha = shown.value.coerceIn(0f, 1f)
    }
}

/** Content of a settings group that folds in and out. */
@Composable
fun Foldable(expanded: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
    ) { content() }
}

/** The current frame of a sprite; few frames per second, so that it costs next to nothing. */
@Composable
fun spriteFrame(vararg frameMillis: Long): Int {
    var frame by remember { mutableStateOf(0) }
    LaunchedEffect(frameMillis.size) {
        while (true) {
            delay(frameMillis[frame])
            frame = (frame + 1) % frameMillis.size
        }
    }
    return frame
}

private val SparkColors = listOf(Color(0xFFFFD34D), Color(0xFFFF9CC2), Color(0xFF6FF0B4), Color(0xFF8FD3FF))

/** Throws square sparks out of the element each time [trigger] turns true. */
fun Modifier.sparks(trigger: Boolean): Modifier = composed {
    val burst = remember { Animatable(1f) }
    var before by remember { mutableStateOf(trigger) }
    LaunchedEffect(trigger) {
        if (trigger && !before) {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(750, easing = LinearEasing))
        }
        before = trigger
    }
    drawWithContent {
        drawContent()
        val t = burst.value
        if (t >= 1f) return@drawWithContent
        val side = PixelUnit.toPx() * if (t < 0.6f) 2f else 1f
        val ease = 1f - (1f - t) * (1f - t)
        repeat(18) { i ->
            val angle = 2 * PI * i / 18
            val reach = size.width * (0.35f + 0.25f * ((i * 7) % 5) / 4f) * ease
            val x = center.x + (cos(angle) * reach).toFloat()
            val y = center.y + (sin(angle) * reach * 0.6).toFloat() + 60f * density * t * t
            drawRect(SparkColors[i % SparkColors.size], Offset(x, y), Size(side, side), alpha = 1f - t * t)
        }
    }
}

/**
 * Clicks for everything inside: a tap that some control took gets the generic click, and starting
 * to drag a list gets a soft tick. It only watches the gestures and takes none itself.
 */
fun Modifier.touchSounds(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        var moved = Offset.Zero
        var dragged = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val change = event.changes.firstOrNull() ?: break
            moved += change.positionChangeIgnoreConsumed()
            if (!dragged && change.pressed && change.isConsumed && moved.getDistance() > viewConfiguration.touchSlop) {
                dragged = true
                if (kotlin.math.abs(moved.y) > kotlin.math.abs(moved.x)) SoundFx.play(SoundFx.Sound.Scroll)
            }
            if (event.changes.none { it.pressed }) {
                if (!dragged && change.isConsumed && moved.getDistance() <= viewConfiguration.touchSlop) SoundFx.playTap()
                break
            }
        }
    }
}
