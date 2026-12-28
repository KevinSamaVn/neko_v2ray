package com.v2ray.ang.ui.mobile.compose

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize

/** Android 12 brought the blur. Older phones get a plain see-through panel. */
val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The user's picture as drawn behind all screens, for what looks through it. */
val LocalPictureLayer = compositionLocalOf<GraphicsLayer?> { null }

/** Draws as usual and keeps the drawing, so that [frosted] can show it again. */
fun Modifier.keepIn(layer: GraphicsLayer): Modifier = if (!canBlur) this else drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

/** Frosted glass: what [layers] hold behind this place, blurred. The layers must start at the corner of the window. */
@Composable
fun Modifier.frosted(vararg layers: GraphicsLayer?): Modifier {
    if (!canBlur) return this
    val glass = rememberGraphicsLayer()
    val page = LocalPixelColors.current.page
    var at by remember { mutableStateOf(Offset.Zero) }
    return onPlaced { at = it.positionInRoot() }.drawBehind {
        // The panel's own shadow stays clear.
        val face = Size(size.width, size.height - PixelUnit.toPx())
        glass.renderEffect = BlurEffect(18.dp.toPx(), 18.dp.toPx(), TileMode.Clamp)
        glass.record(size = face.toIntSize()) {
            drawRect(page)
            translate(-at.x, -at.y) { layers.forEach { if (it != null) drawLayer(it) } }
        }
        val outline = DefaultPixelShape.createOutline(face, layoutDirection, this)
        if (outline is Outline.Generic) clipPath(outline.path) { drawLayer(glass) }
    }
}
