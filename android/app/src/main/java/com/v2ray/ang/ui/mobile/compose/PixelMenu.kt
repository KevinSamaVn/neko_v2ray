package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/**
 * A framed menu that unrolls from its button. The one of Material starts to move while its rows are still being
 * built, which swallows most of the way and looks like a jump; this one waits for them.
 * It is a window of its own, so it has to listen for taps itself.
 */
@Composable
fun PixelMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit
) {
    val shown = remember { Animatable(0f) }
    var isThere by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (expanded) {
            isThere = true
            // The frame that builds the window and its rows, and the one that draws them.
            repeat(2) { withFrameNanos {} }
            shown.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
        } else if (isThere) {
            shown.animateTo(0f, tween(140))
            isThere = false
        }
    }
    if (!isThere) return
    Popup(MenuPosition, onDismissRequest, PopupProperties(focusable = true)) {
        Surface(
            modifier = Modifier
                // Room for the shadow and the small bounce.
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .graphicsLayer {
                    val s = shown.value
                    transformOrigin = TransformOrigin(1f, 0f)
                    scaleX = 0.7f + 0.3f * s
                    scaleY = 0.5f + 0.5f * s
                    translationY = (s - 1f) * 12.dp.toPx()
                    alpha = (s * 1.6f).coerceIn(0f, 1f)
                },
            color = containerColor,
            shape = DefaultPixelShape,
            border = pixelBorder(),
            shadowElevation = 3.dp
        ) {
            Column(
                modifier
                    .touchSounds()
                    .padding(vertical = 8.dp)
                    .width(IntrinsicSize.Max)
                    .verticalScroll(scrollState),
                content = content
            )
        }
    }
}

/** Under the button and in line with its outer edge, or above it where there is no room below. */
private object MenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val isLeft = anchorBounds.center.x < windowSize.width / 2
        val x = if (isLeft) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val below = anchorBounds.bottom
        val y = if (below + popupContentSize.height <= windowSize.height) below else anchorBounds.top - popupContentSize.height
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        )
    }
}
