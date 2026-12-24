package com.v2ray.ang.ui.mobile.tour

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** The pixel art of the guide, the same as on you.nekovpn.org: text rows with one letter per pixel. */
class NekoArt private constructor(json: JsonObject) {

    class Part(val x: Int, val y: Int, val image: ImageBitmap?)

    private val neko = json.getAsJsonObject("neko")
    private val palette = palette(neko.getAsJsonObject("pal"))
    private val parts = HashMap<String, Part>()

    val icons: Map<String, ImageBitmap> = palette(json.getAsJsonObject("iconPal")).let { colors ->
        json.getAsJsonObject("icons").entrySet().associate { (name, rows) -> name to requireNotNull(image(rows.asJsonArray, colors)) }
    }

    val headX = neko.getAsJsonArray("head")[0].asInt
    val headY = neko.getAsJsonArray("head")[1].asInt

    val hairBack = part(neko.getAsJsonArray("hairback"))

    fun head(flick: Boolean) = parts.getOrPut("head $flick") {
        part(neko.getAsJsonObject("heads").getAsJsonArray(if (flick) "flick" else "up"))
    }

    fun body(pose: String) = parts.getOrPut("body $pose") { part(pose(pose)[0].asJsonArray) }

    /** The arm in front of the face. */
    fun arm(pose: String) = parts.getOrPut("arm $pose") { part(pose(pose)[1].asJsonArray) }

    fun face(name: String, mouth: String?): Part = parts.getOrPut("face $name $mouth") {
        val faces = neko.getAsJsonObject("faces")
        val face = (faces.get(name) ?: faces.get("base")).asJsonArray
        val pixels = Bitmap.createBitmap(34, 31, Bitmap.Config.ARGB_8888)
        fun put(x: Int, y: Int, rows: JsonArray) = forEachPixel(rows, palette) { dx, dy, color -> pixels.setPixel(x + dx, y + dy, color) }
        val eyes = neko.getAsJsonObject("eyes")
        put(neko.get("eyeL").asInt, neko.get("eyeY").asInt, eyes.getAsJsonArray(face[0].asString))
        put(neko.get("eyeR").asInt, neko.get("eyeY").asInt, eyes.getAsJsonArray(face[1].asString))
        if (face[3].asInt == 1) {
            val blush = palette.getValue('b')
            listOf(5, 6, 27, 28).forEach { pixels.setPixel(it, 23, blush) }
        }
        val shape = neko.getAsJsonObject("mouths").getAsJsonArray(mouth ?: face[2].asString)
        put(shape[0].asInt, shape[1].asInt, shape[2].asJsonArray)
        Part(0, 0, pixels.asImageBitmap())
    }

    private fun pose(name: String): JsonArray = neko.getAsJsonObject("poses").let { it.get(name) ?: it.get("stand") }.asJsonArray

    private fun part(data: JsonArray) = Part(data[0].asInt, data[1].asInt, image(data[2].asJsonArray, palette))

    companion object {
        fun load(context: Context): NekoArt =
            context.assets.open("neko_tour.json").reader().use { NekoArt(JsonParser.parseReader(it).asJsonObject) }

        private fun palette(json: JsonObject): Map<Char, Int> =
            json.entrySet().associate { (letter, color) -> letter.single() to android.graphics.Color.parseColor(color.asString) }

        private inline fun forEachPixel(rows: JsonArray, colors: Map<Char, Int>, draw: (Int, Int, Int) -> Unit) =
            rows.forEachIndexed { y, row ->
                row.asString.forEachIndexed { x, letter -> if (letter != '.') draw(x, y, colors.getValue(letter)) }
            }

        private fun image(rows: JsonArray, colors: Map<Char, Int>): ImageBitmap? {
            val width = rows.maxOfOrNull { it.asString.length } ?: 0
            if (width == 0) return null
            val pixels = Bitmap.createBitmap(width, rows.size(), Bitmap.Config.ARGB_8888)
            forEachPixel(rows, colors) { x, y, color -> pixels.setPixel(x, y, color) }
            return pixels.asImageBitmap()
        }
    }
}

/** Neko acting: breathes, blinks, twitches an ear, hops, moves the mouth while [talking]. */
class NekoActor(private val art: NekoArt) {

    private class Bit(var x: Float, var y: Float, var age: Float, val phase: Float, val color: Color)

    var talking = false
    var mirrored = false
    private var pose = "stand"
    private var face = "base"
    private var time = 0f
    private var lift = 0f
    private var speed = 0f
    private var squash = 0f
    private var blinkAt = 2f
    private var twitchAt = 4f
    private val hearts = ArrayList<Bit>()
    private val sparks = ArrayList<Bit>()

    fun set(pose: String, face: String) {
        this.pose = pose
        this.face = face
        mirrored = false
    }

    fun jump(strength: Float) {
        if (lift >= -1f) speed = -strength
    }

    fun throwHearts(count: Int) = repeat(count) { i ->
        hearts += Bit(18f + Random.nextFloat() * 24, 20f + Random.nextFloat() * 6 + i * 2, -i * 0.12f, Random.nextFloat() * 6, HeartColors[i % HeartColors.size])
    }

    fun update(seconds: Float) {
        time += seconds
        if (time > blinkAt + 0.13f) blinkAt = time + 2.2f + Random.nextFloat() * 3
        if (time > twitchAt + 0.16f) twitchAt = time + 3f + Random.nextFloat() * 5
        if (lift < 0f || speed < 0f) {
            speed += 150 * seconds
            lift += speed * seconds
            if (lift >= 0f) {
                lift = 0f
                if (speed > 15f) squash = 1f
                speed = 0f
            }
        }
        squash = (squash - seconds * 6).coerceAtLeast(0f)
        if (Random.nextFloat() < seconds * 2.2f && sparks.size < 4) {
            sparks += Bit(2 + Random.nextFloat() * (WIDTH - 6), 2 + Random.nextFloat() * 30, 0f, 0f, Color(0xFFFFF3A0))
        }
        sparks.forEach { it.age += seconds }
        sparks.removeAll { it.age >= 0.6f }
        hearts.forEach {
            it.age += seconds
            it.y -= seconds * 16
            it.x += cos(it.age * 6 + it.phase) * seconds * 6
        }
        hearts.removeAll { it.age >= 1.6f }
    }

    /** Draws on [WIDTH] x [HEIGHT] cells of [cell] pixels each. */
    fun DrawScope.draw(cell: Int) {
        fun block(x: Float, y: Float, w: Float, h: Float, color: Color, alpha: Float = 1f) {
            val left = (x * cell).roundToInt()
            val top = (y * cell).roundToInt()
            drawRect(color, Offset(left.toFloat(), top.toFloat()), Size((w * cell).roundToInt().toFloat(), (h * cell).roundToInt().toFloat()), alpha)
        }

        fun part(part: NekoArt.Part, x: Float, y: Float) {
            val image = part.image ?: return
            drawImage(
                image,
                dstOffset = IntOffset(((x + part.x) * cell).roundToInt(), ((y + part.y) * cell).roundToInt()),
                dstSize = IntSize(image.width * cell, image.height * cell),
                filterQuality = FilterQuality.None
            )
        }

        val high = (-lift / 10).coerceIn(0f, 1f)
        val shadow = 22 - 8 * high
        block(LEFT + 28 - shadow / 2, 62f, shadow, 2f, ShadowColor, 0.22f - 0.1f * high)
        block(LEFT + 31 - shadow / 2, 64f, shadow - 6, 1f, ShadowColor, 0.22f - 0.1f * high)

        withTransform({
            if (mirrored) scale(-1f, 1f, Offset(size.width / 2, 0f))
            translate(0f, ((TOP + lift + squash * 2.1f) * cell).roundToInt().toFloat())
            if (squash > 0f) scale(1 + squash * 0.07f, 1 - squash * 0.07f, Offset((LEFT + 28) * cell, 58f * cell))
        }) {
            val headX = LEFT + art.headX
            val headY = art.headY + (sin(time * 3.2f) * 1.2f).roundToInt() / 2f
            part(art.hairBack, LEFT + sin(time * 1.7f) * 0.4f, 0f)
            part(art.body(pose), LEFT, 0f)
            part(art.head(flick = time > twitchAt), headX, headY)
            val mouth = if (talking && (time * 9).toInt() % 2 == 1) "open" else null
            part(art.face(if (face == "base" && time > blinkAt) "blink" else face, mouth), headX, headY)
            part(art.arm(pose), LEFT, 0f)
        }

        sparks.forEach {
            val p = sin(it.age / 0.6f * PI.toFloat()) * 3
            if (p > 0.4f) block(it.x, it.y, 1f, 1f, it.color)
            if (p > 1.2f) {
                block(it.x - 1, it.y, 3f, 1f, it.color)
                block(it.x, it.y - 1, 1f, 3f, it.color)
            }
        }
        hearts.forEach {
            val alpha = ((1.6f - it.age) * 2).coerceIn(0f, 1f)
            Heart.forEach { (x, y) -> block(it.x + x, it.y + y, 1f, 1f, it.color, alpha) }
        }
    }

    companion object {
        const val WIDTH = 60
        const val HEIGHT = 70
        private const val LEFT = 2f
        private const val TOP = 4f
        private val ShadowColor = Color(0xFF140A28)
        private val HeartColors = listOf(Color(0xFFFF6FA1), Color(0xFFFF9CC2), Color(0xFFFFD34D), Color(0xFFE0477F))
        private val Heart = listOf(1 to 0, 3 to 0, 0 to 1, 1 to 1, 2 to 1, 3 to 1, 4 to 1, 1 to 2, 2 to 2, 3 to 2, 2 to 3)
    }
}
