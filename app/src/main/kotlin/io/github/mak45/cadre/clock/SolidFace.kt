package io.github.mak45.cadre.clock

import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.Matrix
import io.github.mak45.cadre.gl.Camera
import io.github.mak45.cadre.gl.Mesh
import io.github.mak45.cadre.gl.Studio
import io.github.mak45.cadre.gl.Texture
import io.github.mak45.cadre.gl.rgb
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.ShapeBuilder

/**
 * Un cadran en relief, dessiné par la puce graphique du cadre : la même technique que three.js, sans navigateur.
 *
 * [SolidView] s'occupe du temps qui passe, et ne redemande une image que si quelque chose bouge. Tout est appelé sur son
 * thread. Rien n'est à libérer : la mémoire graphique est rendue d'un bloc.
 */
abstract class SolidFace(protected val look: Look) : Dial {
    protected val camera = Camera(look.floating)
    protected lateinit var studio: Studio
        private set

    /** Carré de côté 1 tourné vers la caméra, à étirer avec [sized]. */
    protected lateinit var square: Mesh
        private set
    protected lateinit var date: Label
        private set

    /** Couleur de la date : l'accent, sauf sur fond clair où il serait illisible. */
    protected val writing = rgb(if (look.bright) 0xFF2B2E35.toInt() else look.accent)

    /** Faux en paysage. Fixé par [frame]. */
    protected var portrait = false
        private set

    /** Position de la pièce à dessiner, réutilisée d'une pièce à l'autre. */
    protected val model = FloatArray(16)

    /** Crée les formes, les textures et les programmes. Appelé une seule fois. */
    open fun create() {
        studio = Studio(camera, look.bright)
        square = Mesh(ShapeBuilder().plate(-0.5f, -0.5f, 0.5f, 0.5f).build())
        date = Label("sans-serif-light")
    }

    /** Cadre la scène, avec [frame]. Appelé au début, puis si l'écran tourne ou change de finesse. */
    abstract fun resize(width: Int, height: Int)

    /** L'heure a changé. [now] : la montrer tout de suite, sans mouvement. */
    open fun show(time: ClockTime, now: Boolean) {
        camera.show(time.hour * 60 + time.minute, now)
        if (look.date) date.write(time.date)
    }

    /** Fait avancer les mouvements de [seconds], et dit ce qui bouge encore. Appelé à chaque image : n'y crée rien. */
    abstract fun animate(seconds: Float): Motion

    /** Dessine une image. N'y crée rien non plus : même parcourir une `List` crée un objet, un `Array` non. */
    abstract fun draw()

    /** Se recule assez pour voir [across] × [down] autour du centre. */
    protected fun frame(width: Int, height: Int, across: Float, down: Float) {
        portrait = height > width
        camera.frame(width, height, across, down)
    }

    /** Range [count] pièces côte à côte en paysage, l'une sous l'autre en portrait : place de la pièce [i]. */
    protected fun across(i: Int, count: Int, pitch: Float) = if (portrait) 0f else (i - (count - 1) / 2f) * pitch
    protected fun down(i: Int, count: Int, pitch: Float) = if (portrait) ((count - 1) / 2f - i) * pitch else 0f

    /** Place [model] en ([x], [y], [z]). Renvoie la matrice, à tourner ou étirer ensuite avec [Matrix]. */
    protected fun at(x: Float, y: Float, z: Float): FloatArray {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)
        return model
    }

    /** Pareil, en donnant à [square] la taille [width] × [height]. */
    protected fun sized(x: Float, y: Float, z: Float, width: Float, height: Float): FloatArray {
        Matrix.scaleM(at(x, y, z), 0, width, height, 1f)
        return model
    }

    /** Écrit la date en bas de l'écran, à la même place et à la même taille sur tous les cadrans. */
    protected fun caption() {
        if (!look.date) return
        val screen = camera.visibleHeight
        date.draw(0f, screen * if (portrait) -0.445f else -0.41f, 0f, screen * if (portrait) 0.05f else 0.09f, writing)
    }

    /** Une ligne de texte posée dans la scène. */
    protected inner class Label(family: String) {
        private val texture = Texture(WIDTH, HEIGHT)
        private val plate = Mesh(ShapeBuilder().plate(-0.5f * WIDTH / HEIGHT, -0.5f, 0.5f * WIDTH / HEIGHT, 0.5f).build())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.create(family, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            textSize = HEIGHT * 0.66f
        }
        private var text = ""

        fun write(value: String) {
            if (value == text) return
            text = value
            texture.paint { it.drawText(value, WIDTH / 2f, HEIGHT * 0.73f, paint) }
        }

        /** Centré en ([x], [y], [z]), dans une ligne haute de [size]. À appeler après [Studio.wall]. */
        fun draw(x: Float, y: Float, z: Float, size: Float, color: FloatArray, opacity: Float = 1f) =
            studio.stamp(plate, sized(x, y, z, size, size), texture, color, opacity)
    }

    private companion object {
        const val WIDTH = 1024
        const val HEIGHT = 128
    }
}
