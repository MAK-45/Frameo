package io.github.mak45.cadre.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import io.github.mak45.cadre.remote.QrCode

/** Affiche un QR code, avec la marge blanche dont les téléphones ont besoin pour le reconnaître. */
class QrView(context: Context, content: String, private val side: Int) : View(context) {
    private val code = QrCode.encode(content)
    private val black = Paint().apply { color = Color.BLACK }

    init {
        contentDescription = "QR code de la télécommande"
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) = setMeasuredDimension(side, side)

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.WHITE)
        val cells = code.size + 2 * QUIET_ZONE
        val cell = side / cells
        val start = (side - cell * code.size) / 2f
        for (y in 0 until code.size) for (x in 0 until code.size) {
            if (code.isDark(x, y)) {
                canvas.drawRect(start + x * cell, start + y * cell, start + (x + 1) * cell, start + (y + 1) * cell, black)
            }
        }
    }

    private companion object {
        const val QUIET_ZONE = 4
    }
}
