package com.v2ray.ang.ui.mobile.tour

import android.animation.ValueAnimator
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.bouncy
import com.v2ray.ang.ui.mobile.compose.spriteFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val Scrim = Color(0xBD060314)
private val Gold = Color(0xFFFFD34D)
private val Outline = Color(0xFF2A1830)

/** Milliseconds per letter, and how long each one hops. */
private const val LETTER_MS = 30L
private const val HOP_SECONDS = 0.24f

/**
 * The guide, as in a game: everything goes dark but the place it talks about, and Neko says in a bubble
 * what it is for, letter by letter with a pip each. A tap finishes the sentence, the next one goes on.
 */
@Composable
fun TourOverlay(state: TourState, drawer: DrawerState) {
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { state.overlay = it }
    ) {
        val context = LocalContext.current
        val steps = state.steps
        if (steps.isNotEmpty()) {
            val art by produceState<NekoArt?>(null) { value = withContext(Dispatchers.Default) { NekoArt.load(context) } }
            art?.let { Running(state, steps, drawer, it) }
        }
    }
}

@Composable
private fun Running(state: TourState, steps: List<TourStep>, drawer: DrawerState, art: NekoArt) {
    val actor = remember { NekoActor(art) }
    val still = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled() }
    var index by remember { mutableIntStateOf(0) }
    val step = steps[index]
    val speech = Speech.parse(stringResource(step.text))
    var shown by remember { mutableIntStateOf(0) }
    /** Letters below this one have finished hopping. */
    var settled by remember { mutableIntStateOf(0) }
    var clock by remember { mutableFloatStateOf(0f) }
    val shownAt = remember { FloatArray(1000) }
    var target by remember { mutableStateOf<Rect?>(null) }
    val pop = remember { Animatable(0f) }

    var closing by remember { mutableStateOf(false) }
    fun next() {
        when {
            closing -> Unit
            shown < speech.length -> {
                shown = speech.length
                settled = speech.length
            }

            index < steps.lastIndex -> index++
            else -> closing = true
        }
    }

    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        SoundFx.play(SoundFx.Sound.Close)
        drawer.close()
        state.end()
    }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withInfiniteAnimationFrameNanos { now ->
            val seconds = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            actor.update(seconds)
            clock += seconds
        }
    }
    LaunchedEffect(index) {
        shown = 0
        settled = 0
        pop.snapTo(if (still) 1f else 0f)
        SoundFx.play(if (index == 0) SoundFx.Sound.Open else SoundFx.Sound.Swipe)
        val spot = step.spot
        if (spot?.inDrawer == true) drawer.open() else drawer.close()
        if (spot?.inDrawer == true) state.bringIntoView(spot)
        target = spot?.let(state::find)
        actor.set(step.pose, step.face)
        actor.jump(if (index == 0) 54f else 38f)
        if (step.pose == "cheer" || step.pose == "hug") actor.throwHearts(3)
        pop.animateTo(1f, bouncy())
    }
    // Follows the place, which moves while lists load or panels unfold.
    LaunchedEffect(index) {
        val spot = step.spot ?: return@LaunchedEffect
        while (true) {
            delay(50)
            state.find(spot)?.let { target = it }
        }
    }
    LaunchedEffect(index) {
        if (still) {
            shown = speech.length
            settled = speech.length
            return@LaunchedEffect
        }
        delay(if (step.spot?.inDrawer == true && !drawer.isOpen) 380 else 120)
        actor.talking = true
        try {
            while (shown < speech.length) {
                shownAt[shown.coerceAtMost(shownAt.lastIndex)] = clock
                if (speech.isSpoken(shown)) SoundFx.talk()
                shown++
                delay(LETTER_MS)
            }
        } finally {
            actor.talking = false
        }
        delay((HOP_SECONDS * 1000).toLong())
        settled = speech.length
    }

    BackHandler { closing = true }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { next() }
    ) {
        val density = LocalDensity.current
        val pad = with(density) { 6.dp.toPx() }
        val screen = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        // Nothing in particular: the light shrinks to nothing in the middle.
        val goal = target?.inflate(pad) ?: Rect(Offset(screen.width / 2, screen.height * 0.42f), 0f)
        val hole by animateRectAsState(goal, tween(if (still) 0 else 350), label = "light")
        Canvas(Modifier.fillMaxSize()) { drawDarkness(hole, clock) }

        val cell = with(density) { (1.8.dp.toPx()).roundToInt().coerceAtLeast(1) }
        val catSize = with(density) { androidx.compose.ui.unit.DpSize((NekoActor.WIDTH * cell).toDp(), (NekoActor.HEIGHT * cell).toDp()) }
        TipLayout(target?.inflate(pad), onPointing = { left -> if (step.pose == "point") actor.mirrored = left }) {
            Arrow(Modifier.layoutId("arrow"), pop.value)
            PixelPanel(
                modifier = Modifier
                    .layoutId("panel")
                    .graphicsLayer {
                        val s = 0.94f + 0.06f * pop.value
                        scaleX = s
                        scaleY = s
                        alpha = pop.value.coerceIn(0f, 1f)
                        translationY = (1 - pop.value) * 14.dp.toPx()
                    },
                solid = true,
                contentPadding = PaddingValues(start = 4.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
            ) {
                Row {
                    Spacer(Modifier.width(catSize.width - 14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(step.title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        SpeechText(speech, art.icons, shown, settled, shownAt) { clock }
                        Footer(index + 1, steps.size, done = shown >= speech.length, onSkip = { closing = true })
                    }
                }
            }
            Canvas(
                Modifier
                    .layoutId("cat")
                    .size(catSize)
                    .graphicsLayer {
                        translationY = (1 - pop.value) * 40.dp.toPx()
                        val s = 0.6f + 0.4f * pop.value
                        scaleX = s
                        scaleY = s
                        alpha = pop.value.coerceIn(0f, 1f)
                    }
            ) {
                clock // Redraws with every frame.
                with(actor) { draw(cell) }
            }
        }
    }
}

private fun DrawScope.drawDarkness(hole: Rect, clock: Float) {
    if (hole.width < 1f) {
        drawRect(Scrim)
        return
    }
    drawRect(Scrim, Offset.Zero, Size(size.width, max(0f, hole.top)))
    drawRect(Scrim, Offset(0f, hole.bottom), Size(size.width, max(0f, size.height - hole.bottom)))
    drawRect(Scrim, Offset(0f, hole.top), Size(max(0f, hole.left), hole.height))
    drawRect(Scrim, Offset(hole.right, hole.top), Size(max(0f, size.width - hole.right), hole.height))
    val line = 3.dp.toPx()
    fun ring(around: Rect, color: Color, alpha: Float = 1f) =
        drawRect(color, around.topLeft, around.size, alpha, Stroke(line))
    ring(hole.inflate(line * 1.5f), Outline)
    ring(hole.inflate(line * 0.5f), Gold)
    // A golden ring keeps running outward, saying "here".
    val t = clock / 1.2f % 1f
    ring(hole.inflate(line * 1.5f + t * 14.dp.toPx()), Gold, 0.9f * (1 - t))
}

/** Puts the bubble below or above the lit place, with an arrow to it and Neko standing at its left end. */
@Composable
private fun TipLayout(target: Rect?, onPointing: (left: Boolean) -> Unit, content: @Composable () -> Unit) {
    val insets = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    Layout(content, Modifier.fillMaxSize()) { measurables, constraints ->
        val margin = 10.dp.roundToPx()
        val gap = 14.dp.roundToPx()
        val leftEdge = insets.getLeft(this, direction) + margin
        val rightEdge = constraints.maxWidth - insets.getRight(this, direction) - margin
        val topEdge = insets.getTop(this) + margin
        val bottomEdge = constraints.maxHeight - insets.getBottom(this) - margin
        val width = min(440.dp.roundToPx(), rightEdge - leftEdge)
        fun child(id: String) = measurables.first { it.layoutId == id }
        val panel = child("panel").measure(Constraints.fixedWidth(width))
        val cat = child("cat").measure(Constraints())
        val arrow = child("arrow").measure(Constraints())
        // Neko is usually taller than the bubble and looks out over its top.
        val head = max(0, cat.height + 6.dp.roundToPx() - panel.height)

        val center = target?.center?.x ?: (constraints.maxWidth / 2f)
        val left = (center - width / 2).roundToInt().coerceIn(leftEdge, max(leftEdge, rightEdge - width))
        val lowest = max(topEdge + head, bottomEdge - panel.height)
        val top: Int
        var below = true
        if (target == null) {
            top = (constraints.maxHeight * 0.42f - panel.height / 2).roundToInt()
        } else {
            // Only a head that would cover the lit place needs room of its own.
            val covers = target.left < left + cat.width && target.right > left
            val under = target.bottom.roundToInt() + gap + if (covers) head else 0
            val over = target.top.roundToInt() - gap - panel.height
            below = under <= lowest || constraints.maxHeight - target.bottom > target.top
            top = if (below) under else over
        }
        val y = top.coerceIn(topEdge + head, lowest)
        val catX = left - 6.dp.roundToPx()
        val catY = y + panel.height - cat.height - 6.dp.roundToPx()
        layout(constraints.maxWidth, constraints.maxHeight) {
            panel.place(left, y)
            if (target != null) {
                val x = (center - arrow.width / 2).roundToInt().coerceIn(left + 10.dp.roundToPx(), left + width - 10.dp.roundToPx() - arrow.width)
                if (below) arrow.place(x, y - arrow.height)
                else arrow.placeWithLayer(x, y + panel.height) { rotationZ = 180f }
                onPointing(center < catX + cat.width / 2)
            }
            cat.place(catX, catY)
        }
    }
}

@Composable
private fun Arrow(modifier: Modifier, shown: Float) = Canvas(modifier.size(16.dp, 10.dp)) {
    val path = Path().apply {
        moveTo(size.width / 2, 0f)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }
    drawPath(path, Gold, shown.coerceIn(0f, 1f))
}

@Composable
private fun Footer(number: Int, count: Int, done: Boolean, onSkip: () -> Unit) = Row(
    Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp)
) {
    val raised = spriteFrame(350, 350) == 1
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Text(if (done) "$number/$count" else "", style = MaterialTheme.typography.bodySmall, color = color)
    Spacer(Modifier.weight(1f))
    // "Go on": hops up and down once the sentence is finished.
    Canvas(Modifier.size(14.dp, 12.dp)) {
        if (!done) return@Canvas
        val y = if (raised) 0f else 3.dp.toPx()
        drawPath(Path().apply {
            moveTo(0f, y)
            lineTo(size.width, y)
            lineTo(size.width / 2, y + 8.dp.toPx())
            close()
        }, Gold)
    }
    PixelButton(
        onClick = onSkip,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        minHeight = 36.dp,
        contentPadding = PaddingValues(horizontal = 10.dp)
    ) { Text(stringResource(R.string.tour_skip), maxLines = 1) }
}

/** A sentence whose pixel icons are held by object replacement characters. */
internal class Speech(val text: String, val icons: List<Pair<Int, String>>) {
    val length get() = text.length
    val plain get() = text.replace(ICON.toString(), "").trim()

    fun isSpoken(index: Int) = text[index].let { it.isLetterOrDigit() || it == ICON }

    companion object {
        const val ICON = '\uFFFC'
        private val NAME = Regex("\\{([a-z]+)\\}")

        fun parse(source: String): Speech {
            val icons = ArrayList<Pair<Int, String>>()
            val text = StringBuilder()
            // One character per letter, however the accents were typed.
            val composed = Normalizer.normalize(source, Normalizer.Form.NFC)
            var from = 0
            NAME.findAll(composed).forEach {
                text.append(composed, from, it.range.first)
                icons += text.length to it.groupValues[1]
                text.append(ICON)
                from = it.range.last + 1
            }
            text.append(composed, from, composed.length)
            return Speech(text.toString(), icons)
        }
    }
}

@Composable
private fun SpeechText(
    speech: Speech,
    icons: Map<String, ImageBitmap>,
    shown: Int,
    settled: Int,
    shownAt: FloatArray,
    clock: () -> Float
) = BoxWithConstraints(
    Modifier
        .fillMaxWidth()
        .clearAndSetSemantics {
            contentDescription = speech.plain
            liveRegion = LiveRegionMode.Polite
        }
) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    val width = constraints.maxWidth
    // The whole sentence is laid out at once, so that nothing moves while it appears.
    val layout = remember(speech.text, width, style) {
        measurer.measure(
            AnnotatedString(speech.text),
            style,
            constraints = Constraints(maxWidth = width),
            placeholders = speech.icons.map { (at, _) ->
                AnnotatedString.Range(Placeholder(24.sp, 20.sp, PlaceholderVerticalAlign.TextCenter), at, at + 1)
            }
        )
    }
    val height = with(LocalDensity.current) { layout.size.height.toDp() }
    Canvas(Modifier.fillMaxWidth().padding(0.dp).size(maxWidth, height)) {
        var calm = settled
        val now = clock()
        while (calm < shown && now - shownAt[calm.coerceAtMost(shownAt.lastIndex)] >= HOP_SECONDS) calm++
        drawSettled(layout, calm)
        speech.icons.forEachIndexed { i, (at, name) -> if (at < calm) drawIcon(layout.placeholderRects[i], icons[name]) }
        for (i in calm until min(shown, speech.length)) {
            val box = layout.getBoundingBox(i)
            val p = ((now - shownAt[i.coerceAtMost(shownAt.lastIndex)]) / HOP_SECONDS).coerceIn(0f, 1f)
            val (rise, grown) = if (p < 0.6f) (7f - 11f * p / 0.6f) to (0.6f + 0.55f * p / 0.6f) else (-4f * (1 - p) / 0.4f) to (1.15f - 0.15f * (p - 0.6f) / 0.4f)
            val up = rise.dp.toPx()
            withTransform({
                translate(0f, up)
                scale(grown, grown, box.center)
            }) {
                val icon = speech.icons.indexOfFirst { it.first == i }
                if (icon >= 0) drawIcon(layout.placeholderRects[icon], icons[speech.icons[icon].second])
                else clipRect(box.left, box.top, box.right, box.bottom) { drawText(layout) }
            }
        }
    }
}

/** The first [count] letters. */
private fun DrawScope.drawSettled(layout: TextLayoutResult, count: Int) {
    if (count <= 0) return
    if (count >= layout.layoutInput.text.length) return drawText(layout)
    val last = layout.getLineForOffset(count)
    if (last > 0) clipRect(bottom = layout.getLineTop(last)) { drawText(layout) }
    clipRect(top = layout.getLineTop(last), right = layout.getHorizontalPosition(count, true), bottom = layout.getLineBottom(last)) {
        drawText(layout)
    }
}

/** A pixel icon on its own little cream tile. */
private fun DrawScope.drawIcon(place: Rect?, icon: ImageBitmap?) {
    if (place == null || icon == null) return
    val cell = (min(place.width, place.height) / 10).toInt().coerceAtLeast(1)
    val side = icon.width * cell
    val left = (place.center.x - side / 2).roundToInt()
    val top = (place.center.y - icon.height * cell / 2).roundToInt()
    fun tile(grow: Int, color: Color) = drawRoundRect(
        color,
        Offset((left - grow).toFloat(), (top - grow).toFloat()),
        Size((side + 2 * grow).toFloat(), (icon.height * cell + 2 * grow).toFloat()),
        CornerRadius(cell.toFloat())
    )
    tile(cell * 2, Color(0xFF2B1A16))
    tile(cell, Color(0xFFFFF7E3))
    drawImage(icon, dstOffset = IntOffset(left, top), dstSize = IntSize(side, icon.height * cell), filterQuality = FilterQuality.None)
}
