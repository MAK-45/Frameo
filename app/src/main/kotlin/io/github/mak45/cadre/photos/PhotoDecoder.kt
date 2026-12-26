package io.github.mak45.cadre.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.media.ExifInterface
import java.io.File
import java.io.IOException

/**
 * Décode une photo directement à la taille de l'écran.
 *
 * Le résultat est dessiné dans une image réutilisée d'une photo à l'autre : la mémoire occupée ne dépend ni de la
 * taille des photos ni de leur nombre. Seul le décodage intermédiaire est temporaire, et libéré aussitôt.
 */
object PhotoDecoder {
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Dessine [file] dans [target]. Renvoie faux si la photo est illisible. */
    fun decodeInto(file: File, fit: String, target: Bitmap): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || !isComplete(file)) return false

        val rotation = rotationOf(file)
        val sideways = rotation % 180 != 0
        val width = if (sideways) bounds.outHeight else bounds.outWidth
        val height = if (sideways) bounds.outWidth else bounds.outHeight
        val scale = PhotoFit.scale(fit, width, height, target.width, target.height)

        val options = BitmapFactory.Options().apply { inSampleSize = PhotoFit.sampleSize(scale) }
        val photo = try {
            BitmapFactory.decodeFile(file.path, options)
        } catch (_: OutOfMemoryError) {
            null // photo démesurée : on la saute plutôt que de planter
        } ?: return false

        val canvas = Canvas(target)
        if (PhotoFit.leavesGaps(scale, width, height, target.width, target.height)) {
            drawBackdrop(canvas, photo, rotation)
        }
        val matrix = Matrix()
        matrix.postTranslate(-photo.width / 2f, -photo.height / 2f)
        matrix.postRotate(rotation.toFloat())
        val decodedScale = scale * bounds.outWidth / photo.width
        matrix.postScale(decodedScale, decodedScale)
        matrix.postTranslate(target.width / 2f, target.height / 2f)
        canvas.drawBitmap(photo, matrix, smooth)
        photo.recycle()
        return true
    }

    private fun isComplete(file: File) = try {
        !JpegCheck.isTruncated(file)
    } catch (_: IOException) {
        false // la carte vient d'être retirée
    }

    /** Fond flou et sombre tiré de la photo, à la place de bandes noires : une miniature étirée suffit. */
    private fun drawBackdrop(canvas: Canvas, photo: Bitmap, rotation: Int) {
        val tiny = Bitmap.createBitmap(BACKDROP, BACKDROP, Bitmap.Config.ARGB_8888)
        Canvas(tiny).apply {
            rotate(rotation.toFloat(), BACKDROP / 2f, BACKDROP / 2f)
            // Passer par une taille intermédiaire évite les points parasites d'une réduction trop brutale.
            val medium = Bitmap.createScaledBitmap(photo, BACKDROP * 4, BACKDROP * 4, true)
            drawBitmap(medium, null, Rect(0, 0, BACKDROP, BACKDROP), smooth)
            if (medium !== photo) medium.recycle()
        }
        val soft = Bitmap.createScaledBitmap(blur(tiny), BACKDROP * 6, BACKDROP * 6, true)
        // Agrandi au-delà de l'écran pour garder les proportions d'un remplissage.
        val side = maxOf(canvas.width, canvas.height)
        val left = (canvas.width - side) / 2
        val top = (canvas.height - side) / 2
        canvas.drawBitmap(soft, null, Rect(left, top, left + side, top + side), smooth)
        canvas.drawColor(Color.argb(120, 0, 0, 0), PorterDuff.Mode.SRC_OVER)
        soft.recycle()
        tiny.recycle()
    }

    /** Flou par moyenne des voisins, sur une image minuscule : coût négligeable. */
    private fun blur(image: Bitmap): Bitmap {
        val size = image.width
        var pixels = IntArray(size * size)
        image.getPixels(pixels, 0, size, 0, 0, size, size)
        repeat(2) {
            val source = pixels
            pixels = IntArray(size * size) { i ->
                var red = 0
                var green = 0
                var blue = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val x = (i % size + dx).coerceIn(0, size - 1)
                    val y = (i / size + dy).coerceIn(0, size - 1)
                    val color = source[y * size + x]
                    red += Color.red(color)
                    green += Color.green(color)
                    blue += Color.blue(color)
                }
                Color.rgb(red / 9, green / 9, blue / 9)
            }
        }
        image.setPixels(pixels, 0, size, 0, 0, size, size)
        return image
    }

    /** Les téléphones enregistrent les portraits couchés, avec une étiquette disant de les tourner. */
    private fun rotationOf(file: File): Int = try {
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }
    } catch (_: Exception) {
        0 // étiquettes abîmées : d'anciens Android lèvent ici toutes sortes d'erreurs
    }

    private const val BACKDROP = 24
}
