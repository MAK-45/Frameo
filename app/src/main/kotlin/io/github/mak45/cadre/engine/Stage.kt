package io.github.mak45.cadre.engine

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import io.github.mak45.cadre.CadreApp
import io.github.mak45.cadre.clock.ClockView
import io.github.mak45.cadre.clock.Look
import io.github.mak45.cadre.clock.MinimalFace
import io.github.mak45.cadre.config.Config
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.Values
import io.github.mak45.cadre.scenes.ClockType
import io.github.mak45.cadre.system.ScreenPower
import io.github.mak45.cadre.ui.OverlayView
import io.github.mak45.cadre.ui.Panels
import io.github.mak45.cadre.ui.Ui
import org.json.JSONObject
import kotlin.math.abs

/**
 * Le chef d'orchestre : choisit l'écran à montrer, gère le défilement, l'extinction et les touches.
 *
 * Toute décision passe par [refresh], qui recalcule l'état voulu à partir des réglages et de l'heure, et n'agit que
 * s'il a changé. On peut donc l'appeler à tout moment, sans précaution.
 */
class Stage(private val activity: Activity, private val app: CadreApp) : FrameLayout(activity) {
    /** Ce qui doit être à l'écran. Deux états égaux n'entraînent aucun changement. */
    private data class Wanted(val screen: Screen?, val message: String?, val mode: ScreenMode, val zone: String)

    private val playlist = Playlist { it.type.missing(app, it) == null }
    private val sceneLayer = FrameLayout(activity)
    private val overlay = OverlayView(activity, app)
    private val curtain = View(activity).apply { setBackgroundColor(Color.BLACK) }
    val panels = Panels(activity, app, this)

    private var scene: Scene? = null
    private var nightClock: ClockView? = null

    @Volatile // lu aussi par la télécommande
    private var shown: Wanted? = null
    private var started = false
    private var room = 0

    // Ces heures suivent SystemClock.elapsedRealtime(), qui ne saute jamais.
    private var rotateAt = 0L
    private var touchedAt = 0L
    private var commandedAt = 0L

    /** Fin de l'écran de passage, tant que personne ne s'est manifesté depuis. */
    private var darkSince: Long? = null

    /** Dernier écran épinglé dont on a tenu compte. */
    private var chosen = app.store.current.pinned
    private val refresher = Runnable { refresh() }
    private val configChanged = Runnable {
        panels.rebuild()
        refresh()
    }
    private val onConfig: (Config) -> Unit = { app.main.post(configChanged) }
    private val onData: () -> Unit = ::refresh
    private val onUpdate: () -> Unit = { panels.onUpdate() }

    @Volatile
    var paused = false
        private set

    init {
        setBackgroundColor(Color.BLACK)
        listOf(sceneLayer, overlay, curtain, panels).forEach { addView(it, LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        overlay.stop()
    }

    /** L'écran s'allume, ou on revient d'une autre appli. */
    fun start() {
        started = true
        activity.registerReceiver(clockChanged, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        app.store.addListener(onConfig)
        app.photos.addListener(onData)
        app.weather.addListener(onData)
        app.updater.addListener(onUpdate)
        stayAwake() // allumé avec le bouton du cadre pendant la nuit : on montre quelque chose un moment
    }

    /** L'écran s'éteint, ou une autre appli passe devant : on libère tout. */
    fun stop() {
        started = false
        activity.unregisterReceiver(clockChanged)
        app.store.removeListener(onConfig)
        app.photos.removeListener(onData)
        app.weather.removeListener(onData)
        app.updater.removeListener(onUpdate)
        app.main.removeCallbacks(configChanged)
        app.main.removeCallbacks(refresher)
        panels.close()
        curtain.animate().cancel()
        curtain.alpha = 1f
        clearScene()
        shown = null
    }

    fun refresh() {
        if (!started) return
        val time = SystemClock.elapsedRealtime()
        if (app.store.current.pinned != chosen) touch(time) // choisi ici ou depuis le téléphone : quelqu'un est là
        if (!panels.isOpen) leavePassingScreen(time)
        val config = app.store.current
        chosen = config.pinned
        val now = System.currentTimeMillis()
        val policy = SleepPolicy(config, app.zone)
        val mode = if (panels.isOpen) ScreenMode.DAY else policy.modeAt(now, time - touchedAt, darkSince?.let { time - it })
        applyDisplay(config, mode)
        overlay.alpha = if (panels.isOpen) 0f else 1f // sinon l'heure se devine derrière le menu

        val wanted = when {
            mode != ScreenMode.DAY -> Wanted(null, null, mode, app.zone.id)
            app.safeMode -> Wanted(SAFE_SCREEN, null, mode, app.zone.id)
            else -> wantedFor(chooseScreen(config))
        }
        if (wanted != shown) replace(wanted) else if (scene?.showsOverlay == true) overlay.start()
        scheduleRefresh(config, now, time, policy)
    }

    /** L'écran de passage a fini son temps : place au noir, et l'affichage habituel attend derrière. */
    private fun leavePassingScreen(time: Long) {
        val config = app.store.current
        if (!SleepPolicy(config, app.zone).isStayOver(time - touchedAt)) return
        darkSince = time
        app.store.update(JSONObject().put("pinned", playlist.home(config)))
    }

    private fun touch(time: Long) {
        touchedAt = time
        darkSince = null
    }

    /** Passe à la photo, à l'écran ou au style suivant (1) ou précédent (-1). */
    fun next(direction: Int) {
        if (scene?.step(direction) == true || app.safeMode) return
        val config = app.store.current
        if (config.pinned.isNotEmpty()) return browse(config, direction)
        val target = playlist.step(config, shown?.screen?.id, direction) ?: return
        replace(wantedFor(target))
        refresh()
    }

    /** Un écran choisi dans le menu ne défile pas : glisser du doigt change son style, s'il en propose plusieurs. */
    private fun browse(config: Config, direction: Int) {
        val screen = config.screen(config.pinned) ?: return
        val gallery = screen.kind.gallery ?: return
        val style = gallery.neighbor(screen.values.text(gallery.key), direction)
        app.store.update { it.change(screen.id, gallery.key, style.value) }
    }

    private fun wantedFor(screen: Screen?) = Wanted(screen, problemOf(screen), ScreenMode.DAY, app.zone.id)

    fun setPaused(paused: Boolean) {
        this.paused = paused
        scene?.setPaused(paused)
        restartRotation()
        refresh()
    }

    /** Quelqu'un est là : l'écran se rallume, ou le reste, même la nuit. */
    fun stayAwake() {
        touch(SystemClock.elapsedRealtime())
        refresh()
    }

    /** On commande depuis le téléphone : le menu ne doit pas cacher le résultat. */
    fun onCommand() {
        commandedAt = SystemClock.elapsedRealtime()
        panels.close()
    }

    /** Vrai si l'appli peut redémarrer sans que personne ne s'en aperçoive, ni ici ni sur le téléphone. */
    val canRestart: Boolean
        get() = !panels.isOpen &&
            SleepPolicy(app.store.current, app.zone).canRestart(shownMode, SystemClock.elapsedRealtime() - maxOf(touchedAt, commandedAt))

    /** Remonte l'écran en cours pour que son milieu, l'heure par exemple, reste visible au-dessus d'un menu haut de [height]. */
    fun makeRoom(height: Int) {
        if (height == room) return
        room = height
        sceneLayer.animate().translationY(-height / 2f).setDuration(FADE_OUT_MS)
    }

    fun previewBrightness(percent: Int) = ScreenPower.apply(activity, keepOn = true, brightness = percent / 100f)

    /** Résumé pour la télécommande. */
    val shownScreen: String get() = shown?.screen?.id.orEmpty()
    val shownMode: ScreenMode get() = shown?.mode ?: ScreenMode.NIGHT_OFF
    val surface get() = scene?.surface

    private fun chooseScreen(config: Config): Screen? {
        val currentId = shown?.screen?.id
        val due = !paused && !panels.isOpen && SystemClock.elapsedRealtime() >= rotateAt
        return if (due && currentId != null && playlist.rotates(config)) {
            playlist.step(config, currentId, 1)
        } else {
            playlist.choose(config, currentId)
        }
    }

    private fun problemOf(screen: Screen?): String? =
        if (screen == null) "Aucun écran. Touche ici pour en ajouter un." else screen.type.missing(app, screen)

    /** Rideau noir, on détruit l'ancienne scène, puis on crée la nouvelle : jamais deux en mémoire. */
    private fun replace(wanted: Wanted) {
        shown = wanted
        restartRotation()
        curtain.animate().cancel()
        curtain.visibility = VISIBLE
        val fadeOut = if (scene == null && nightClock == null) 0L else FADE_OUT_MS
        curtain.animate().alpha(1f).setDuration(fadeOut).withEndAction {
            clearScene()
            build(wanted)
            curtain.animate().alpha(0f).setDuration(FADE_IN_MS).withEndAction { curtain.visibility = GONE }
        }
    }

    private fun build(wanted: Wanted) {
        val screen = wanted.screen
        when {
            wanted.mode == ScreenMode.BLACK || wanted.mode == ScreenMode.NIGHT_OFF -> return
            wanted.mode == ScreenMode.NIGHT_CLOCK -> {
                val face = MinimalFace(Look(NIGHT_COLOR, seconds = false, date = false))
                nightClock = ClockView(activity, app.zone, everySecond = false, face).also {
                    it.alpha = 0.35f
                    sceneLayer.addView(it, MATCH_PARENT, MATCH_PARENT)
                    it.start()
                }
            }
            wanted.message != null || screen == null -> sceneLayer.addView(Ui.message(activity, wanted.message.orEmpty()))
            else -> {
                val created = screen.type.create(activity, app, screen)
                scene = created
                sceneLayer.addView(created.view, MATCH_PARENT, MATCH_PARENT)
                created.start()
                created.setPaused(paused)
                if (created.showsOverlay) overlay.start()
            }
        }
    }

    private fun clearScene() {
        overlay.stop()
        scene?.stop()
        scene = null
        nightClock?.stop()
        nightClock = null
        sceneLayer.removeAllViews()
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private fun applyDisplay(config: Config, mode: ScreenMode) {
        val display = config["display"]
        ScreenPower.apply(
            activity,
            keepOn = mode != ScreenMode.NIGHT_OFF,
            brightness = if (mode == ScreenMode.DAY) display.int("brightness") / 100f else 0f,
        )
        val orientation = when (display.text("orientation")) {
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
        if (activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
    }

    private fun restartRotation() {
        val seconds = shown?.screen?.seconds ?: 0
        rotateAt = SystemClock.elapsedRealtime() + seconds * 1000L
    }

    /** Un seul minuteur : on se réveille au prochain événement utile, pas toutes les secondes. */
    private fun scheduleRefresh(config: Config, now: Long, time: Long, policy: SleepPolicy) {
        app.main.removeCallbacks(refresher)
        val canRotate = shown?.screen != null && !paused && !panels.isOpen && !app.safeMode && playlist.rotates(config)
        val delays = listOfNotNull((rotateAt - time).takeIf { canRotate }, policy.nextChange(now, time - touchedAt))
        delays.minOrNull()?.let { app.main.postDelayed(refresher, it.coerceAtLeast(MIN_DELAY_MS)) }
        policy.endOfNight(now)?.let { ScreenPower.wakeAt(activity, it) }
    }

    /** L'heure saute de plusieurs années quand le cadre la récupère sur Internet après une coupure de courant. */
    private val clockChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            shown = null
            refresh()
        }
    }

    private var touchFromEdge = false
    private var wakingTouch = false
    private var wokenAt = 0L

    private val gestures = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent) = true

        override fun onSingleTapUp(event: MotionEvent): Boolean {
            panels.openMenu()
            return true
        }

        override fun onFling(start: MotionEvent?, end: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            val dx = end.x - (start?.x ?: end.x)
            when {
                scene?.interactive == true -> panels.openMenu()
                abs(velocityX) > abs(velocityY) && abs(dx) > Ui.dp(activity, 60) -> next(if (dx < 0) 1 else -1)
            }
            return true
        }
    })

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            // Écran noir : le doigt qui rallume ne fait que ça, même s'il insiste. Pas de menu ouvert par accident.
            val time = SystemClock.elapsedRealtime()
            if (shownMode != ScreenMode.DAY) wokenAt = time
            wakingTouch = time - wokenAt < WAKING_MS
            val edge = Ui.dp(activity, 28)
            touchFromEdge = event.x < edge || event.x > width - edge || event.y < edge || event.y > height - edge
        }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP) stayAwake()
        return wakingTouch || super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        !panels.isOpen && (scene?.interactive != true || touchFromEdge)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = gestures.onTouchEvent(event)

    private companion object {
        /** Le temps qu'une photo apparaisse : on retape volontiers sur un écran encore noir. */
        const val WAKING_MS = 1_500L
        const val FADE_OUT_MS = 220L
        const val FADE_IN_MS = 380L
        const val MIN_DELAY_MS = 50L
        val NIGHT_COLOR = Color.rgb(0xFF, 0x7A, 0x5C)
        val SAFE_SCREEN = Screen("sans-echec", ClockType, Values(ClockType.allFields, null))
    }
}
