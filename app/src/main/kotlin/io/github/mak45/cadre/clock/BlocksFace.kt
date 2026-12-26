package io.github.mak45.cadre.clock

import io.github.mak45.cadre.gl.Material
import io.github.mak45.cadre.gl.Mesh
import io.github.mak45.cadre.gl.Program
import io.github.mak45.cadre.gl.Studio
import io.github.mak45.cadre.gl.rgb
import io.github.mak45.cadre.shape.Motion
import io.github.mak45.cadre.shape.ShapeBuilder
import io.github.mak45.cadre.shape.roundedRect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Un mur de blocs : ceux qui dessinent l'heure avancent et s'éclairent, en cascade de gauche à droite. */
class BlocksFace(look: Look) : SolidFace(look) {
    private lateinit var program: Program
    private lateinit var batch: Mesh
    private lateinit var plaque: Mesh

    /** Le mur, plus grand que l'écran pour qu'on n'en voie jamais le bord. */
    private var columns = 0
    private var rows = 0
    private var target = FloatArray(0) // 0 : au repos, 1 : allumé
    private var level = FloatArray(0) // où en est chaque bloc, entre les deux
    private var speed = FloatArray(0)
    private var height = FloatArray(0)

    /** Ce que reçoit la puce graphique pour chaque bloc : x, y, avancée, éclat, puis la lumière à ses quatre coins. */
    private var blocks = FloatArray(0)
    private var time: ClockTime? = null
    private var clock = 0f // secondes, pour le mouvement continu

    private val rest = rgb(if (look.bright) 0xFFE9E5DC.toInt() else 0xFF2A323F.toInt())
    private val lit = rgb(look.accent)
    private val metal = if (look.bright) Material(0xFFF2EFE8.toInt(), 0.1f) else Material(0xFF1B212B.toInt(), 0.2f)

    override fun create() {
        super.create()
        studio.near.fill(if (look.bright) 0.2f else 0.02f) // le fond ne se voit que dans les fentes
        studio.far.fill(if (look.bright) 0.2f else 0.02f)
        program = Program(VERTEX, Studio.FRAGMENT)
        val half = 0.455f
        val block = ShapeBuilder().cut(roundedRect(-half, -half, half, half, 0f), 0f, -1.3f, 0.07f, closeBack = false).build()
        batch = Mesh(ShapeBuilder().repeat(block, BATCH).build())
        plaque = Mesh(ShapeBuilder().cut(roundedRect(-6.6f, -0.95f, 6.6f, 0.95f, 0.3f), 1f, -0.5f, 0.08f, closeBack = false).build())
    }

    override fun resize(width: Int, height: Int) {
        if (height > width) frame(width, height, 14f, 22f) else frame(width, height, 31f, 16.5f)
        columns = if (portrait) 19 else 37
        rows = if (portrait) 29 else 23
        val count = columns * rows
        target = FloatArray(count)
        level = FloatArray(count)
        speed = FloatArray(count)
        this.height = FloatArray(count)
        blocks = FloatArray(count * 8)
        time?.let { show(it, now = true) }
    }

    override fun show(time: ClockTime, now: Boolean) {
        this.time = time
        super.show(time, now)
        target.fill(0f)
        if (portrait) {
            write(time, 0, -9, colon = false)
            write(time, 2, -1, colon = false)
        } else {
            write(time, 0, if (look.date) -5 else -4, colon = true)
        }
        if (look.seconds) {
            val length = if (portrait) 11 else 25
            val first = (rows / 2 + (if (portrait) 8 else 4)) * columns + (columns - length) / 2
            // Un bloc entier à la fois : entre deux, plus rien ne bouge et rien n'est redessiné.
            for (i in 0 until (time.second + 1) * length / 60) target[first + i] = 0.4f
        }
        if (now) {
            target.copyInto(level)
            speed.fill(0f)
            measure()
        }
    }

    /** Écrit deux chiffres, ou l'heure entière, à [top] lignes du milieu. */
    private fun write(time: ClockTime, from: Int, top: Int, colon: Boolean) {
        val length = if (colon) 25 else 11
        var x = (columns - length) / 2
        for (i in from until if (colon) 4 else from + 2) {
            for (row in 0 until 7) for (dot in 0 until 5) {
                if (GLYPHS[time.digit(i)][row][dot] == '#') target[(rows / 2 + top + row) * columns + x + dot] = 1f
            }
            x += 6
            if (colon && i == 1) {
                for (row in listOf(2, 4)) target[(rows / 2 + top + row) * columns + x] = 1f
                x += 2
            }
        }
    }

    override fun animate(seconds: Float): Motion {
        clock = (clock + seconds) % LOOP
        var fastest = 0f
        for (i in level.indices) {
            // Ressort amorti, un peu plus lent à droite : les chiffres se retournent en cascade.
            val pull = (target[i] - level[i]) * (92 - 1.4f * (i % columns)) - speed[i] * 12
            speed[i] += pull * seconds.coerceAtMost(0.05f)
            level[i] += speed[i] * seconds.coerceAtMost(0.05f)
            fastest = maxOf(fastest, abs(speed[i]), abs(target[i] - level[i]))
        }
        val gliding = camera.animate(seconds)
        if (fastest < 0.004f) target.copyInto(level).also { speed.fill(0f) }
        if (fastest > 0f || look.floating) measure() // sinon seule la caméra bouge : le mur, lui, est déjà mesuré
        return if (fastest > 0.35f) Motion.FAST else if (fastest >= 0.004f || gliding) Motion.SLOW else Motion.NONE
    }

    /** Avancée de chaque bloc, puis lumière à ses coins selon ses voisins : une ombre portée, sans recalculer la scène. */
    private fun measure() {
        val middleX = (columns - 1) / 2f
        val middleY = (rows - 1) / 2f
        // Mur flottant : une onde part du centre et traverse le mur, une fois toutes les quatre secondes.
        val wave = clock % WAVE / WAVE * 60
        for (i in level.indices) {
            height[i] = level[i] * RISE
            if (!look.floating) continue
            val dx = i % columns - middleX
            val dy = i / columns - middleY
            val gap = sqrt(dx * dx + dy * dy) - wave
            height[i] += exp(-gap * gap * 0.2f) * 0.3f + sin(dx * 0.35f + clock * 0.43f) * sin(dy * 0.4f - clock * 0.32f) * 0.12f
        }
        for (i in level.indices) {
            val column = i % columns
            val row = i / columns
            val at = i * 8
            blocks[at] = column - middleX
            blocks[at + 1] = middleY - row
            blocks[at + 2] = height[i]
            blocks[at + 3] = level[i].coerceIn(0f, 1f)
            for (corner in 0..3) {
                val x = column + (corner % 2) * 0.9f - 0.45f
                val y = row + (corner / 2) * 0.9f - 0.45f
                blocks[at + 4 + corner] = 1 - 0.62f * maxOf(shadow(x, y, height[i], 0.45f), shadow(x, y, height[i], 1f))
            }
        }
    }

    /** Part de la lumière arrêtée [up] plus haut que le point ([x], [y], [z]), en remontant vers la lampe. */
    private fun shadow(x: Float, y: Float, z: Float, up: Float): Float {
        val column = Math.round(x - 0.515f * up)
        val row = Math.round(y - 0.957f * up)
        if (column !in 0 until columns || row !in 0 until rows) return 0f
        return ((height[row * columns + column] - z - up) * 1.6f + 0.3f).coerceIn(0f, 1f)
    }

    override fun draw() {
        studio.begin()
        val plaqueY = if (portrait) -9.6f else -6.6f
        if (look.date) studio.draw(plaque, at(0f, plaqueY, 0f), metal)
        studio.light(program)
        program.color("uRest", rest)
        program.color("uLit", lit)
        program.set("uBody", 1f, 1f, 1f)
        program.set("uShine", 0.07f, 0.07f, 0.07f)
        program.set("uGlow", if (look.bright) 0.06f else 0.12f)
        for (from in 0 until columns * rows step BATCH) {
            val count = minOf(BATCH, columns * rows - from)
            program.fill("uBlocks", blocks, from * 2, count * 2)
            batch.draw(count, BATCH)
        }
        studio.wall()
        if (look.date) date.draw(0f, plaqueY, 1.02f, 1.5f, writing)
    }

    private companion object {
        const val RISE = 1.4f // avancée d'un bloc allumé

        /** Le mouvement continu repart de zéro à ce rythme, sans que cela se voie : toutes ses ondes tombent juste. */
        const val LOOP = 200 * PI.toFloat()
        const val WAVE = LOOP / 157 // quatre secondes
        const val BATCH = 56 // la plus petite puce permise reçoit 128 vec4 : deux par bloc, et le reste pour la lumière

        const val VERTEX = Studio.LIGHT + """
            uniform vec4 uBlocks[112];
            uniform vec3 uRest;
            uniform vec3 uLit;
            uniform float uGlow;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec2 aUv;
            varying vec2 vUv;
            varying float vHeight;

            void main() {
                int index = int(aUv.x + 0.5) * 2;
                vec4 block = uBlocks[index];
                vec4 corners = uBlocks[index + 1];
                light(aPosition + block.xyz, aNormal);
                vec2 side = aPosition.xy / 0.91 + 0.5;
                float open = mix(mix(corners.z, corners.w, side.x), mix(corners.x, corners.y, side.x), side.y);
                // Entre deux blocs, la lumière se perd en profondeur.
                open *= smoothstep(-1.0, 0.1, aPosition.z + min(block.z, 0.0) + block.z * 0.6);
                vLight = vec4(mix(uRest, uLit, block.w) * (vLight.rgb * open + block.w * uGlow), 1.0);
                vUv = vec2(0.0);
                vHeight = 0.0;
            }"""

        val GLYPHS = listOf(
            listOf(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."),
            listOf("..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."),
            listOf(".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"),
            listOf(".###.", "#...#", "....#", "..##.", "....#", "#...#", ".###."),
            listOf("...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#."),
            listOf("#####", "#....", "####.", "....#", "....#", "#...#", ".###."),
            listOf(".###.", "#....", "#....", "####.", "#...#", "#...#", ".###."),
            listOf("#####", "....#", "...#.", "..#..", "..#..", ".#...", ".#..."),
            listOf(".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###."),
            listOf(".###.", "#...#", "#...#", ".####", "....#", "....#", ".###."),
        )
    }
}
