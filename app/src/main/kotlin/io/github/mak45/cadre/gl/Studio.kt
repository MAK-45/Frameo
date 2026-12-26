package io.github.mak45.cadre.gl

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.opengl.GLES20.*
import io.github.mak45.cadre.shape.ShapeBuilder

/** De quoi une pièce est faite : sa couleur, celle de ce qui est imprimé dessus, et la force de ses reflets. */
class Material(body: Int, shine: Float, ink: Int = body, tint: Int = Color.WHITE) {
    val body = rgb(body)
    val ink = rgb(ink)

    /** Reflets, teintés par [tint] : un métal colore ce qu'il reflète, un plastique non. */
    val shine = rgb(tint).also { for (i in it.indices) it[i] *= shine }
}

/**
 * Éclaire et dessine les pièces d'une scène, dans cet ordre : [begin], les pièces ([draw]), le [wall], puis ce qui est
 * transparent ([stamp], [glow]).
 *
 * Une seule lumière, et des reflets peints d'avance dans une petite image : l'effet d'un studio photo pour deux lectures
 * de texture par pixel. Le fond passe en dernier, pour ne calculer que les pixels encore vides.
 */
class Studio(private val camera: Camera, private val bright: Boolean) {
    private val solid = Program(SOLID_VERTEX, FRAGMENT)
    private val flat = Program(FLAT_VERTEX, FLAT_FRAGMENT)
    private val backdrop = Program(WALL_VERTEX, WALL_FRAGMENT)
    private val reflections = Texture(64, 64, color = true).apply { paint(::paintReflections) }
    private val blank = Texture(4, 4).apply { paint {} }

    /** Un carré plein aux bords très flous : une ombre, ou une lueur. */
    val haze = Texture(64, 64).apply { paint(::paintHaze) }
    private val screen = Mesh(ShapeBuilder().plate(-1f, -1f, 1f, 1f).build())

    /** Couleurs du fond, au centre et au bord. Un cadran peut les changer à sa création. */
    val near = rgb(if (bright) 0xFFF6F3EE.toInt() else 0xFF2A3342.toInt())
    val far = rgb(if (bright) 0xFFC9C5BD.toInt() else 0xFF06080C.toInt())

    fun begin() {
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LEQUAL)
        glDepthMask(true)
        glEnable(GL_CULL_FACE)
        glDisable(GL_BLEND)
        // Effacer avant de dessiner évite à la puce de relire l'image précédente.
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        reflections.bind(1)
        light(solid)
        spot(0f, 1f, 2f, 0f)
    }

    /** Donne à [program] la caméra et la lumière du studio, et le rend actif. Il doit utiliser [LIGHT] et [FRAGMENT]. */
    fun light(program: Program) {
        program.use()
        program.set("uCamera", camera.matrix)
        program.set("uEye", camera.eye[0], camera.eye[1], camera.eye[2])
        program.texture("uMask", 0)
        program.texture("uReflections", 1)
        if (bright) {
            program.set("uSky", 0.80f, 0.82f, 0.86f)
            program.set("uGround", 0.55f, 0.54f, 0.52f)
            program.set("uSun", 0.36f, 0.34f, 0.30f)
        } else {
            program.set("uSky", 0.52f, 0.56f, 0.64f)
            program.set("uGround", 0.20f, 0.20f, 0.23f)
            program.set("uSun", 0.74f, 0.70f, 0.62f)
        }
        program.set("uShade", 0f, 1f, 0f, 0f)
        blank.bind(0)
    }

    /**
     * Ombre portée sur les pièces suivantes : sous la hauteur [edge] de la pièce leur lumière baisse de [below], au-dessus
     * de [above], avec une limite floue sur [softness].
     */
    fun shade(edge: Float, softness: Float, below: Float, above: Float) = solid.set("uShade", edge, softness, below, above)

    /** Faisceau horizontal : la lumière baisse de [strength] entre les distances [inner] et [outer] de la hauteur [center]. */
    fun spot(center: Float, inner: Float, outer: Float, strength: Float) = solid.set("uSpot", center, inner, outer, strength)

    fun draw(mesh: Mesh, model: FloatArray, material: Material, mask: Texture = blank) {
        solid.set("uModel", model)
        solid.color("uBody", material.body)
        solid.color("uInk", material.ink)
        solid.color("uShine", material.shine)
        mask.bind(0)
        mesh.draw()
    }

    /** Le fond, un dégradé centré en ([x], [y]) entre -1 et 1. Un grain invisible évite les bandes. */
    fun wall(x: Float = 0f, y: Float = 0.1f) {
        backdrop.use()
        backdrop.set("uCenter", x, y)
        backdrop.color("uNear", near)
        backdrop.color("uFar", far)
        screen.draw()
        glEnable(GL_BLEND)
        glDepthMask(false)
        flat.use()
        flat.set("uCamera", camera.matrix)
        flat.texture("uMask", 0)
    }

    /** Imprime la [color] à travers le [mask] : une ombre, un texte. */
    fun stamp(mesh: Mesh, model: FloatArray, mask: Texture, color: FloatArray, opacity: Float = 1f) {
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        transparent(mesh, model, mask, color, opacity)
    }

    /** Une ombre aux bords flous, aux dimensions du rectangle [mesh]. */
    fun shadow(mesh: Mesh, model: FloatArray, opacity: Float) = stamp(mesh, model, haze, BLACK, opacity)

    /** Ajoute de la lumière à travers le [mask]. */
    fun glow(mesh: Mesh, model: FloatArray, mask: Texture, color: FloatArray, opacity: Float = 1f) {
        glBlendFunc(GL_SRC_ALPHA, GL_ONE)
        transparent(mesh, model, mask, color, opacity)
    }

    private fun transparent(mesh: Mesh, model: FloatArray, mask: Texture, color: FloatArray, opacity: Float) {
        flat.set("uModel", model)
        flat.set("uColor", color[0], color[1], color[2], opacity)
        mask.bind(0)
        mesh.draw()
    }

    /** Ce que verrait une boule chromée : la pièce sombre, une grande source douce en haut à gauche, un néon à droite. */
    private fun paintReflections(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, 0f, 64f, if (bright) Color.rgb(230, 234, 242) else Color.rgb(92, 102, 122),
            if (bright) Color.rgb(120, 116, 110) else Color.rgb(8, 9, 12), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, 64f, 64f, paint)
        paint.shader = null
        paint.color = Color.WHITE
        paint.maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawRoundRect(9f, 6f, 34f, 22f, 4f, 4f, paint)
        paint.color = Color.argb(170, 255, 240, 220)
        paint.maskFilter = BlurMaskFilter(2f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawRoundRect(53f, 20f, 56f, 44f, 1.5f, 1.5f, paint)
    }

    /** Un carré plein, arrondi, flou sur le quart extérieur. */
    private fun paintHaze(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.maskFilter = BlurMaskFilter(8f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawRoundRect(17f, 17f, 47f, 47f, 11f, 11f, paint)
    }

    companion object {
        private val BLACK = floatArrayOf(0f, 0f, 0f)

        /** Début de tout programme de points éclairé par le studio : `light(place, normal)` y fait tout le travail. */
        const val LIGHT = """
            uniform mat4 uCamera;
            uniform vec3 uEye;
            uniform vec3 uSky;
            uniform vec3 uGround;
            uniform vec3 uSun;
            varying vec4 vLight;
            varying vec2 vMirror;

            void light(vec3 place, vec3 normal) {
                gl_Position = uCamera * vec4(place, 1.0);
                float facing = max(dot(normal, vec3(-0.349, 0.648, 0.677)), 0.0);
                vLight = vec4(mix(uGround, uSky, normal.y * 0.5 + 0.5) + uSun * facing, 1.0);
                vec3 ray = reflect(normalize(place - uEye), normal);
                vMirror = vec2(0.5, -0.5) * ray.xy / length(vec3(ray.xy, ray.z + 1.0)) + 0.5;
            }
            """

        private const val SOLID_VERTEX = LIGHT + """
            uniform mat4 uModel;
            uniform vec4 uSpot;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec2 aUv;
            varying vec2 vUv;
            varying float vHeight;

            void main() {
                vec3 place = (uModel * vec4(aPosition, 1.0)).xyz;
                light(place, normalize(mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz) * aNormal));
                vLight.a = 1.0 - uSpot.w * smoothstep(uSpot.y, uSpot.z, abs(place.y - uSpot.x));
                vUv = aUv;
                vHeight = aPosition.y;
            }"""

        /** Couleur imprimée par un masque, éclairée, avec ses reflets et son ombre portée. */
        const val FRAGMENT = """
            uniform sampler2D uMask;
            uniform sampler2D uReflections;
            uniform vec3 uBody;
            uniform vec3 uInk;
            uniform vec3 uShine;
            uniform vec4 uShade;
            varying vec4 vLight;
            varying vec2 vUv;
            varying vec2 vMirror;
            varying float vHeight;

            void main() {
                float side = smoothstep(uShade.x - uShade.y, uShade.x + uShade.y, vHeight);
                vec3 color = mix(uBody, uInk, texture2D(uMask, vUv).a) * vLight.rgb;
                color += texture2D(uReflections, vMirror).rgb * uShine;
                gl_FragColor = vec4(color * vLight.a * (1.0 - mix(uShade.z, uShade.w, side)), 1.0);
            }"""

        private const val FLAT_VERTEX = """
            uniform mat4 uCamera;
            uniform mat4 uModel;
            attribute vec3 aPosition;
            attribute vec2 aUv;
            varying vec2 vUv;

            void main() {
                gl_Position = uCamera * (uModel * vec4(aPosition, 1.0));
                vUv = aUv;
            }"""

        private const val FLAT_FRAGMENT = """
            uniform sampler2D uMask;
            uniform vec4 uColor;
            varying vec2 vUv;

            void main() {
                gl_FragColor = vec4(uColor.rgb, uColor.a * texture2D(uMask, vUv).a);
            }"""

        private const val WALL_VERTEX = """
            uniform vec2 uCenter;
            attribute vec3 aPosition;
            varying vec2 vPlace;

            void main() {
                gl_Position = vec4(aPosition.xy, 1.0, 1.0);
                vPlace = (aPosition.xy - uCenter) * 0.8;
            }"""

        private const val WALL_FRAGMENT = """
            uniform vec3 uNear;
            uniform vec3 uFar;
            varying vec2 vPlace;

            void main() {
                FINE vec2 pixel = gl_FragCoord.xy;
                FINE float grain = fract(52.98 * fract(dot(pixel, vec2(0.0671, 0.00584))));
                gl_FragColor = vec4(mix(uNear, uFar, smoothstep(0.0, 1.0, length(vPlace))) + (grain - 0.5) * 0.008, 1.0);
            }"""
    }
}
