package io.github.mak45.cadre.photos

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Affiche une photo déjà à la taille de l'écran, avec un fondu quand elle change. */
class PhotoView(context: Context) : View(context) {
    private var front: Bitmap? = null
    private var incoming: Bitmap? = null
    private var fade: ValueAnimator? = null
    private val paint = Paint()

    /** Appelé dès que la taille est connue, puis à chaque rotation du cadre. */
    var onSized: (width: Int, height: Int) -> Unit = { _, _ -> }

    /** Montre [bitmap]. [done] rend l'image précédente une fois qu'elle n'est plus utilisée. */
    fun show(bitmap: Bitmap, fadeMs: Long, done: (old: Bitmap?) -> Unit) {
        if (front == null || fadeMs == 0L) {
            val old = front
            front = bitmap
            invalidate()
            whenFrameIsDrawn { done(old) }
            return
        }
        incoming = bitmap
        paint.alpha = 0
        fade = ValueAnimator.ofInt(0, 255).apply {
            duration = fadeMs
            addUpdateListener {
                paint.alpha = it.animatedValue as Int
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    val old = front
                    front = incoming
                    incoming = null
                    fade = null
                    invalidate()
                    whenFrameIsDrawn { done(old) }
                }
            })
            start()
        }
    }

    /** Termine le fondu en cours tout de suite. */
    fun finishFade() {
        fade?.end()
    }

    /** Libère les images affichées. */
    fun release() {
        fade?.removeAllListeners()
        fade?.cancel()
        fade = null
        front?.recycle()
        incoming?.recycle()
        front = null
        incoming = null
        invalidate()
    }

    /** L'image précédente ne peut être réécrite qu'une fois l'affichage passé à la nouvelle. */
    private fun whenFrameIsDrawn(action: () -> Unit) = postOnAnimation { postOnAnimation(action) }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = onSized(w, h)

    override fun onDraw(canvas: Canvas) {
        front?.let { canvas.drawBitmap(it, 0f, 0f, null) }
        incoming?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
    }

    override fun hasOverlappingRendering() = false
}
