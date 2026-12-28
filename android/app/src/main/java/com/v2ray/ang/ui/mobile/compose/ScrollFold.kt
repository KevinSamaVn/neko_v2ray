package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Hears the lists below scroll, and folds something away until they rest. */
@Stable
class ScrollFold(private val scope: CoroutineScope) : NestedScrollConnection {
    private val shown = Animatable(1f)
    private var folding: Job? = null
    private var returning: Job? = null
    internal val part get() = shown.value
    internal val isGone by derivedStateOf { shown.value < 0.02f }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // Sideways is the pager. A list that cannot scroll takes nothing.
        if (consumed.y != 0f) {
            if (folding == null) folding = scope.launch { shown.animateTo(0f, tween(260, easing = FastOutSlowInEasing)) }
            returning?.cancel()
            returning = scope.launch {
                delay(REST_MS)
                comeBack()
            }
        }
        // Pulled beyond the top: there is nothing left to make room for.
        if (available.y > 0f && consumed.y == 0f && folding != null) {
            returning?.cancel()
            returning = scope.launch { comeBack() }
        }
        return Offset.Zero
    }

    private suspend fun comeBack() {
        folding = null
        shown.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }

    private companion object {
        /** How long the lists must be still. A finger that pauses for a moment does not count. */
        const val REST_MS = 350L
    }
}

@Composable
fun rememberScrollFold(): ScrollFold {
    val scope = rememberCoroutineScope()
    return remember { ScrollFold(scope) }
}

/** Fades away from the bottom up, and comes back from the top down. It keeps its place: what lies around it never moves. */
fun Modifier.foldUp(fold: ScrollFold): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        // Not placed while it is gone, so that touches reach what lies below.
        layout(placeable.width, placeable.height) { if (!fold.isGone) placeable.place(0, 0) }
    }
    .graphicsLayer {
        // Only while it moves: the mask needs a buffer of its own.
        compositingStrategy = if (fold.part < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
    .drawWithContent {
        drawContent()
        val part = fold.part
        if (part < 1f) {
            val soft = size.height * 0.45f
            val edge = (size.height + soft) * part
            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), edge - soft, edge), blendMode = BlendMode.DstIn)
        }
    }
