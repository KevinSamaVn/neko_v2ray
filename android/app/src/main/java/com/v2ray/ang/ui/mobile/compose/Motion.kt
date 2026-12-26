package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.v2ray.ang.R
import com.v2ray.ang.handler.SoundFx
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Quick with a small bounce: presses, knobs and things that pop in. */
fun <T> bouncy() = spring<T>(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

/** 0 at rest, 1 while pressed. */
@Composable
fun InteractionSource.pressAmount(): State<Float> {
    val amount = remember { Animatable(0f) }
    LaunchedEffect(this) {
        var down: Job? = null
        interactions.collect {
            when (it) {
                is PressInteraction.Press -> down = launch { amount.animateTo(1f, tween(70)) }
                // A quick tap ends before the way down is over; it still has to be seen.
                is PressInteraction.Release, is PressInteraction.Cancel -> launch {
                    down?.join()
                    amount.animateTo(0f, bouncy())
                }
            }
        }
    }
    return amount.asState()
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

/** Dialogs pop up like a speech bubble in a game. The window itself plays the way out. */
fun Modifier.popIn(): Modifier = composed {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    LaunchedEffect(window) { window?.setWindowAnimations(R.style.DialogAnimation) }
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

/**
 * Something that hovers: it rises and sinks without a stop and leans a little, above a shadow and among
 * twinkling pixels. All of it is drawn, so that nothing is measured or composed again while it moves.
 */
fun Modifier.floating(): Modifier = composed {
    val time = rememberInfiniteTransition(label = "float").animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "float")
    val shadow = LocalPixelColors.current.ink
    drawBehind {
        val turn = 2 * PI.toFloat() * time.value
        val low = (sin(turn) + 1) / 2
        val wide = size.width * (0.5f + 0.18f * low)
        drawOval(shadow, Offset(center.x - wide / 2, size.height + 14.dp.toPx()), Size(wide, 8.dp.toPx()), alpha = 0.12f + 0.16f * low)
        repeat(10) { i ->
            // Each rises on its own way beside the picture and lights up in the middle of it.
            val way = (time.value + i * 0.37f) % 1f
            val side = if (i % 2 == 0) -1 else 1
            val x = center.x + side * size.width * (0.56f + 0.05f * (i * 3 % 5)) + sin(turn + i) * 5.dp.toPx()
            val y = size.height * (1.02f - 1.05f * way)
            val light = sin(PI.toFloat() * way)
            val pixel = (if (i % 3 == 0) 6 else 4).dp.toPx() * (0.5f + 0.5f * light)
            drawRect(SparkColors[i % SparkColors.size], Offset(x - pixel / 2, y - pixel / 2), Size(pixel, pixel), alpha = light)
        }
    }.graphicsLayer {
        val turn = 2 * PI.toFloat() * time.value
        translationY = sin(turn) * 9.dp.toPx()
        rotationZ = cos(turn) * 1.6f
    }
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
    var times by remember { mutableIntStateOf(0) }
    var before by remember { mutableStateOf(trigger) }
    LaunchedEffect(trigger) {
        if (trigger && !before) times++
        before = trigger
    }
    sparks(times)
}

/** Throws them each time [times] changes; 0 is rest. */
fun Modifier.sparks(times: Int): Modifier = composed {
    val burst = remember { Animatable(1f) }
    LaunchedEffect(times) {
        if (times == 0) return@LaunchedEffect
        burst.snapTo(0f)
        burst.animateTo(1f, tween(750, easing = LinearEasing))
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
