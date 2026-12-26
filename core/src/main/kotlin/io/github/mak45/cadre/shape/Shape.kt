package io.github.mak45.cadre.shape

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Une forme en relief, prête pour la puce graphique : des points et des triangles.
 *
 * Chaque point occupe [STRIDE] nombres : sa position (x, y, z), la direction vers laquelle la surface est tournée
 * (x, y, z), et sa place dans la texture (u, v). La caméra regarde vers les z négatifs.
 */
class Shape(val vertices: FloatArray, val indices: ShortArray) {
    val size: Int get() = vertices.size / STRIDE

    companion object {
        const val STRIDE = 8
        const val MAX_VERTICES = 65_535 // les triangles désignent leurs points par des entiers de 16 bits
    }
}

/**
 * Fabrique une forme à partir de quatre gestes : poser une plaque ([plate]), découper une pièce plate ([cut]), tourner
 * une pièce ronde ([turn]) et répéter le tout ([repeat]).
 */
class ShapeBuilder {
    private var vertices = FloatArray(64 * Shape.STRIDE)
    private var vertexCount = 0
    private var indices = ShortArray(192)
    private var indexCount = 0

    /** Où vont les prochains points : une rotation et un déplacement, en 3 lignes de 4 nombres. */
    private var pose = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f)

    fun build(): Shape {
        require(vertexCount <= Shape.MAX_VERTICES) { "Forme trop détaillée : $vertexCount points" }
        return Shape(vertices.copyOf(vertexCount * Shape.STRIDE), indices.copyOf(indexCount))
    }

    /** Déplace et tourne (en degrés, autour de x, puis de y, puis de z) tout ce qui est ajouté dans [add]. */
    fun placed(
        x: Float = 0f, y: Float = 0f, z: Float = 0f, turnX: Float = 0f, turnY: Float = 0f, turnZ: Float = 0f,
        add: ShapeBuilder.() -> Unit,
    ): ShapeBuilder {
        val outer = pose
        pose = turned(turned(turned(moved(outer, x, y, z), turnZ, 0, 1), turnY, 2, 0), turnX, 1, 2)
        add()
        pose = outer
        return this
    }

    /** Rectangle tourné vers la caméra. La texture le couvre en entier. */
    fun plate(left: Float, bottom: Float, right: Float, top: Float, z: Float = 0f): ShapeBuilder {
        quad(
            vertex(left, bottom, z, 0f, 0f, 1f, 0f, 1f), vertex(right, bottom, z, 0f, 0f, 1f, 1f, 1f),
            vertex(right, top, z, 0f, 0f, 1f, 1f, 0f), vertex(left, top, z, 0f, 0f, 1f, 0f, 0f),
        )
        return this
    }

    /**
     * Pièce plate de contour [outline] (x, y, x, y… dans le sens inverse des aiguilles d'une montre, sans creux), entre
     * les profondeurs [back] et [front], aux arêtes adoucies sur la largeur [bevel].
     *
     * La texture couvre le rectangle [frame] (gauche, bas, droite, haut), par défaut celui qui entoure la pièce. [bulge]
     * éclaire la face comme si elle était bombée de haut en bas, sans changer sa forme : 0 pour une face plate.
     */
    fun cut(
        outline: FloatArray, front: Float, back: Float, bevel: Float = 0f, frame: FloatArray = bounds(outline),
        closeBack: Boolean = true, bulge: Float = 0f,
    ): ShapeBuilder {
        val edge = edgeOf(outline, closed = true)
        val count = edge.size
        val (_, low, _, high) = bounds(outline)

        /** Une couronne de points à la profondeur [z], en retrait de [inset] par rapport au contour. */
        fun ring(z: Float, inset: Float, facing: Float): Int {
            val first = vertexCount
            for (point in edge) {
                val x = point.x - point.insetX * inset
                val y = point.y - point.insetY * inset
                val side = if (facing == 0f) 1f else 0f
                val lean = if (facing > 0f) bulge * (2 * (y - low) / (high - low) - 1) else 0f
                vertex(
                    x, y, z, point.dx * side, point.dy * side + sin(lean), facing * cos(lean),
                    (x - frame[0]) / (frame[2] - frame[0]), (frame[3] - y) / (frame[3] - frame[1]),
                )
            }
            return first
        }

        /** Relie deux couronnes, la seconde plus loin de la caméra que la première. */
        fun join(near: Int, far: Int) {
            for (i in 0 until count) {
                val next = (i + 1) % count
                quad(near + i, far + i, far + next, near + next)
            }
        }

        val face = ring(front, bevel, 1f)
        for (i in 1 until count - 1) triangle(face, face + i, face + i + 1)
        val nearEdge = ring(front - bevel, 0f, 0f)
        if (bevel > 0f) join(face, nearEdge)
        val farEdge = ring(if (closeBack) back + bevel else back, 0f, 0f)
        join(nearEdge, farEdge)
        if (closeBack) {
            val bottom = ring(back, bevel, -1f)
            if (bevel > 0f) join(farEdge, bottom)
            for (i in 1 until count - 1) triangle(bottom, bottom + i + 1, bottom + i)
        }
        return this
    }

    /**
     * Pièce ronde autour de l'axe vertical, comme sur un tour de potier. [profile] donne le rayon et la hauteur de son
     * bord (r, y, r, y…), de bas en haut. Les angles doux sont lissés, les angles vifs restent nets.
     *
     * De [from] à [to] degrés, 0 étant face à la caméra. La texture fait le tour en largeur et suit le profil en hauteur.
     */
    fun turn(profile: FloatArray, sides: Int, from: Float = -180f, to: Float = 180f): ShapeBuilder {
        val edge = edgeOf(profile, closed = false)
        val count = edge.size
        val first = vertexCount
        for (side in 0..sides) {
            val angle = Math.toRadians((from + (to - from) * side / sides).toDouble())
            val sine = sin(angle).toFloat()
            val cosine = cos(angle).toFloat()
            edge.forEachIndexed { i, point ->
                vertex(
                    point.x * sine, point.y, point.x * cosine, point.dx * sine, point.dy, point.dx * cosine,
                    side / sides.toFloat(), 1f - i / (count - 1f),
                )
            }
        }
        for (side in 0 until sides) for (i in 0 until count - 1) {
            val near = first + side * count + i
            val (low, high) = edge[i] to edge[i + 1]
            if (low.x == high.x && low.y == high.y) continue // angle vif : pas de surface entre ses deux points
            if (low.x > 0f) triangle(near, near + count, near + count + 1)
            if (high.x > 0f) triangle(near, near + count + 1, near + 1)
        }
        return this
    }

    /**
     * [count] exemplaires de [shape] dans une seule forme, dessinés d'un coup. Le numéro de l'exemplaire remplace la
     * coordonnée u de la texture : le programme s'en sert pour placer chacun à part.
     */
    fun repeat(shape: Shape, count: Int): ShapeBuilder {
        for (copy in 0 until count) {
            val first = vertexCount
            for (i in shape.vertices.indices step Shape.STRIDE) {
                val v = shape.vertices
                vertex(v[i], v[i + 1], v[i + 2], v[i + 3], v[i + 4], v[i + 5], copy.toFloat(), v[i + 7])
            }
            for (i in shape.indices.indices step 3) {
                triangle(first + shape.index(i), first + shape.index(i + 1), first + shape.index(i + 2))
            }
        }
        return this
    }

    /** Ajoute un point et renvoie son numéro. */
    fun vertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float = 0f, v: Float = 0f): Int {
        val at = vertexCount * Shape.STRIDE
        if (at == vertices.size) vertices = vertices.copyOf(at * 2)
        for (row in 0..2) {
            val r = row * 4
            vertices[at + row] = pose[r] * x + pose[r + 1] * y + pose[r + 2] * z + pose[r + 3]
            vertices[at + 3 + row] = pose[r] * nx + pose[r + 1] * ny + pose[r + 2] * nz
        }
        vertices[at + 6] = u
        vertices[at + 7] = v
        return vertexCount++
    }

    /** Ajoute un triangle. Vu de face, ses points tournent dans le sens inverse des aiguilles d'une montre. */
    fun triangle(a: Int, b: Int, c: Int) {
        if (indexCount + 3 > indices.size) indices = indices.copyOf(indices.size * 2)
        indices[indexCount++] = a.toShort()
        indices[indexCount++] = b.toShort()
        indices[indexCount++] = c.toShort()
    }

    fun quad(a: Int, b: Int, c: Int, d: Int) {
        triangle(a, b, c)
        triangle(a, c, d)
    }

    private fun Shape.index(i: Int) = indices[i].toInt() and 0xFFFF

    private fun moved(from: FloatArray, x: Float, y: Float, z: Float) = from.copyOf().also {
        for (r in 0..8 step 4) it[r + 3] = from[r] * x + from[r + 1] * y + from[r + 2] * z + from[r + 3]
    }

    /** Tourne de [degrees] dans le plan des axes [a] et [b]. */
    private fun turned(from: FloatArray, degrees: Float, a: Int, b: Int) = from.copyOf().also {
        val angle = Math.toRadians(degrees.toDouble())
        val sine = sin(angle).toFloat()
        val cosine = cos(angle).toFloat()
        for (r in 0..8 step 4) {
            it[r + a] = from[r + a] * cosine + from[r + b] * sine
            it[r + b] = from[r + b] * cosine - from[r + a] * sine
        }
    }
}

/** Rectangle aux coins supérieurs arrondis sur [top] et inférieurs sur [bottom], pour [ShapeBuilder.cut]. */
fun roundedRect(left: Float, low: Float, right: Float, high: Float, top: Float, bottom: Float = top): FloatArray {
    val points = ArrayList<Float>()
    fun corner(x: Float, y: Float, radius: Float, from: Int) {
        val steps = if (radius > 0f) CORNER_STEPS else 0
        for (i in 0..steps) {
            val angle = (from + if (steps == 0) 0f else 90f * i / steps) * PI / 180
            points += x + radius * cos(angle).toFloat()
            points += y + radius * sin(angle).toFloat()
        }
    }
    corner(right - bottom, low + bottom, bottom, -90)
    corner(right - top, high - top, top, 0)
    corner(left + top, high - top, top, 90)
    corner(left + bottom, low + bottom, bottom, 180)
    return points.toFloatArray()
}

/** Contour rond de [sides] côtés, pour [ShapeBuilder.cut]. */
fun circle(x: Float, y: Float, radius: Float, sides: Int): FloatArray = arc(x, y, radius, 0f, 360f - 360f / sides, sides - 1)

/** Arc de cercle, pour les profils de [ShapeBuilder.turn] : de [from] à [to] degrés, 0 étant à droite. */
fun arc(x: Float, y: Float, radius: Float, from: Float, to: Float, steps: Int): FloatArray = FloatArray((steps + 1) * 2) {
    val angle = Math.toRadians((from + (to - from) * (it / 2) / steps).toDouble())
    if (it % 2 == 0) x + radius * cos(angle).toFloat() else y + radius * sin(angle).toFloat()
}

private fun bounds(outline: FloatArray): FloatArray {
    val xs = outline.filterIndexed { i, _ -> i % 2 == 0 }
    val ys = outline.filterIndexed { i, _ -> i % 2 == 1 }
    return floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
}

/** Un point du bord d'une pièce : sa place, la direction de la surface, et de quel côté rentrer pour adoucir l'arête. */
private class EdgePoint(val x: Float, val y: Float, val dx: Float, val dy: Float, val insetX: Float, val insetY: Float)

/**
 * Oriente chaque point d'un contour vers l'extérieur. Un angle doux donne une direction moyenne, et paraîtra rond ;
 * un angle vif donne deux points au même endroit, un par côté.
 */
private fun edgeOf(points: FloatArray, closed: Boolean): List<EdgePoint> {
    val count = points.size / 2
    val sides = List(if (closed) count else count - 1) { i ->
        val next = (i + 1) % count
        val dx = points[next * 2] - points[i * 2]
        val dy = points[next * 2 + 1] - points[i * 2 + 1]
        val length = sqrt(dx * dx + dy * dy)
        dy / length to -dx / length
    }
    return (0 until count).flatMap { i ->
        val before = if (closed) sides[(i + count - 1) % count] else sides[maxOf(i - 1, 0)]
        val after = if (closed) sides[i] else sides[minOf(i, count - 2)]
        val cosine = before.first * after.first + before.second * after.second
        val insetX = (before.first + after.first) / (1 + cosine)
        val insetY = (before.second + after.second) / (1 + cosine)
        fun facing(dx: Float, dy: Float) = EdgePoint(points[i * 2], points[i * 2 + 1], dx, dy, insetX, insetY)
        if (cosine > SMOOTH) {
            val length = sqrt(insetX * insetX + insetY * insetY)
            listOf(facing(insetX / length, insetY / length))
        } else {
            listOf(facing(before.first, before.second), facing(after.first, after.second))
        }
    }
}

private const val CORNER_STEPS = 6

/** Cosinus de l'angle au-delà duquel une arête est vive : 40 degrés. */
private const val SMOOTH = 0.766f
