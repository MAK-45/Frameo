package io.github.mak45.cadre.shape

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Un chiffre tracé d'un seul trait, comme avec un fil ou des pas. Il tient dans une case de 60 × 100.
 *
 * [x] et [y] donnent un point du trait, de 0 (le début) à 1 (la fin), en avançant à vitesse constante.
 */
class Stroke internal constructor(private val xs: FloatArray, private val ys: FloatArray, val length: Float) {
    /** Là où le trait touche le bas de sa case, au plus près du milieu. */
    val foot: Float = xs.indices.filter { ys[it] > LOW }.minByOrNull { abs(xs[it] - WIDTH / 2) }!!.let { xs[it] }

    fun x(t: Float) = read(xs, t)
    fun y(t: Float) = read(ys, t)

    /** Direction du trait, en radians. */
    fun angle(t: Float): Float {
        val from = (t - NEAR).coerceIn(0f, 1f - 2 * NEAR)
        return atan2(y(from + 2 * NEAR) - y(from), x(from + 2 * NEAR) - x(from))
    }

    private fun read(values: FloatArray, t: Float): Float {
        val at = t.coerceIn(0f, 1f) * (values.size - 1)
        val i = at.toInt().coerceAtMost(values.size - 2)
        return values[i] + (values[i + 1] - values[i]) * (at - i)
    }

    companion object {
        const val WIDTH = 60f
        const val HEIGHT = 100f
        private const val LOW = 94.5f
        private const val NEAR = 0.006f
        private const val POINTS = 160
        private const val PIECES = 24

        /** Les dix chiffres. Le 0 et le 8 partent du bas et y reviennent. */
        val DIGITS: List<Stroke> = listOf(
            "M30 96 C50 96 56 74 56 50 C56 26 50 4 30 4 C10 4 4 26 4 50 C4 74 10 96 30 96",
            "M14 24 C24 20 32 12 36 4 L36 96",
            "M8 26 C8 10 18 4 30 4 C44 4 52 14 52 27 C52 44 34 62 6 96 L54 96",
            "M9 18 C14 8 22 4 31 4 C44 4 51 13 51 25 C51 39 41 47 26 47 C42 47 54 56 54 71 C54 87 44 96 30 96 C18 96 10 90 6 79",
            "M44 96 L44 4 L5 68 L57 68",
            "M50 4 L16 4 L11 45 C16 41 23 38 31 38 C45 38 55 49 55 66 C55 85 44 96 30 96 C18 96 10 90 6 80",
            "M46 5 C24 14 5 42 5 68 C5 86 15 96 30 96 C45 96 55 85 55 69 C55 53 45 44 31 44 C18 44 9 52 6 63",
            "M6 4 L54 4 C40 32 28 62 24 96",
            "M30 96 C44 96 56 88 56 73 C56 60 48 50 30 47 C14 45 8 36 8 26 C8 12 18 4 30 4 C42 4 52 12 52 26 " +
                "C52 36 46 45 30 47 C12 50 4 60 4 73 C4 88 16 96 30 96",
            "M54 37 C51 48 42 56 29 56 C15 56 5 47 5 31 C5 15 15 4 30 4 C45 4 55 14 55 32 C55 58 36 86 14 96",
        ).map(::stroke)

        private fun stroke(drawing: String): Stroke {
            val xs = ArrayList<Float>()
            val ys = ArrayList<Float>()
            trace(drawing, object : Pen {
                override fun move(x: Float, y: Float) = add(x, y)
                override fun line(x: Float, y: Float) = add(x, y)
                override fun close() = Unit
                override fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) {
                    val fromX = xs.last()
                    val fromY = ys.last()
                    for (i in 1..PIECES) {
                        val t = i / PIECES.toFloat()
                        add(bezier(fromX, x1, x2, x, t), bezier(fromY, y1, y2, y, t))
                    }
                }

                private fun add(x: Float, y: Float) {
                    xs += x
                    ys += y
                }
            })
            return even(xs, ys)
        }

        private fun bezier(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
            val u = 1 - t
            return u * u * u * a + 3 * u * u * t * b + 3 * u * t * t * c + t * t * t * d
        }

        /** Le même trait, avec des points à égale distance les uns des autres. */
        private fun even(xs: List<Float>, ys: List<Float>): Stroke {
            val reached = FloatArray(xs.size)
            for (i in 1 until xs.size) reached[i] = reached[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
            val length = reached.last()
            val evenX = FloatArray(POINTS)
            val evenY = FloatArray(POINTS)
            var at = 1
            for (i in 0 until POINTS) {
                val goal = length * i / (POINTS - 1)
                while (at < xs.size - 1 && reached[at] < goal) at++
                val part = ((goal - reached[at - 1]) / (reached[at] - reached[at - 1])).coerceIn(0f, 1f)
                evenX[i] = xs[at - 1] + (xs[at] - xs[at - 1]) * part
                evenY[i] = ys[at - 1] + (ys[at] - ys[at - 1]) * part
            }
            return Stroke(evenX, evenY, length)
        }
    }
}

/**
 * Où écrire les quatre chiffres de l'heure : sur une ligne en paysage, les heures au-dessus des minutes en portrait.
 *
 * [scale] est la taille d'une unité de [Stroke] à l'écran.
 */
class HourLayout(width: Float, height: Float, date: Boolean) {
    val stacked = height > width
    val scale: Float
    private val left: Float
    private val top: Float

    init {
        val columns = if (stacked) STEP + Stroke.WIDTH else 3 * STEP + COLON + Stroke.WIDTH
        val rows = if (stacked) ROW + Stroke.HEIGHT else Stroke.HEIGHT
        scale = minOf(width / (columns + 2 * SIDE), height * (if (stacked) 0.66f else 0.54f) / rows)
        left = (width - columns * scale) / 2
        top = height * (if (date) 0.465f else 0.5f) - rows * scale / 2
    }

    fun x(digit: Int) = left + scale * if (stacked) digit % 2 * STEP else digit * STEP + digit / 2 * COLON
    fun y(digit: Int) = top + scale * if (stacked) digit / 2 * ROW else 0f

    /** Milieu des deux-points. Il n'y en a pas en portrait. */
    val colonX get() = (x(1) + x(2) + Stroke.WIDTH * scale) / 2

    private companion object {
        const val STEP = 65f
        const val COLON = 15f
        const val ROW = 128f
        const val SIDE = 13f
    }
}
