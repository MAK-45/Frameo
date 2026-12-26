package io.github.mak45.cadre

import io.github.mak45.cadre.shape.FrameGovernor
import io.github.mak45.cadre.shape.Pen
import io.github.mak45.cadre.shape.Shape
import io.github.mak45.cadre.shape.ShapeBuilder
import io.github.mak45.cadre.shape.Spring
import io.github.mak45.cadre.shape.Wheel
import io.github.mak45.cadre.shape.arc
import io.github.mak45.cadre.shape.roundedRect
import io.github.mak45.cadre.shape.trace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class ShapeTest {
    private val rounded = roundedRect(-1f, -0.5f, 1f, 0.5f, top = 0.2f, bottom = 0f)

    @Test
    fun `chaque triangle est tourne du cote que montre sa surface`() {
        val shapes = mapOf(
            "plaque" to ShapeBuilder().plate(-1f, -1f, 1f, 1f),
            "pièce découpée" to ShapeBuilder().cut(rounded, front = 0.1f, back = -0.1f, bevel = 0.03f),
            "carte bombée" to ShapeBuilder().cut(rounded, front = 0.1f, back = 0f, bevel = 0.03f, closeBack = false, bulge = 0.4f),
            "arêtes vives" to ShapeBuilder().cut(roundedRect(0f, 0f, 1f, 1f, 0f), front = 1f, back = 0f),
            "cylindre fermé" to ShapeBuilder().turn(floatArrayOf(0f, -1f, 1f, -1f, 1f, 1f, 0f, 1f), sides = 24),
            "dôme" to ShapeBuilder().turn(arc(0f, 0f, 1f, 0f, 90f, 8), sides = 24),
            "pièce posée de travers" to ShapeBuilder().placed(x = 3f, turnX = 40f, turnY = 70f, turnZ = 110f) {
                cut(rounded, front = 0.1f, back = -0.1f, bevel = 0.03f)
            },
        )
        for ((name, builder) in shapes) {
            val shape = builder.build()
            assertTrue(name, shape.indices.isNotEmpty())
            shape.triangles().forEach { (a, b, c) ->
                val side = cross(minus(shape.at(b), shape.at(a)), minus(shape.at(c), shape.at(a)))
                val facing = (0..2).map { i -> listOf(a, b, c).map { shape.direction(it)[i] }.sum() }
                val area = sqrt(dot(side, side))
                if (area > 1e-7f) assertTrue("$name : un triangle est à l'envers", dot(side, facing) > 0)
            }
            for (i in 0 until shape.size) assertEquals("$name : direction de longueur 1", 1f, dot(shape.direction(i), shape.direction(i)), 0.001f)
        }
    }

    @Test
    fun `une piece decoupee garde ses dimensions et sa texture`() {
        val shape = ShapeBuilder().cut(rounded, front = 0.1f, back = -0.1f, bevel = 0.03f, frame = floatArrayOf(-1f, -1f, 1f, 1f)).build()
        val points = (0 until shape.size).map { shape.at(it) }
        assertEquals(1f, points.maxOf { it[0] }, 0.0001f)
        assertEquals(-0.5f, points.minOf { it[1] }, 0.0001f)
        assertEquals(0.1f, points.maxOf { it[2] }, 0.0001f)
        // La texture couvre un carré deux fois plus haut que la pièce : on n'en voit que le milieu, le haut étant à 0.
        val heights = (0 until shape.size).map { shape.vertices[it * Shape.STRIDE + 7] }
        assertEquals(0.25f, heights.min(), 0.001f)
        assertEquals(0.75f, heights.max(), 0.001f)
    }

    @Test
    fun `une piece tournee est lisse en rond et nette aux angles vifs`() {
        val cylinder = ShapeBuilder().turn(floatArrayOf(0f, 0f, 2f, 0f, 2f, 1f, 0f, 1f), sides = 32).build()
        val directions = (0 until cylinder.size).map { cylinder.direction(it) }
        assertTrue("dessus, dessous et côtés, sans rien entre les deux", directions.all { abs(it[1]) < 0.001f || abs(it[1]) > 0.999f })
        val dome = ShapeBuilder().turn(arc(0f, 0f, 1f, 0f, 90f, 12), sides = 32).build()
        for (i in 0 until dome.size) assertTrue("vers l'extérieur de la sphère", dot(dome.at(i), dome.direction(i)) > 0.99f)
    }

    @Test
    fun `une forme repetee numerote ses exemplaires`() {
        val one = ShapeBuilder().plate(0f, 0f, 1f, 1f).build()
        val many = ShapeBuilder().repeat(one, 5).build()
        assertEquals(20, many.size)
        assertEquals(30, many.indices.size)
        assertEquals(listOf(0f, 1f, 2f, 3f, 4f), (0 until 20 step 4).map { many.vertices[it * Shape.STRIDE + 6] })
        many.triangles().forEach { (a, b, c) -> assertTrue(a / 4 == b / 4 && b / 4 == c / 4) }
    }

    @Test
    fun `un ressort arrive a sa cible, meme si une image tarde, puis se tait`() {
        for (step in listOf(0.008f, 0.033f, 0.1f, 5f)) {
            val spring = Spring(0f, stiffness = 120f, damping = 14f).apply { target = 1f }
            var highest = 0f
            var steps = 0
            while (spring.step(step)) {
                highest = maxOf(highest, spring.value)
                assertTrue("toujours en mouvement après ${++steps} images de $step s", steps < 1_000)
            }
            assertEquals(1f, spring.value, 0f)
            assertTrue("un léger dépassement : $highest", highest in 1.0f..1.2f)
            assertFalse(spring.step(step))
        }
        fun images(rest: Float): Int {
            val spring = Spring(0f, stiffness = 9f, damping = 6f, rest).apply { target = 2f }
            return generateSequence { spring.step(0.033f) }.takeWhile { it }.count()
        }
        assertTrue("moins exigeant, il s'arrête plus tôt", images(0.004f) < images(0.0005f) * 0.85)
    }

    @Test
    fun `une roue passe du 9 au 0 sans revenir en arriere`() {
        val wheel = Wheel(10, stiffness = 70f, damping = 11f).apply { show(9, now = true) }
        assertEquals(9f, wheel.value, 0f)
        assertFalse(wheel.step(0.016f))
        wheel.show(0, now = false)
        assertEquals("un tour plus bas, donc au même angle", 9f - 10f, wheel.value, 0f)
        while (wheel.step(0.016f)) assertTrue("jamais en arrière : ${wheel.value}", wheel.value >= -1f)
        assertEquals(0f, wheel.value, 0f)
    }

    @Test
    fun `une roue s'arrete quelle que soit sa position, meme si elle en a beaucoup`() {
        val wheel = Wheel(720, stiffness = 40f, damping = 9f)
        for (minute in 1..720) {
            wheel.show(minute % 720, now = false)
            var images = 0
            while (wheel.step(0.033f)) assertTrue("minute $minute : tourne encore", ++images < 90)
            assertEquals(minute % 720f, wheel.value, 0f)
        }
    }

    @Test
    fun `la finesse baisse si le cadre ne suit pas, et jamais pour un simple a-coup`() {
        val fast = FrameGovernor()
        repeat(400) { assertFalse(fast.record(if (it % 5 == 0) 300f else 33f)) }
        assertEquals(1f, fast.scale, 0f)

        val slow = FrameGovernor()
        var lowered = 0
        repeat(2_000) { if (slow.record(100f)) lowered++ }
        assertEquals("elle s'arrête à la moitié", 0.5f, slow.scale, 0f)
        assertEquals(4, lowered)
        assertEquals(10, slow.rate)
    }

    @Test
    fun `un cercle dessine avec deux arcs est bien rond`() {
        val points = ArrayList<Pair<Float, Float>>()
        trace("M12 3 A9 9 0 0 1 12 21 A9 9 0 1 1 12 3 Z", object : Pen {
            override fun move(x: Float, y: Float) { points += x to y }
            override fun line(x: Float, y: Float) = throw AssertionError("aucune ligne droite")
            override fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) {
                val (fromX, fromY) = points.last()
                // Le milieu de chaque courbe doit lui aussi être sur le cercle.
                points += (fromX + 3 * x1 + 3 * x2 + x) / 8 to (fromY + 3 * y1 + 3 * y2 + y) / 8
                points += x to y
            }
            override fun close() { points += points.first() }
        })
        for ((x, y) in points) assertEquals(9f, sqrt((x - 12) * (x - 12) + (y - 12) * (y - 12)), 0.01f)
        assertTrue("les quatre côtés sont atteints", listOf(3f, 21f).all { side -> points.any { abs(it.first - side) < 0.01f } && points.any { abs(it.second - side) < 0.01f } })
    }

    private fun Shape.at(i: Int) = vertices.slice(i * Shape.STRIDE until i * Shape.STRIDE + 3)
    private fun Shape.direction(i: Int) = vertices.slice(i * Shape.STRIDE + 3 until i * Shape.STRIDE + 6)
    private fun Shape.triangles() = indices.map { it.toInt() and 0xFFFF }.chunked(3)
    private fun minus(a: List<Float>, b: List<Float>) = List(3) { a[it] - b[it] }
    private fun dot(a: List<Float>, b: List<Float>) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun cross(a: List<Float>, b: List<Float>) =
        listOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
}
