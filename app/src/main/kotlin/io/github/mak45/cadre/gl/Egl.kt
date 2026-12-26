package io.github.mak45.cadre.gl

import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLSurface
import android.view.Surface

/** Relie OpenGL ES à une surface de l'écran. Créé, utilisé et libéré sur le même thread. */
class Egl {
    private val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: android.opengl.EGLContext
    private var window: EGLSurface = EGL_NO_SURFACE

    init {
        val version = IntArray(2)
        if (!eglInitialize(display, version, 0, version, 1)) throw GlError("OpenGL ne démarre pas")
        // Bords lissés si possible : sur ces puces, qui dessinent par petits carreaux, cela ne coûte presque rien.
        config = chooseConfig(samples = 4) ?: chooseConfig(samples = 0) ?: throw GlError("Aucun mode graphique ne convient")
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0)
        if (context == EGL_NO_CONTEXT) fail("eglCreateContext")
    }

    /** À rappeler quand la surface change, même seulement de taille. */
    fun attach(surface: Surface) {
        detach()
        window = eglCreateWindowSurface(display, config, surface, intArrayOf(EGL_NONE), 0)
        if (window == EGL_NO_SURFACE || !eglMakeCurrent(display, window, window, context)) fail("eglMakeCurrent")
    }

    /** Montre l'image dessinée. */
    fun show() {
        if (!eglSwapBuffers(display, window)) fail("eglSwapBuffers")
    }

    fun release() {
        detach()
        eglDestroyContext(display, context)
        eglReleaseThread()
        eglTerminate(display) // Android compte les utilisateurs : le reste de l'appli n'est pas touché
    }

    private fun detach() {
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        if (window != EGL_NO_SURFACE) eglDestroySurface(display, window)
        window = EGL_NO_SURFACE
    }

    private fun chooseConfig(samples: Int): EGLConfig? {
        val wanted = intArrayOf(
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8, EGL_DEPTH_SIZE, 16, EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL_SAMPLES, samples, EGL_NONE,
        )
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        return if (eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) found[0] else null
    }

    private fun fail(step: String): Nothing = throw GlError("$step a échoué (${Integer.toHexString(eglGetError())})")
}
