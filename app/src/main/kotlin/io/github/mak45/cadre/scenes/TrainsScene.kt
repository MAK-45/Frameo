package io.github.mak45.cadre.scenes

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.Text
import io.github.mak45.cadre.engine.Scene
import io.github.mak45.cadre.engine.ScreenType
import io.github.mak45.cadre.trains.IdfMobilites
import io.github.mak45.cadre.trains.Timetable
import io.github.mak45.cadre.trains.Train
import io.github.mak45.cadre.trains.Trip
import io.github.mak45.cadre.trains.Trouble
import io.github.mak45.cadre.trains.parisTime
import io.github.mak45.cadre.trains.splitName

val TrainsType = ScreenType(
    id = "trains",
    label = "Trains",
    about = "Les prochains trains de la ligne J entre deux gares, en temps réel.",
    icon = "M9 3 L15 3 A4 4 0 0 1 19 7 L19 14 A3 3 0 0 1 16 17 L8 17 A3 3 0 0 1 5 14 L5 7 A4 4 0 0 1 9 3 Z M5 11 L19 11 M12 5.5 L12 11 M8.4 14 L8.5 14 M15.5 14 L15.6 14 M8.5 17 L6 21 M15.5 17 L18 21",
    fields = listOf(
        Choice("from", "Gare de départ", IdfMobilites.STATIONS, default = IdfMobilites.ARGENTEUIL),
        Choice("to", "Gare d'arrivée", IdfMobilites.STATIONS, default = IdfMobilites.PARIS_SAINT_LAZARE),
        Text(
            "key", "Clé Île-de-France Mobilités", hint = "Colle ta clé",
            help = "Gratuite, sur prim.iledefrance-mobilites.fr : «\u00A0Mes jetons d'authentification\u00A0», onglet API. " +
                "Plus simple à coller depuis un téléphone.",
        ),
    ) + Screen.PASSING,
    missing = { app, screen ->
        val key = keyOf(app, screen)
        when {
            key.isEmpty() -> "Il manque ta clé Île-de-France Mobilités : colle-la dans les réglages de l'écran Trains."
            !IdfMobilites.isKeyReadable(key) -> "Ta clé Île-de-France Mobilités contient un caractère impossible. Colle-la à nouveau."
            screen.values.text("from") == screen.values.text("to") -> "Choisis deux gares différentes."
            else -> null
        }
    },
    create = ::TrainsScene,
)

/** La clé de l'écran ou, s'il n'en a pas, celle d'un autre écran Trains : une seule suffit pour l'aller et le retour. */
private fun keyOf(app: CadreApp, screen: Screen): String {
    val own = screen.values.text("key")
    if (own.isNotEmpty()) return own
    val others = app.store.current.screens.filter { it.kind.id == screen.kind.id }
    return others.map { it.values.text("key") }.firstOrNull { it.isNotEmpty() }.orEmpty()
}

class TrainsScene(context: Context, app: CadreApp, screen: Screen) : Scene(context, app, screen) {
    private val trip = Trip(keyOf(app, screen), screen.values.text("from"), screen.values.text("to"))

    /** Choisi dans le menu, il ne reste qu'un moment. Dans le défilement, il revient toute la journée. */
    private val stay = screen.stay.takeIf { app.store.current.pinned == screen.id }
    private val tick = Runnable { show() }
    override val view = TrainsView(context, nameOf(trip.from), nameOf(trip.to))

    override fun start() {
        app.trains.watch(trip, stay, ::show)
        show()
    }

    override fun stop() {
        app.trains.unwatch()
        app.main.removeCallbacks(tick)
    }

    private fun show() {
        val now = app.trains.now
        val timetable = app.trains.timetable
        view.show(timetable, app.trains.trouble, now, app.trains.detail)
        app.main.removeCallbacks(tick)
        app.main.postDelayed(tick, (timetable ?: NO_TRAIN).nextChange(now) - now)
    }

    private companion object {
        val NO_TRAIN = Timetable(0, emptyList())
        fun nameOf(station: String) = IdfMobilites.STATIONS.first { it.value == station }.label
    }
}

/** Tableau des départs. Le texte est préparé quand il change, quelques fois par minute au plus : dessiner ne crée rien. */
class TrainsView(context: Context, private val from: String, private val to: String) : View(context) {
    /** Un train, tel qu'il s'écrit. */
    private class Row(val train: Train, now: Long) {
        private val left = train.minutesLeft(now)

        /** Un nombre suivi de « min », ou un texte entier quand ce serait trompeur : [isWaitInMinutes] dit lequel. */
        val wait = when {
            left >= 60 -> "${left / 60} h %02d".format(left % 60)
            left > 0 -> "$left"
            train.isAtPlatform -> "À quai"
            else -> "À l'approche"
        }
        val isWaitInMinutes = left in 1..59

        /** La même chose dans la liste, où la place manque. */
        val shortWait = if (left > 0) wait else "<1"
        val isShortWaitInMinutes = left < 60
        val isDirect = train.isDirect && !train.isCancelled
        val badge = if (train.isCancelled) "Supprimé" else if (train.isDirect) "Direct" else "Non direct"
        val planned = parisTime(train.planned)
        val leaves = parisTime(train.expected)
        val arrives = train.arrival?.let(::parisTime).orEmpty()
        val duration = train.duration?.let { "$it min de trajet" }.orEmpty()
        val platform = if (train.platform.isEmpty() || train.isCancelled) "" else "Voie ${train.platform}"
        val delay = if (!train.isLate) "" else if (train.delay > 0) "+${train.delay} min" else "Retardé"
        val state = when {
            train.delay > 0 -> "Retard de ${train.delay} min"
            train.isLate -> "Retardé"
            train.isAtPlatform && left > 0 -> "À quai"
            else -> "À l'heure"
        }
    }

    private var clock = ""
    private var caption = ""

    /** Vrai si les horaires datent un peu : on les montre quand même, en disant de quand. */
    private var isStale = false
    private var isInTrouble = false
    private var next: Row? = null
    private var others = emptyList<Row>()
    private var message = ""

    /** Écrit en petit sous le message. */
    private var detail = ""
    private var paragraph: StaticLayout? = null

    /** Les arrêts du prochain train, chacun sur une ou deux lignes. Vide s'ils sont trop serrés : [stopCount] les remplace. */
    private var stopNames = emptyList<List<String>>()
    private var stopCount = ""

    private val background = Paint()
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** Réservé à [paragraph], qui le garde jusqu'au dessin. */
    private val prose = TextPaint(text).apply {
        color = Color.WHITE
        typeface = light
    }

    private val isPortrait get() = height > width

    /** Petit côté de l'écran, auquel toutes les tailles se rapportent. */
    private val unit get() = minOf(width, height).toFloat()

    /** [reason] : ce qui a causé [trouble], pour qu'une photo de l'écran suffise à le comprendre. */
    fun show(timetable: Timetable?, trouble: Trouble?, now: Long, reason: String = "") {
        val trains = timetable?.upcoming(now).orEmpty()
        val first = timetable?.next(now)
        next = first?.let { Row(it, now) }
        others = trains.filter { it !== first }.take(MAX_ROWS).map { Row(it, now) }
        clock = parisTime(now)
        isStale = timetable != null && now - timetable.fetchedAt > STALE_MS
        isInTrouble = trouble != null
        caption = when {
            !isStale -> "Prochain train  ·  ${first?.mission.orEmpty()}".trimEnd(' ', '·')
            isInTrouble -> "Sans nouvelles depuis ${parisTime(timetable!!.fetchedAt)}"
            else -> "Horaires de ${parisTime(timetable!!.fetchedAt)}"
        }
        message = when {
            first != null -> ""
            trains.isNotEmpty() -> "Tous les trains annoncés sont supprimés."
            trouble != null -> trouble.message
            timetable == null || isStale -> "Je demande les horaires…"
            else -> "Aucun train n'est annoncé dans l'heure qui vient."
        }
        detail = if (message == trouble?.message) reason else ""
        arrange()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        background.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(), Color.rgb(0x14, 0x1E, 0x30), Color.rgb(0x0A, 0x0E, 0x16), Shader.TileMode.CLAMP,
        )
        arrange()
    }

    /** Ce qui dépend à la fois du contenu et de la place : le message, et les noms des arrêts. */
    private fun arrange() {
        if (width == 0) return
        val inside = width - 2 * unit * (MARGIN + PADDING)
        prose.textSize = unit * 0.046f
        paragraph = if (message.isEmpty()) null else {
            val words = SpannableStringBuilder(message)
            if (detail.isNotEmpty()) {
                words.append("\n\n").append(detail)
                for (style in listOf(RelativeSizeSpan(0.6f), ForegroundColorSpan(FAINT))) {
                    words.setSpan(style, message.length, words.length, SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            StaticLayout.Builder.obtain(words, 0, words.length, prose, inside.toInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.25f).build()
        }
        val stops = next?.train?.stops.orEmpty()
        text.typeface = light
        text.textSize = unit * stopSize
        val room = inside / (stops.size + 1) - unit * 0.012f
        val names = stops.map { if (text.measureText(it) <= room) listOf(it) else splitName(it) }
        stopNames = if (names.all { lines -> lines.all { text.measureText(it) <= room } }) names else emptyList()
        stopCount = if (stops.isEmpty()) "Sans arrêt" else "${stops.size} arrêts"
    }

    private val stopSize get() = if (isPortrait) 0.029f else 0.031f

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), background)
        if (isPortrait) drawPortrait(canvas, unit) else drawLandscape(canvas, unit)
    }

    private fun drawLandscape(canvas: Canvas, unit: Float) {
        val margin = unit * MARGIN
        val left = margin + unit * PADDING
        val right = width - left
        drawLogo(canvas, margin, unit * 0.045f, unit * 0.075f)
        val clockWidth = drawClock(canvas, width - margin, unit * 0.1f, unit)
        val title = margin + unit * 0.098f
        val room = width - margin - clockWidth - title
        text.typeface = light
        text.textSize = unit * TITLE
        val size = unit * TITLE * minOf(1f, room / (text.measureText(from) + unit * TITLE * 1.9f + text.measureText(to)))
        val arrow = write(canvas, from, title, unit * 0.1f, size, light) + size * 0.45f
        write(canvas, to, drawArrow(canvas, arrow, unit * 0.1f, size), unit * 0.1f, size, light)

        val row = next
        if (row == null) return drawMessage(canvas, unit * 0.15f, left, right, unit)
        card(canvas, unit * 0.15f, unit * 0.655f, unit)
        drawCaption(canvas, left, unit * 0.203f, unit)
        val end = drawWait(canvas, row, left, unit * 0.447f, unit * 0.295f)
        drawBadge(canvas, row, end + unit * 0.06f, unit * 0.342f, unit * 0.09f)
        drawState(canvas, row, right, unit * 0.333f, unit)
        drawTrip(canvas, row, left, right, unit * 0.565f, unit)
        drawRows(canvas, unit * 0.665f, unit * 0.98f, 4, left, right, unit)
    }

    private fun drawPortrait(canvas: Canvas, unit: Float) {
        val margin = unit * MARGIN
        val left = margin + unit * PADDING
        val right = width - left
        drawLogo(canvas, margin, unit * 0.055f, unit * 0.075f)
        val clockWidth = drawClock(canvas, width - margin, unit * 0.11f, unit)
        val title = margin + unit * 0.098f
        writeWithin(canvas, from, title, unit * 0.11f, width - margin - clockWidth - title, unit * TITLE)
        val arrow = drawArrow(canvas, title, unit * 0.18f, unit * TITLE)
        writeWithin(canvas, to, arrow, unit * 0.18f, width - margin - arrow, unit * TITLE)

        val row = next
        if (row == null) return drawMessage(canvas, unit * 0.225f, left, right, unit)
        card(canvas, unit * 0.225f, unit * 1.02f, unit)
        drawCaption(canvas, left, unit * 0.285f, unit)
        drawWait(canvas, row, left, unit * 0.595f, unit * 0.38f)
        drawBadge(canvas, row, left, unit * 0.7f, unit * 0.09f)
        drawState(canvas, row, right, unit * 0.69f, unit)
        drawTrip(canvas, row, left, right, unit * 0.88f, unit)
        drawRows(canvas, unit * 1.035f, unit * 1.575f, 6, left, right, unit)
    }

    private fun card(canvas: Canvas, top: Float, bottom: Float, unit: Float) {
        shape.style = Paint.Style.FILL
        shape.color = CARD
        canvas.drawRoundRect(unit * MARGIN, top, width - unit * MARGIN, bottom, unit * 0.035f, unit * 0.035f, shape)
    }

    /** Aucun train à prendre : la carte dit pourquoi, et montre dessous ceux qui sont supprimés. */
    private fun drawMessage(canvas: Canvas, top: Float, left: Float, right: Float, unit: Float) {
        val paragraph = paragraph ?: return
        val rows = minOf(others.size, 4)
        val bottom = height - unit * MARGIN - rows * unit * ROW
        card(canvas, top, bottom, unit)
        canvas.save()
        canvas.translate(left, (top + bottom - paragraph.height) / 2f)
        paragraph.draw(canvas)
        canvas.restore()
        drawRows(canvas, bottom + unit * 0.02f, bottom + unit * 0.02f + rows * unit * ROW, rows, left, right, unit)
    }

    private fun drawLogo(canvas: Canvas, x: Float, y: Float, size: Float) {
        shape.style = Paint.Style.FILL
        shape.color = LINE
        canvas.drawRoundRect(x, y, x + size, y + size, size * 0.2f, size * 0.2f, shape)
        write(canvas, "J", x + size / 2, y + size * 0.77f, size * 0.76f, medium, Color.BLACK, Paint.Align.CENTER)
    }

    /** Renvoie la largeur prise, marge comprise. */
    private fun drawClock(canvas: Canvas, right: Float, y: Float, unit: Float): Float {
        write(canvas, clock, right, y, unit * TITLE, light, align = Paint.Align.RIGHT)
        return text.measureText(clock) + unit * 0.05f
    }

    /** Une flèche à la hauteur d'un texte de taille [size]. Renvoie l'endroit où écrire la suite. */
    private fun drawArrow(canvas: Canvas, x: Float, y: Float, size: Float): Float {
        val middle = y - size * 0.34f
        val end = x + size
        val head = size * 0.3f
        line(canvas, x, middle, end, middle, size * 0.075f)
        line(canvas, end - head, middle - head, end, middle, size * 0.075f)
        line(canvas, end - head, middle + head, end, middle, size * 0.075f)
        return end + size * 0.45f
    }

    private fun drawCaption(canvas: Canvas, x: Float, y: Float, unit: Float) =
        write(canvas, caption, x, y, unit * 0.034f, light, if (isStale && isInTrouble) WARNING else FAINT)

    /** Les minutes, en très grand. Renvoie où elles se terminent. */
    private fun drawWait(canvas: Canvas, row: Row, x: Float, y: Float, size: Float): Float {
        if (!row.isWaitInMinutes) return write(canvas, row.wait, x, y - size * 0.2f, size * if (isPortrait) 0.35f else 0.4f, light)
        val end = write(canvas, row.wait, x - size * 0.04f, y, size, thin)
        return write(canvas, "min", end + size * 0.04f, y, size * 0.3f, light)
    }

    /** Étiquette pleine pour un direct, discrète sinon : on doit les distinguer du fond de la pièce. */
    private fun drawBadge(canvas: Canvas, row: Row, x: Float, y: Float, height: Float, fixedWidth: Float = 0f) {
        text.typeface = medium
        text.textSize = height * 0.54f
        val width = if (fixedWidth > 0) fixedWidth else text.measureText(row.badge) + height * 0.8f
        val isCancelled = row.train.isCancelled
        shape.style = Paint.Style.FILL
        shape.color = if (row.isDirect) LINE else if (isCancelled) CANCELLED else QUIET
        canvas.drawRoundRect(x, y - height / 2, x + width, y + height / 2, height / 2, height / 2, shape)
        val ink = if (row.isDirect) Color.BLACK else if (isCancelled) WARNING else Color.WHITE
        write(canvas, row.badge, x + width / 2, y + height * 0.19f, height * 0.54f, medium, ink, Paint.Align.CENTER)
    }

    private fun drawState(canvas: Canvas, row: Row, x: Float, y: Float, unit: Float) {
        write(canvas, row.platform, x, y, unit * TITLE, light, align = Paint.Align.RIGHT)
        if (isStale) return // plus rien ne le confirme
        val ink = if (row.train.isLate) WARNING else FAINT
        val below = if (row.platform.isEmpty()) 0.022f else 0.056f
        write(canvas, row.state, x, y + unit * below, unit * 0.036f, light, ink, Paint.Align.RIGHT)
    }

    /** Le trajet comme sur un plan de ligne : les heures aux deux bouts, un point par arrêt. */
    private fun drawTrip(canvas: Canvas, row: Row, left: Float, right: Float, y: Float, unit: Float) {
        val middle = (left + right) / 2
        val above = y - unit * 0.034f
        val small = unit * 0.034f
        val end = write(canvas, row.leaves, left, above, unit * TITLE, light, if (row.train.isLate) WARNING else Color.WHITE)
        if (row.train.delay > 0) writeStruck(canvas, row.planned, end + small * 0.5f, above, small)
        write(canvas, row.arrives, right, above, unit * TITLE, light, align = Paint.Align.RIGHT)
        write(canvas, row.duration, middle, above, small, light, FAINT, Paint.Align.CENTER)
        val radius = unit * 0.015f
        drawTrack(canvas, row, left + radius, right - radius, y, unit * 0.01f, radius)

        val size = unit * stopSize
        val below = y + unit * 0.05f
        if (stopNames.isEmpty()) write(canvas, stopCount, middle, below, size, light, FAINT, Paint.Align.CENTER)
        val step = (right - left - 2 * radius) / (stopNames.size + 1)
        for (i in stopNames.indices) for (n in stopNames[i].indices) {
            val x = left + radius + step * (i + 1)
            write(canvas, stopNames[i][n], x, below + size * 1.15f * n, size, light, FAINT, Paint.Align.CENTER)
        }
    }

    private fun drawTrack(canvas: Canvas, row: Row, left: Float, right: Float, y: Float, thickness: Float, radius: Float) {
        line(canvas, left, y, right, y, thickness)
        val stops = row.train.stops.size
        for (i in 1..stops) dot(canvas, left + (right - left) * i / (stops + 1), y, radius * 0.62f, Color.WHITE)
        dot(canvas, left, y, radius, LINE)
        dot(canvas, left, y, radius * 0.5f, DEEP)
        dot(canvas, right, y, radius, LINE)
        dot(canvas, right, y, radius * 0.5f, DEEP)
    }

    private fun drawRows(canvas: Canvas, top: Float, bottom: Float, count: Int, left: Float, right: Float, unit: Float) {
        val height = (bottom - top) / count
        for (i in 0 until minOf(count, others.size)) drawRow(canvas, others[i], left, right, top + height * (i + 0.5f), unit)
    }

    private fun drawRow(canvas: Canvas, row: Row, left: Float, right: Float, y: Float, unit: Float) {
        val size = unit * 0.044f
        val small = size * 0.8f
        val baseline = y + size * 0.35f
        val start = left + unit * if (isPortrait) 0.375f else 0.44f
        drawBadge(canvas, row, left + unit * if (isPortrait) 0.155f else 0.19f, y, unit * 0.056f, unit * 0.186f)
        if (row.train.isCancelled) return writeStruck(canvas, row.leaves, start, baseline, size)

        if (row.isShortWaitInMinutes) {
            write(canvas, row.shortWait, left + unit * 0.054f, baseline, size, medium, align = Paint.Align.RIGHT)
            write(canvas, "min", left + unit * 0.066f, baseline, small, light, FAINT)
        } else {
            write(canvas, row.shortWait, left, baseline, small, medium)
        }
        val gap = unit * 0.022f
        val end = if (isPortrait) right else start + unit * 0.6f
        val trackStart = write(canvas, row.leaves, start, baseline, size, light, if (row.train.isLate) WARNING else Color.WHITE) + gap
        write(canvas, row.arrives, end, baseline, size, light, align = Paint.Align.RIGHT)
        drawTrack(canvas, row, trackStart, end - text.measureText(row.arrives) - gap, y, unit * 0.005f, unit * 0.009f)
        if (isPortrait) return
        write(canvas, row.platform, right, baseline, small, light, FAINT, Paint.Align.RIGHT)
        write(canvas, row.delay, right - unit * 0.14f, baseline, small, light, WARNING, Paint.Align.RIGHT)
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        shape.style = Paint.Style.FILL
        shape.color = color
        canvas.drawCircle(x, y, radius, shape)
    }

    private fun line(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, thickness: Float) {
        shape.style = Paint.Style.STROKE
        shape.strokeWidth = thickness
        shape.color = LINE
        canvas.drawLine(x1, y1, x2, y2, shape)
    }

    /** Renvoie où le texte se termine, quand il est écrit de gauche à droite. */
    private fun write(
        canvas: Canvas, value: String, x: Float, y: Float, size: Float, face: Typeface,
        color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT,
    ): Float {
        text.typeface = face
        text.textSize = size
        text.color = color
        text.textAlign = align
        canvas.drawText(value, x, y, text)
        return x + text.measureText(value)
    }

    /** Rapetisse le texte s'il le faut pour tenir dans [room]. */
    private fun writeWithin(canvas: Canvas, value: String, x: Float, y: Float, room: Float, size: Float) {
        text.typeface = light
        text.textSize = size
        write(canvas, value, x, y, size * minOf(1f, room / text.measureText(value)), light)
    }

    /** Une heure qui n'est plus la bonne. */
    private fun writeStruck(canvas: Canvas, value: String, x: Float, y: Float, size: Float) {
        text.isStrikeThruText = true
        write(canvas, value, x, y, size, light, FAINT)
        text.isStrikeThruText = false
    }

    private companion object {
        const val MARGIN = 0.07f
        const val PADDING = 0.045f
        const val TITLE = 0.054f
        const val ROW = 0.08f
        const val MAX_ROWS = 6
        const val STALE_MS = 3 * 60_000L

        /** Couleur officielle de la ligne J. */
        val LINE = Color.rgb(0xD2, 0xD2, 0x00)
        val WARNING = Color.rgb(0xFF, 0x8A, 0x7A)
        val FAINT = Color.argb(165, 255, 255, 255)
        val CARD = Color.argb(16, 255, 255, 255)
        val QUIET = Color.argb(46, 255, 255, 255)
        val CANCELLED = Color.argb(40, 0xFF, 0x8A, 0x7A)
        val DEEP = Color.rgb(0x10, 0x18, 0x26)
    }
}
