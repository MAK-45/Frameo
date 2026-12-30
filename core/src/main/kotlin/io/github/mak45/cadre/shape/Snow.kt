package io.github.mak45.cadre.shape

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.Random

/** Un relief au hasard, doux, toujours le même pour une même [seed]. Il se répète toutes les [PERIOD] unités. */
class Noise(seed: Long) {
    private val heights = Random(seed).let { random -> FloatArray(PERIOD * PERIOD) { random.nextFloat() } }

    /** Entre 0 et 1. Chaque couche de [layers] ajoute des détails deux fois plus fins. */
    fun at(x: Float, y: Float, layers: Int): Float {
        var sum = 0f
        var total = 0f
        var weight = 1f
        var zoom = 1f
        repeat(layers) {
            sum += smooth(x * zoom, y * zoom) * weight
            total += weight
            weight /= 2
            zoom *= 2
        }
        return sum / total
    }

    private fun smooth(x: Float, y: Float): Float {
        val i = floor(x).toInt()
        val j = floor(y).toInt()
        val u = ease(x - i)
        val v = ease(y - j)
        val top = point(i, j) * (1 - u) + point(i + 1, j) * u
        val bottom = point(i, j + 1) * (1 - u) + point(i + 1, j + 1) * u
        return top * (1 - v) + bottom * v
    }

    private fun point(i: Int, j: Int) = heights[(i and (PERIOD - 1)) + (j and (PERIOD - 1)) * PERIOD]

    companion object {
        const val PERIOD = 64
    }
}

/** Part et arrive en douceur, de 0 à 1. */
fun ease(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

/** La neige sous un soleil bas, venu d'en haut à gauche : des couleurs de pixels, à poser les unes sur les autres. */
object Snow {
    /** Direction des ombres. */
    const val SHADOW_X = 0.885f
    const val SHADOW_Y = 0.465f

    /** Côté de l'image d'une empreinte, pour une échelle de 1. */
    const val PRINT = 60

    /** Les grandes bosses du sol : une petite image, à agrandir. */
    fun ground(width: Int, height: Int, unit: Float): IntArray {
        val noise = Noise(21)
        fun bump(x: Int, y: Int) = noise.at(x * unit / 330f, y * unit / 330f, 3) * 105f + noise.at(x * unit / 75f + 9, y * unit / 75f, 2) * 7f
        return IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val here = bump(x, y)
            val light = FLAT + ((bump(x + 1, y) - here) * SHADOW_X + (bump(x, y + 1) - here) * SHADOW_Y) / unit * -0.95f
            val far = hypot(x / width.toFloat() - 0.45f, (y / height.toFloat() - 0.45f) * 0.8f)
            val shade = 1 - 0.5f * far * far
            val t = light.coerceIn(0f, 1f)
            color(255, (96 + t * 158) * shade, (120 + t * 116) * shade, (190 + t * 48) * shade)
        }
    }

    /** Le grain de la neige : un carré de [size] pixels qui se répète sans raccord, à poser sur [ground]. */
    fun grain(size: Int): IntArray {
        val noise = Noise(5)
        val random = Random(8)
        val step = Noise.PERIOD / size.toFloat()
        // Les lignes sont décalées par un autre relief : sans cela, on devine le quadrillage.
        fun bump(x: Int, y: Int): Float {
            val bend = noise.at(y * step + 7, x * step + 3, 1) * 1.6f
            return noise.at(x * step + bend, y * step - bend, 3)
        }
        return IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            val here = bump(x, y)
            val light = -(bump(x + 1, y) - here) * SHADOW_X - (bump(x, y + 1) - here) * SHADOW_Y + (random.nextFloat() - 0.5f) * 0.16f
            if (random.nextInt(1800) == 0) color(190, 255f, 255f, 255f)
            else if (light < 0) color((-light * 300).toInt().coerceAtMost(90), 62f, 84f, 150f)
            else color((light * 330).toInt().coerceAtMost(110), 255f, 250f, 246f)
        }
    }

    /**
     * Une empreinte de botte : son creux à l'ombre et son bourrelet au soleil, sur fond transparent.
     *
     * [size] est le côté de l'image en pixels, [angle] la direction de la marche.
     */
    fun footprint(size: Int, angle: Float): IntArray {
        val step = PRINT / size.toFloat()
        val ahead = cos(angle)
        val aside = sin(angle)
        val noise = Noise(3)
        val heights = FloatArray((size + 1) * (size + 1)) { i ->
            val x = (i % (size + 1)) * step - PRINT / 2f
            val y = (i / (size + 1)) * step - PRINT / 2f
            val u = x * ahead + y * aside
            val v = -x * aside + y * ahead
            val sole = hypot((u - 5) / 12.5f, v / 7.6f)
            val heel = hypot((u + 11) / 7f, v / 6.3f)
            val edge = minOf(sole, heel) + (noise.at(x / 4.5f + 9, y / 4.5f + 9, 2) - 0.5f) * 0.16f
            val depth = 1 - ((edge - 0.78f) / 0.3f).coerceIn(0f, 1f)
            val tread = if (depth > 0.9f && sin(u * 1.9f) > 0.2f) 0.9f else 0f
            val rim = exp(-(edge - 1.24f) * (edge - 1.24f) / 0.022f) * 2.1f
            -8.5f * depth + tread + rim
        }
        return IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            val here = heights[y * (size + 1) + x]
            val slopeX = (heights[y * (size + 1) + x + 1] - here) / step
            val slopeY = (heights[(y + 1) * (size + 1) + x] - here) / step
            val facing = (0.42f - slopeX * SHADOW_X * 0.9f - slopeY * SHADOW_Y * 0.9f) / sqrt(slopeX * slopeX + slopeY * slopeY + 1)
            val light = (facing * 1.75f).coerceIn(0f, 1.25f) * (1 - 0.93f * shadow(heights, size, x, y, here, step)) - 0.735f
            val fade = ((PRINT / 2f - maxOf(abs(x * step - PRINT / 2f), abs(y * step - PRINT / 2f))) / 4f).coerceIn(0f, 1f)
            if (light < 0) color((-light / 0.735f * 235 * fade).toInt().coerceAtMost(235), 62f, 92f, 166f)
            else color((light / 0.4f * 205 * fade).toInt().coerceAtMost(205), 255f, 250f, 246f)
        }
    }

    /** Ombre portée par ce qui dépasse, entre le point et le soleil. */
    private fun shadow(heights: FloatArray, size: Int, x: Int, y: Int, here: Float, step: Float): Float {
        var most = 0f
        var far = 1.5f
        while (far < 30f) {
            val i = (x - SHADOW_X * far / step).toInt()
            val j = (y - SHADOW_Y * far / step).toInt()
            if (i < 0 || j < 0) break
            most = maxOf(most, heights[j * (size + 1) + i] - here - far * 0.36f)
            far += 1.5f
        }
        return (most / 1.3f).coerceAtMost(1f)
    }

    private const val FLAT = 0.66f

    private fun color(alpha: Int, red: Float, green: Float, blue: Float) =
        (alpha shl 24) or (red.toInt().coerceIn(0, 255) shl 16) or (green.toInt().coerceIn(0, 255) shl 8) or blue.toInt().coerceIn(0, 255)
}
