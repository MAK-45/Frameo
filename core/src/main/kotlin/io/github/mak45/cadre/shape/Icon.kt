package io.github.mak45.cadre.shape

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Ce qui trace un pictogramme : sur le cadre, un `Path` d'Android. */
interface Pen {
    fun move(x: Float, y: Float)
    fun line(x: Float, y: Float)
    fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float)
    fun close()
}

/**
 * Trace un pictogramme écrit comme l'attribut `d` d'un fichier SVG. Le téléphone lit le même texte sans passer par ici.
 *
 * Seules les commandes en majuscules M, L, C, A et Z sont comprises, et A seulement pour des arcs de cercle.
 */
fun trace(icon: String, pen: Pen) {
    val words = WORD.findAll(icon).map { it.value }.toList()
    var at = 0
    var command = ""
    var x = 0f
    var y = 0f
    fun next() = words[at++].toFloat()
    while (at < words.size) {
        if (words[at][0].isLetter()) command = words[at++]
        when (command) {
            "M" -> { x = next(); y = next(); pen.move(x, y) }
            "L" -> { x = next(); y = next(); pen.line(x, y) }
            "C" -> {
                val (x1, y1, x2, y2) = List(4) { next() }
                x = next(); y = next()
                pen.curve(x1, y1, x2, y2, x, y)
            }
            "A" -> {
                val radius = next()
                at += 2 // second rayon et inclinaison : sans effet pour un cercle
                val large = next() == 1f
                val clockwise = next() == 1f
                val (toX, toY) = List(2) { next() }
                pen.arc(x, y, radius, large, clockwise, toX, toY)
                x = toX; y = toY
            }
            "Z" -> pen.close()
            else -> throw IllegalArgumentException("Pictogramme : commande « $command » inconnue")
        }
    }
}

/** Arc de cercle, remplacé par une courbe par quart de tour : l'écart est invisible. */
private fun Pen.arc(fromX: Float, fromY: Float, size: Float, large: Boolean, clockwise: Boolean, toX: Float, toY: Float) {
    val dx = (fromX - toX) / 2
    val dy = (fromY - toY) / 2
    val half = sqrt(dx * dx + dy * dy)
    val radius = maxOf(size, half)
    val away = sqrt(radius * radius - half * half) / half * if (large == clockwise) -1 else 1
    val centerX = away * dy + (fromX + toX) / 2
    val centerY = -away * dx + (fromY + toY) / 2
    val start = atan2(fromY - centerY, fromX - centerX)
    var turn = atan2(toY - centerY, toX - centerX) - start
    if (clockwise && turn < 0) turn += 2 * PI.toFloat()
    if (!clockwise && turn > 0) turn -= 2 * PI.toFloat()
    val parts = ceil(abs(turn) / (PI / 2)).toInt()
    val step = turn / parts
    val pull = 4f / 3 * tan(step / 4) * radius
    for (part in 0 until parts) {
        val a = start + part * step
        val b = a + step
        val endX = centerX + radius * cos(b)
        val endY = centerY + radius * sin(b)
        curve(
            centerX + radius * cos(a) - pull * sin(a), centerY + radius * sin(a) + pull * cos(a),
            endX + pull * sin(b), endY - pull * cos(b), endX, endY,
        )
    }
}

private val WORD = Regex("[A-Za-z]|-?\\d+(?:\\.\\d+)?")
