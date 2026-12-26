package io.github.mak45.cadre.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.opengl.GLES20.*
import android.opengl.GLUtils
import io.github.mak45.cadre.shape.Shape
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder

/*
 * OpenGL ES 2, le langage de la puce graphique : c'est ce que three.js utilise lui-même, sous son navigateur.
 *
 * Tout ce fichier s'utilise sur le thread de dessin. Rien n'est à libérer un par un : tout disparaît avec [Egl].
 */

/** La puce graphique refuse ce qu'on lui demande. */
class GlError(message: String) : RuntimeException(message)

/** Une couleur telle que la puce graphique l'attend : rouge, vert, bleu, de 0 à 1. */
fun rgb(color: Int) = floatArrayOf(Color.red(color) / 255f, Color.green(color) / 255f, Color.blue(color) / 255f)

/**
 * Un programme de la puce graphique : [vertex] place chaque point, [fragment] colore chaque pixel.
 *
 * Dans [fragment], les calculs n'ont qu'une dizaine de bits de précision : n'y manipule que des nombres proches de 1.
 * `FINE` en demande davantage, là où la puce sait le faire.
 */
class Program(vertex: String, fragment: String) {
    private val id = glCreateProgram()
    private val places = HashMap<String, Int>()

    init {
        val parts = listOf(compile(GL_VERTEX_SHADER, vertex), compile(GL_FRAGMENT_SHADER, PRECISION + fragment))
        parts.forEach { glAttachShader(id, it) }
        listOf("aPosition", "aNormal", "aUv").forEachIndexed { i, name -> glBindAttribLocation(id, i, name) }
        glLinkProgram(id)
        parts.forEach { glDeleteShader(it) }
        val linked = IntArray(1)
        glGetProgramiv(id, GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) throw GlError("Programme refusé : ${glGetProgramInfoLog(id)}")
    }

    fun use() = glUseProgram(id)

    fun set(name: String, matrix: FloatArray) = glUniformMatrix4fv(place(name), 1, false, matrix, 0)
    fun set(name: String, x: Float) = glUniform1f(place(name), x)
    fun set(name: String, x: Float, y: Float) = glUniform2f(place(name), x, y)
    fun set(name: String, x: Float, y: Float, z: Float) = glUniform3f(place(name), x, y, z)
    fun set(name: String, x: Float, y: Float, z: Float, w: Float) = glUniform4f(place(name), x, y, z, w)
    fun color(name: String, color: FloatArray) = glUniform3fv(place(name), 1, color, 0)

    /** Remplit un tableau de vec4 : [count] éléments, lus dans [values] à partir de l'élément [from]. */
    fun fill(name: String, values: FloatArray, from: Int, count: Int) = glUniform4fv(place(name), count, values, from * 4)

    /** Numéro de l'emplacement de texture que lira [name]. */
    fun texture(name: String, unit: Int) = glUniform1i(place(name), unit)

    private fun place(name: String): Int = places[name] ?: glGetUniformLocation(id, name).also { places[name] = it }

    private fun compile(type: Int, source: String): Int {
        val shader = glCreateShader(type)
        glShaderSource(shader, source)
        glCompileShader(shader)
        val compiled = IntArray(1)
        glGetShaderiv(shader, GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) throw GlError("Programme refusé : ${glGetShaderInfoLog(shader)}")
        return shader
    }

    private companion object {
        const val PRECISION = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            #define FINE highp
            #else
            #define FINE mediump
            #endif
            precision mediump float;
            """
    }
}

/** Une forme rangée dans la mémoire de la puce graphique : la dessiner ne coûte plus que quelques appels. */
class Mesh(shape: Shape) {
    private val buffers = IntArray(2)
    private val count = shape.indices.size

    init {
        glGenBuffers(2, buffers, 0)
        val vertices = direct(shape.vertices.size * 4).asFloatBuffer().put(shape.vertices)
        val indices = direct(count * 2).asShortBuffer().put(shape.indices)
        (vertices as Buffer).rewind() // sans ce type, l'appel compilé n'existe pas avant Android 9
        (indices as Buffer).rewind()
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0])
        glBufferData(GL_ARRAY_BUFFER, shape.vertices.size * 4, vertices, GL_STATIC_DRAW)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1])
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, count * 2, indices, GL_STATIC_DRAW)
    }

    /** Dessine toute la forme, ou seulement ses [copies] premiers exemplaires sur [total]. */
    fun draw(copies: Int = 1, total: Int = 1) {
        glBindBuffer(GL_ARRAY_BUFFER, buffers[0])
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[1])
        for (attribute in 0..2) glEnableVertexAttribArray(attribute)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, Shape.STRIDE * 4, 0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, Shape.STRIDE * 4, 3 * 4)
        glVertexAttribPointer(2, 2, GL_FLOAT, false, Shape.STRIDE * 4, 6 * 4)
        glDrawElements(GL_TRIANGLES, count / total * copies, GL_UNSIGNED_SHORT, 0)
    }

    private fun direct(bytes: Int) = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
}

/**
 * Une image rangée dans la mémoire de la puce graphique. [width] et [height] doivent être des puissances de deux.
 *
 * Un masque ([color] = false) ne garde que l'opacité : un octet par pixel au lieu de quatre.
 */
class Texture(private val width: Int, private val height: Int, private val color: Boolean = false, loop: Boolean = false) {
    private val id = IntArray(1)
    private var empty = true

    init {
        glGenTextures(1, id, 0)
        glBindTexture(GL_TEXTURE_2D, id[0])
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        val edge = if (loop) GL_REPEAT else GL_CLAMP_TO_EDGE
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, edge)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, edge)
    }

    /** Dessine l'image avec les outils habituels d'Android, puis la confie à la puce graphique. */
    fun paint(draw: (Canvas) -> Unit) {
        val image = Bitmap.createBitmap(width, height, if (color) Bitmap.Config.ARGB_8888 else Bitmap.Config.ALPHA_8)
        draw(Canvas(image))
        glBindTexture(GL_TEXTURE_2D, id[0])
        if (empty) GLUtils.texImage2D(GL_TEXTURE_2D, 0, image, 0) else GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, image)
        glGenerateMipmap(GL_TEXTURE_2D)
        empty = false
        image.recycle()
    }

    fun bind(unit: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, id[0])
    }
}
