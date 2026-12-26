package io.github.mak45.cadre.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.shape.Pen
import io.github.mak45.cadre.shape.trace
import io.github.mak45.cadre.ui.Ui.add
import io.github.mak45.cadre.ui.Ui.dp
import java.io.IOException

/** Ce que les menus gardent tant qu'ils sont ouverts : les vignettes déjà lues, et la position de chaque rangée. */
class MenuMemory(private val context: Context) {
    val places = HashMap<String, Int>()
    private val images = HashMap<String, Bitmap?>()

    /** Une vignette de `assets/remote/`, la même que sur le téléphone, lue à la finesse utile. Null si elle n'existe pas. */
    fun image(name: String): Bitmap? = images.getOrPut(name) {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inSampleSize = (IMAGE_WIDTH / dp(context, Pieces.PICTURE_WIDTH)).coerceAtLeast(1)
        }
        try {
            context.assets.open("remote/$name").use { BitmapFactory.decodeStream(it, null, options) }
        } catch (_: IOException) {
            null
        }
    }

    fun clear() {
        places.clear()
        images.clear()
    }

    private companion object {
        /** Largeur des vignettes, celle des captures de la télécommande. */
        const val IMAGE_WIDTH = 480
    }
}

/** Un pictogramme au trait, décrit comme dans [trace]. */
class IconDrawable(icon: String, color: Int, private val size: Int) : Drawable() {
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = size / 24f * 1.6f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    init {
        trace(icon, object : Pen {
            override fun move(x: Float, y: Float) = path.moveTo(x, y)
            override fun line(x: Float, y: Float) = path.lineTo(x, y)
            override fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = path.cubicTo(x1, y1, x2, y2, x, y)
            override fun close() = path.close()
        })
        path.transform(Matrix().apply { setScale(size / 24f, size / 24f) })
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) = paint.setAlpha(alpha)
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }

    @Deprecated("Demandé par Android jusqu'à la version 9")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Une rangée qui défile de côté et amène en vue l'élément choisi. Les menus sont reconstruits à chaque changement : [id]
 * lui permet de repartir de la position où elle était.
 */
class Shelf(context: Context, private val id: String, private val memory: MenuMemory) : HorizontalScrollView(context) {
    private val row = Ui.row(context)
    private var chosen: View? = null
    private var placed = false

    init {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }

    fun add(child: View, isChosen: Boolean = false) {
        row.add(child, gap = 10)
        if (isChosen) chosen = child
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (placed) return
        placed = true
        val target = chosen?.let { it.left - (width - it.width) / 2 } ?: 0
        val before = memory.places[id]
        scrollTo(before ?: target, 0)
        if (before != null) post { smoothScrollTo(target, 0) }
    }

    override fun onScrollChanged(left: Int, top: Int, oldLeft: Int, oldTop: Int) {
        super.onScrollChanged(left, top, oldLeft, oldTop)
        memory.places[id] = left
    }
}

/** Les éléments illustrés des menus. */
object Pieces {
    const val PICTURE_WIDTH = 150

    /** Grande touche pour un mode du cadre : pictogramme, nom, et une [hint] qui dit ce que fait l'appui. */
    fun tile(
        context: Context, icon: String, label: String, hint: String, selected: Boolean = false, faded: Boolean = false, action: () -> Unit,
    ): View {
        val ink = if (selected) Ui.ON_ACCENT else if (faded) Ui.FAINT else Ui.INK
        val picture = ImageView(context).apply { if (icon.isNotEmpty()) setImageDrawable(IconDrawable(icon, ink, dp(context, 34))) }
        fun line(text: String, size: Float) = Ui.text(context, text, size, ink).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        return Ui.column(context).add(picture, gap = 8).add(line(label, 17f)).add(line(hint, 13f).apply { alpha = 0.75f }).apply {
            gravity = Gravity.CENTER
            minimumWidth = dp(context, 128)
            minimumHeight = dp(context, 116)
            setPadding(dp(context, 12), dp(context, 12), dp(context, 12), dp(context, 8))
            background = Ui.pressable(if (selected) Ui.ACCENT else if (faded) Ui.SUNKEN else Ui.CARD, dp(context, 18).toFloat())
            contentDescription = if (hint.isEmpty()) label else "$label, $hint"
            isSelected = selected
            setOnClickListener { action() }
        }
    }

    /** Les images d'un choix, côte à côte. */
    fun gallery(context: Context, memory: MenuMemory, field: Choice, current: String, choose: (String) -> Unit): Shelf {
        val shelf = Shelf(context, field.key, memory)
        for (option in field.options) {
            val selected = option.value == current
            shelf.add(picture(context, memory.image(option.image), option.label, selected) { choose(option.value) }, selected)
        }
        return shelf
    }

    private fun picture(context: Context, image: Bitmap?, label: String, selected: Boolean, action: () -> Unit): View {
        val edge = dp(context, 3)
        val round = dp(context, 12).toFloat()
        val picture = ImageView(context).apply {
            setImageBitmap(image)
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Ui.SUNKEN)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, round - edge)
            }
        }
        val framed = Ui.column(context).apply {
            setPadding(edge, edge, edge, edge)
            background = Ui.rounded(if (selected) Ui.ACCENT else Ui.CARD, round)
            addView(picture, LinearLayout.LayoutParams(dp(context, PICTURE_WIDTH), dp(context, PICTURE_WIDTH * 5 / 8)))
        }
        return Ui.column(context).apply {
            addView(framed, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(
                Ui.text(context, label, 15f, if (selected) Ui.ACCENT else Ui.INK).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(context, 4) },
            )
            contentDescription = label
            isSelected = selected
            setOnClickListener { action() }
        }
    }

    /** Les couleurs d'un choix, en pastilles. */
    fun swatches(context: Context, memory: MenuMemory, field: Choice, current: String, choose: (String) -> Unit): Shelf {
        val shelf = Shelf(context, field.key, memory)
        for (option in field.options) {
            val selected = option.value == current
            val swatch = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(option.color ?: Ui.CARD)
                    setStroke(dp(context, 4), if (selected) Ui.INK else Ui.CARD)
                }
                minimumWidth = dp(context, 52)
                minimumHeight = dp(context, 52)
                contentDescription = option.label
                isSelected = selected
                setOnClickListener { choose(option.value) }
            }
            shelf.add(swatch, selected)
        }
        return shelf
    }
}
