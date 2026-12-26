package io.github.mak45.cadre.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Couleurs et petits éléments communs aux menus du cadre. Vues Android simples : rien à charger, rien à mesurer. */
object Ui {
    val BACKGROUND = Color.rgb(0x0E, 0x11, 0x16)
    val CARD = Color.rgb(0x20, 0x26, 0x30)
    val SUNKEN = Color.rgb(0x19, 0x1E, 0x26)
    val INK = Color.rgb(0xF2, 0xF4, 0xF7)
    val FAINT = Color.rgb(0x9A, 0xA4, 0xB2)
    val ACCENT = Color.rgb(0xFF, 0xB4, 0x54)
    val ON_ACCENT = Color.rgb(0x2A, 0x1C, 0x05)
    val WARNING = Color.rgb(0xFF, 0x8A, 0x7A)

    fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    fun text(context: Context, value: CharSequence, size: Float = 18f, color: Int = INK) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    fun title(context: Context, value: String) = text(context, value, 24f).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** Message centré sur tout l'écran. */
    fun message(context: Context, value: String) = text(context, value, 24f, FAINT).apply {
        gravity = Gravity.CENTER
        setPadding(dp(context, 64), dp(context, 32), dp(context, 64), dp(context, 32))
        setLineSpacing(0f, 1.25f)
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    fun button(context: Context, label: String, primary: Boolean = false, action: () -> Unit) =
        text(context, label, 18f, if (primary) ON_ACCENT else INK).apply {
            gravity = Gravity.CENTER
            minHeight = dp(context, 56)
            minWidth = dp(context, 56)
            setPadding(dp(context, 22), 0, dp(context, 22), 0)
            background = pressable(if (primary) ACCENT else CARD, dp(context, 28).toFloat())
            setOnClickListener { action() }
        }

    /** Bouton réduit à un symbole ; [description] est lue par les outils d'accessibilité. */
    fun symbol(context: Context, symbol: String, description: String, action: () -> Unit) =
        button(context, symbol, action = action).apply {
            textSize = 28f
            includeFontPadding = false
            setPadding(0, 0, 0, dp(context, 4))
            contentDescription = description
        }

    fun row(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun column(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun rounded(color: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
    }

    fun pressable(color: Int, radius: Float): Drawable =
        RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), rounded(color, radius), rounded(Color.WHITE, radius))

    /** Ajoute [child] avec une marge à droite ou en bas, et un poids pour occuper la place restante. */
    fun LinearLayout.add(child: View, gap: Int = 0, weight: Float = 0f, stretch: Boolean = false): LinearLayout {
        val horizontal = orientation == LinearLayout.HORIZONTAL
        val fill = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val layout = when {
            horizontal -> LinearLayout.LayoutParams(if (weight > 0) 0 else wrap, if (stretch) fill else wrap, weight)
            else -> LinearLayout.LayoutParams(fill, if (weight > 0) 0 else wrap, weight)
        }
        if (horizontal) layout.rightMargin = dp(context, gap) else layout.bottomMargin = dp(context, gap)
        addView(child, layout)
        return this
    }
}
