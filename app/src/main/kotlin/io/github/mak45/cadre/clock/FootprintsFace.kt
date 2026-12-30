package io.github.mak45.cadre.clock

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import io.github.mak45.cadre.shape.HourLayout
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.Snow
import io.github.mak45.cadre.shape.Stroke
import io.github.mak45.cadre.shape.ease
import java.util.Random
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Un champ de neige vu du ciel, où un lutin écrit l'heure en marchant.
 *
 * Quand un chiffre change, la neige comble les anciens pas, puis le lutin saute jusque-là et trace le nouveau. Le sol et les
 * empreintes sont calculés une fois pour toutes : une image ne fait que les poser, avec les flocons.
 */
class FootprintsFace(look: Look) : ClockFace(look) {
    private val ink = text("sans-serif-medium", Color.rgb(0x3D, 0x59, 0x9C))
    private val edge = text("sans-serif-medium", Color.argb(190, 255, 255, 255))
    private val plain = Paint(Paint.FILTER_BITMAP_FLAG)
    private val from = Rect()
    private val to = RectF()

    private var ground: Bitmap? = null
    private var prints: Bitmap? = null
    private var elf: Bitmap? = null
    private var flake: Bitmap? = null
    private var shade: Bitmap? = null
    private var layout = HourLayout(1f, 1f, false)

    /** Taille d'un pixel de la maquette d'origine, dessinée en 1280 × 800. */
    private var unit = 1f
    private var printSize = 0

    private val shown = IntArray(4) { -1 }
    private val previous = IntArray(4) { -1 }

    /** Quand le lutin saute vers chaque chiffre, et le temps qu'il met à le tracer, en secondes après [changedAt]. */
    private val leaves = FloatArray(4)
    private val walks = FloatArray(4)
    private var changedAt = 0L
    private var age = 0f
    private var ends = 0f

    /** Le chiffre où le lutin attendait avant ce changement, et celui où il s'arrêtera. */
    private var restedAt = 3
    private var restsAt = 3
    private var restedX = 0f
    private var restedY = 0f

    override val motion: Motion get() = if (look.lively || age < ends) Motion.SLOW else Motion.NONE

    override fun draw(canvas: Canvas, width: Float, height: Float, time: ClockTime) {
        if (ground?.let { it.width != width.toInt() || it.height != height.toInt() } != false) prepare(width, height)
        val now = SystemClock.uptimeMillis()
        notice(time, now)
        age = ((now - changedAt) / 1000f).coerceIn(0f, ends)

        canvas.drawBitmap(ground!!, 0f, 0f, null)
        if (look.date) drawDate(canvas, width, height, time.date)
        if (!layout.stacked) for (i in 0..3) {
            val side = if (i % 2 == 0) -1 else 1
            drawPrint(canvas, layout.colonX, layout.y(0) + (if (i < 2) 32 else 68) * layout.scale, -PI.toFloat() / 2, side, 255)
        }
        for (i in 0..3) drawDigit(canvas, i)
        drawElf(canvas)
        if (look.lively) drawSnowfall(canvas, width, height, now)
    }

    override fun release() {
        for (image in listOf(ground, prints, elf, flake, shade)) image?.recycle()
        ground = null
        prints = null
        elf = null
        flake = null
        shade = null
    }

    /** Repère les chiffres qui changent et prépare le trajet du lutin. */
    private fun notice(time: ClockTime, now: Long) {
        val first = shown[0] < 0
        if ((0..3).none { time.digit(it) != shown[it] }) return
        restedAt = restsAt
        restedX = endX(restedAt)
        restedY = endY(restedAt)
        var clock = 0f
        var walking = 0f
        for (i in 0..3) {
            previous[i] = shown[i]
            shown[i] = time.digit(i)
            leaves[i] = -1f
            if (shown[i] != previous[i]) walking += steps(shown[i]) * STEP_TIME
        }
        // À vingt heures pile, quatre chiffres changent : il se dépêche.
        val hurry = minOf(1f, LONGEST_WALK / walking)
        for (i in 0..3) if (shown[i] != previous[i]) {
            leaves[i] = clock
            walks[i] = steps(shown[i]) * STEP_TIME * hurry
            clock += JUMP + walks[i]
            restsAt = i
        }
        ends = clock
        changedAt = if (first) now - (clock * 1000).toLong() - 1000 else now
        if (first) for (i in 0..3) previous[i] = -1
    }

    private fun steps(digit: Int) = (Stroke.DIGITS[digit].length / STRIDE).roundToInt()

    private fun endX(slot: Int) = layout.x(slot) + (shown[slot].takeIf { it >= 0 }?.let { Stroke.DIGITS[it].x(1f) } ?: 0f) * layout.scale
    private fun endY(slot: Int) = layout.y(slot) + (shown[slot].takeIf { it >= 0 }?.let { Stroke.DIGITS[it].y(1f) } ?: 0f) * layout.scale

    private fun drawDigit(canvas: Canvas, slot: Int) {
        val moving = age < ends && leaves[slot] >= 0
        if (moving && previous[slot] >= 0) {
            val left = 1 - ease((age - slot * 0.12f) / FILL)
            if (left > 0) walk(canvas, slot, previous[slot], 1f, (left * 255).toInt())
        }
        val done = if (moving) (age - leaves[slot] - JUMP) / walks[slot] else 1f
        if (done > 0) walk(canvas, slot, shown[slot], done, 255)
    }

    /** Pose les empreintes d'un chiffre, jusqu'à [done] (1 : en entier). */
    private fun walk(canvas: Canvas, slot: Int, digit: Int, done: Float, alpha: Int) {
        val stroke = Stroke.DIGITS[digit]
        val steps = steps(digit)
        for (i in 0 until steps) {
            val t = (i + 0.5f) / steps
            if (t > done) return
            val x = layout.x(slot) + stroke.x(t) * layout.scale
            val y = layout.y(slot) + stroke.y(t) * layout.scale
            drawPrint(canvas, x, y, stroke.angle(t), if (i % 2 == 0) -1 else 1, alpha)
        }
    }

    private fun drawPrint(canvas: Canvas, x: Float, y: Float, angle: Float, side: Int, alpha: Int) {
        val turned = angle + side * 0.14f
        val step = 2 * PI.toFloat() / ANGLES
        val near = (turned / step).roundToInt()
        val i = Math.floorMod(near, ANGLES)
        from.set(i % ATLAS * printSize, i / ATLAS * printSize, (i % ATLAS + 1) * printSize, (i / ATLAS + 1) * printSize)
        val half = printSize / 2f
        plain.alpha = alpha
        to.set(-half, -half, half, half)
        canvas.save()
        canvas.translate(x - sin(angle) * side * 13 * unit, y + cos(angle) * side * 13 * unit)
        canvas.rotate((turned - near * step) * DEGREES)
        canvas.drawBitmap(prints!!, from, to, plain)
        canvas.restore()
    }

    private fun drawElf(canvas: Canvas) {
        var x = endX(restsAt)
        var y = endY(restsAt)
        var heading = Stroke.DIGITS[shown[restsAt]].angle(1f)
        var high = 0f
        if (age < ends) {
            var fromX = restedX
            var fromY = restedY
            for (i in 0..3) {
                if (leaves[i] < 0) continue
                val since = age - leaves[i]
                val stroke = Stroke.DIGITS[shown[i]]
                if (since < JUMP) {
                    val t = ease(since / JUMP)
                    val toX = layout.x(i) + stroke.x(0f) * layout.scale
                    val toY = layout.y(i) + stroke.y(0f) * layout.scale
                    x = fromX + (toX - fromX) * t
                    y = fromY + (toY - fromY) * t
                    heading = atan2(toY - fromY, toX - fromX + 0.01f)
                    high = 4 * t * (1 - t)
                    break
                }
                if (since < JUMP + walks[i]) {
                    val t = (since - JUMP) / walks[i]
                    val sway = sin(t * steps(shown[i]) * PI.toFloat())
                    heading = stroke.angle(t)
                    x = layout.x(i) + stroke.x(t) * layout.scale - sin(heading) * sway * 3 * unit
                    y = layout.y(i) + stroke.y(t) * layout.scale + cos(heading) * sway * 3 * unit
                    heading += sway * 0.22f
                    break
                }
                fromX = endX(i)
                fromY = endY(i)
            }
        }
        // L'ombre s'éloigne quand il saute.
        val away = (27 + 60 * high) * unit
        val wide = 24 * unit
        plain.alpha = (190 - 80 * high).toInt()
        canvas.save()
        canvas.translate(x + Snow.SHADOW_X * away, y + Snow.SHADOW_Y * away)
        canvas.rotate(atan2(Snow.SHADOW_Y, Snow.SHADOW_X) * DEGREES)
        to.set(-wide * 1.75f, -wide, wide * 1.75f, wide)
        canvas.drawBitmap(shade!!, null, to, plain)
        canvas.restore()

        plain.alpha = 255
        val half = ELF / 2f * unit * (1 + 0.45f * high)
        to.set(-half, -half, half, half)
        canvas.save()
        canvas.translate(x, y - 14 * high * unit)
        canvas.rotate(heading * DEGREES)
        canvas.drawBitmap(elf!!, null, to, plain)
        canvas.restore()
    }

    /**
     * Les flocons, vus d'en haut : gros et flous près de nous, ils rapetissent en tombant, et leur ombre les rejoint au sol.
     *
     * Rien n'est retenu d'une image à l'autre : la place d'un flocon se déduit de l'heure et de son numéro.
     */
    private fun drawSnowfall(canvas: Canvas, width: Float, height: Float, now: Long) {
        for (i in 0 until FLAKES) {
            val lasts = 4200L + i * 2713L % 3900L
            val at = now + i * 7919L
            val fallen = (at % lasts) / lasts.toFloat()
            val fall = (at / lasts).toInt() * 31 + i
            val groundX = chance(fall, 1) * width * 1.1f
            val groundY = chance(fall, 2) * height * 1.1f
            val high = 1 - fallen
            val appears = (fallen / 0.12f).coerceAtMost(1f) * (high / 0.06f).coerceAtMost(1f)

            val near = 5f * unit
            val far = high * 130 * unit
            to.set(-near, -near, near, near)
            to.offset(groundX + Snow.SHADOW_X * far, groundY + Snow.SHADOW_Y * far)
            plain.alpha = (120 * fallen * fallen * appears).toInt()
            if (plain.alpha > 4) canvas.drawBitmap(shade!!, null, to, plain)

            val size = (4.2f + (4 + 15 * chance(i, 3)) * high * high) * unit
            val sway = sin(fallen * 9 + i) * 16 * high * unit
            to.set(-size, -size, size, size)
            to.offset(
                groundX + (groundX - width / 2) * high * 0.3f - 90 * high * unit + sway,
                groundY + (groundY - height / 2) * high * 0.3f - 150 * high * unit,
            )
            plain.alpha = ((255 - 95 * high) * appears).toInt()
            canvas.drawBitmap(flake!!, null, to, plain)
        }
    }

    /** Un nombre entre 0 et 1, toujours le même pour [a] et [b]. */
    private fun chance(a: Int, b: Int): Float {
        var mixed = a * 374_761_393 + b * 668_265_263
        mixed = (mixed xor (mixed ushr 13)) * 1_274_126_177
        return ((mixed xor (mixed ushr 16)) and 0xFFFF) / 65_536f
    }

    /** Écrite dans la neige : un bord clair du côté opposé au soleil. */
    private fun drawDate(canvas: Canvas, width: Float, height: Float, date: String) {
        ink.textSize = minOf(width, height) * 0.052f
        edge.textSize = ink.textSize
        val y = height * if (layout.stacked) 0.94f else 0.925f
        canvas.drawCentered(date, width / 2 + 1.5f * unit, y + 1.5f * unit, edge)
        canvas.drawCentered(date, width / 2, y, ink)
    }

    override val hasScenery: Boolean get() = true

    override fun prepare(width: Float, height: Float) {
        release()
        layout = HourLayout(width, height, look.date)
        unit = layout.scale / 4.35f
        printSize = (Snow.PRINT * unit).roundToInt().coerceAtLeast(8)
        ground = paintGround(width.toInt(), height.toInt())
        prints = Bitmap.createBitmap(printSize * ATLAS, printSize * (ANGLES / ATLAS), Bitmap.Config.ARGB_8888).also { image ->
            for (i in 0 until ANGLES) {
                val pixels = Snow.footprint(printSize, i * 2 * PI.toFloat() / ANGLES)
                image.setPixels(pixels, 0, printSize, i % ATLAS * printSize, i / ATLAS * printSize, printSize, printSize)
            }
        }
        elf = paintElf()
        flake = disc(Color.WHITE, 0.45f)
        shade = disc(Color.rgb(0x2E, 0x48, 0x8C), 0.3f)
    }

    /** Un rond aux bords doux, plein jusqu'à [solid]. */
    private fun disc(color: Int, solid: Float) = Bitmap.createBitmap(DISC, DISC, Bitmap.Config.ARGB_8888).also {
        val half = DISC / 2f
        val paint = Paint().apply {
            shader = RadialGradient(half, half, half, intArrayOf(color, color, color and 0xFFFFFF), floatArrayOf(0f, solid, 1f), Shader.TileMode.CLAMP)
        }
        Canvas(it).drawRect(0f, 0f, DISC.toFloat(), DISC.toFloat(), paint)
    }

    /** Le lutin vu d'en haut, tourné vers la droite : un manteau de la couleur choisie, un bonnet rouge et son pompon. */
    private fun paintElf(): Bitmap {
        val image = Bitmap.createBitmap((ELF * unit).roundToInt(), (ELF * unit).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.scale(unit * 1.45f, unit * 1.45f)
        canvas.translate(ELF / 2.9f, ELF / 2.9f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun oval(color: Int, x: Float, y: Float, wide: Float, high: Float) {
            paint.color = color
            canvas.drawOval(RectF(x - wide, y - high, x + wide, y + high), paint)
        }
        val coat = look.accent
        val dark = Color.rgb(Color.red(coat) * 5 / 10, Color.green(coat) * 5 / 10, Color.blue(coat) * 5 / 10)
        oval(Color.rgb(0x5A, 0x38, 0x22), 9f, -17f, 4.6f, 4f)
        oval(Color.rgb(0x5A, 0x38, 0x22), 9f, 17f, 4.6f, 4f)
        oval(dark, 0f, 0f, 12.5f, 22f)
        oval(coat, -0.5f, -0.5f, 10f, 19.5f)
        oval(Color.rgb(0xFF, 0xF4, 0xE8), 0f, 0f, 14f, 14f)
        oval(Color.rgb(0xA8, 0x1C, 0x18), 0f, 0f, 11.4f, 11.4f)
        oval(Color.rgb(0xDA, 0x35, 0x2C), 1f, -1f, 8.6f, 8.6f)
        paint.color = Color.rgb(0xB8, 0x24, 0x1E)
        canvas.drawPath(Path().apply { moveTo(4f, -6f); lineTo(-17f, -1.5f); lineTo(-17f, 2.5f); lineTo(4f, 6f); close() }, paint)
        oval(Color.rgb(0xC9, 0xD5, 0xEE), -18.5f, 0.8f, 5.4f, 5.4f)
        oval(Color.WHITE, -18.5f, 0f, 5f, 5f)
        return image
    }

    private fun paintGround(width: Int, height: Int): Bitmap {
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val size = minOf(width, height) / 800f
        val smallWidth = width / COARSE + 1
        val smallHeight = height / COARSE + 1
        val bumps = Bitmap.createBitmap(Snow.ground(smallWidth, smallHeight, COARSE / size), smallWidth, smallHeight, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(bumps, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        bumps.recycle()
        val grain = Bitmap.createBitmap(Snow.grain(GRAIN), GRAIN, GRAIN, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        grain.recycle()

        val right = width / size
        val bottom = height / size
        canvas.scale(size, size)
        paintBird(canvas, right)
        paintFir(canvas, 46f, 56f, 60f, 1)
        paintFir(canvas, 168f, 22f, 44f, 2)
        paintFir(canvas, right - 42, bottom - 100, 62f, 4)
        paintFir(canvas, right - 130, bottom - 28, 46f, 5)
        paintFir(canvas, right * 0.55f, 18f, 34f, 7)
        return image
    }

    /** Les pattes d'un oiseau passé par là. */
    private fun paintBird(canvas: Canvas, right: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 0x4A, 0x68, 0xAE)
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0..15) {
            val t = i / 15f
            canvas.save()
            canvas.translate(right - 30 - t * 330, 62 + sin(t * 3) * 38 + i % 2 * 9)
            canvas.rotate(180 - cos(t * 3) * 19)
            for (toe in intArrayOf(-32, 0, 32, 180)) {
                canvas.save()
                canvas.rotate(toe.toFloat())
                canvas.drawLine(0f, 0f, if (toe == 180) 5f else 9f, 0f, paint)
                canvas.restore()
            }
            canvas.restore()
        }
    }

    /** Un sapin vu d'en haut, enneigé du côté du soleil, et son ombre longue. */
    private fun paintFir(canvas: Canvas, x: Float, y: Float, size: Float, seed: Long) {
        val random = Random(seed)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val branch = Path()
        canvas.save()
        canvas.translate(x, y)
        canvas.save()
        canvas.rotate(atan2(Snow.SHADOW_Y, Snow.SHADOW_X) * DEGREES)
        paint.color = Color.argb(140, 0x26, 0x3A, 0x7A)
        paint.maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.NORMAL)
        branch.moveTo(0f, -size * 0.9f)
        for (side in intArrayOf(-1, 1)) for (n in 0..9) {
            val t = if (side < 0) n / 9f else 1 - n / 9f
            branch.lineTo(size * 3.1f * t, side * (size * 0.92f * (1 - t) + n % 2 * size * 0.1f))
        }
        branch.close()
        canvas.drawPath(branch, paint)
        canvas.restore()
        paint.maskFilter = null
        for (level in 0..5) {
            val long = size * (1 - level * 0.155f)
            val count = 19 - level * 2
            for (n in 0 until count) {
                val angle = n * 2 * PI.toFloat() / count + level * 0.5f + random.nextFloat() * 0.2f - 0.1f
                val lit = -cos(angle) * Snow.SHADOW_X - sin(angle) * Snow.SHADOW_Y
                canvas.save()
                canvas.rotate(angle * DEGREES)
                paint.color = Color.rgb((30 + lit * 20 + level * 4).toInt(), (66 + lit * 26 + level * 6).toInt(), (58 + lit * 14 + level * 3).toInt())
                canvas.drawPath(branch.leaf(0f, long, long * 0.15f), paint)
                paint.color = if (lit > 0) Color.argb(242, 255, 243, 228) else Color.argb(217, 150, 176, 226)
                canvas.drawPath(branch.leaf(long * 0.25f, long * 0.88f, long * 0.075f), paint)
                canvas.restore()
            }
        }
        canvas.restore()
    }

    private fun Path.leaf(start: Float, end: Float, half: Float): Path {
        rewind()
        moveTo(start, -half * 0.67f)
        quadTo(end * 0.62f, -half, end, 0f)
        quadTo(end * 0.62f, half, start, half * 0.67f)
        close()
        return this
    }

    private companion object {
        const val DEGREES = 180 / PI.toFloat()

        /** Les empreintes, dessinées pour [ANGLES] directions, sur [ATLAS] colonnes. */
        const val ANGLES = 32
        const val ATLAS = 8

        /** Longueur d'un pas, en unités de [Stroke], et sa durée en secondes. */
        const val STRIDE = 5.5f
        const val STEP_TIME = 0.085f
        const val JUMP = 0.65f
        const val FILL = 1.1f
        const val LONGEST_WALK = 5f

        const val ELF = 80
        const val FLAKES = 170
        const val DISC = 48
        const val COARSE = 8
        const val GRAIN = 256
    }
}
