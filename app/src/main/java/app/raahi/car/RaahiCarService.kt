package app.raahi.car

import app.raahi.BuildConfig
import android.content.Intent
import android.graphics.Rect
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import app.raahi.convoy.Convoy
import app.raahi.core.Diag
import app.raahi.core.Live
import app.raahi.core.RideService
import app.raahi.core.Status
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Raahi as an app inside Android Auto, built on the official Car App Library. Android Auto lists it only when
 * it was installed from Google Play; while developing, try it with Google's Desktop Head Unit.
 */
class RaahiCarService : CarAppService() {
    /** A debug build talks to any host, for testing. A release build only to the hosts Google lists. */
    override fun createHostValidator(): HostValidator = if (BuildConfig.DEBUG) HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        else HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()
    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = BoardScreen(carContext)
    }
}

class BoardScreen(ctx: CarContext) : Screen(ctx), SurfaceCallback {
    private val board = CarBoard(ctx)
    private var surface: SurfaceContainer? = null
    private var area: Rect? = null
    private var view = CarBoard.TRIP
    private var job: Job? = null
    private var shown = ""

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                Diag.log(carContext, "car app opened")
                carContext.getCarService(AppManager::class.java).setSurfaceCallback(this@BoardScreen)
            }
            override fun onStart(owner: LifecycleOwner) {
                job = owner.lifecycleScope.launch {
                    while (true) {
                        paint()
                        val now = "${Live.state.value.status} ${Convoy.on.value} ${Convoy.muted.value}"
                        if (now != shown) { shown = now; invalidate() }       // buttons only change when their words do
                        delay(1000)
                    }
                }
            }
            override fun onStop(owner: LifecycleOwner) { job?.cancel() }
        })
    }

    override fun onSurfaceAvailable(c: SurfaceContainer) { surface = c; Diag.log(carContext, "car screen ${c.width}x${c.height} @${c.dpi}"); paint() }
    override fun onSurfaceDestroyed(c: SurfaceContainer) { surface = null }
    override fun onVisibleAreaChanged(r: Rect) { area = r; paint() }

    private fun paint() {
        val s = surface?.surface?.takeIf { it.isValid } ?: return
        runCatching {
            val cv = s.lockCanvas(null)
            try { board.draw(cv, area?.takeIf { !it.isEmpty } ?: Rect(0, 0, cv.width, cv.height), view) { paint() } } finally { s.unlockCanvasAndPost(cv) }
        }.onFailure { Diag.log(carContext, "car draw failed: ${it.message}") }
    }

    private fun send(action: String) {
        runCatching { RideService.send(carContext, action) }
            .onFailure { Diag.log(carContext, "car ride action failed: ${it.message}"); CarToast.makeText(carContext, "Start the ride on the phone first", CarToast.LENGTH_LONG).show() }
    }

    private fun button(t: String, run: () -> Unit) = Action.Builder().setTitle(t).setOnClickListener { run(); paint(); invalidate() }.build()

    override fun onGetTemplate(): Template {
        val status = Live.state.value.status
        val strip = ActionStrip.Builder()
        val next = (view + 1) % CarBoard.NAMES.size
        strip.addAction(button(CarBoard.NAMES[next]) { view = next })
        strip.addAction(when (status) {
            Status.IDLE -> button("Start") { send(RideService.START) }
            Status.RIDING -> button("Pause") { send(RideService.PAUSE) }
            else -> button("Resume") { send(RideService.RESUME) }
        })
        if (status != Status.IDLE) strip.addAction(button("End") { send(RideService.STOP) })
        if (Convoy.on.value) strip.addAction(button(if (Convoy.muted.value) "Unmute" else "Mute") { Convoy.muted.value = !Convoy.muted.value })
        return NavigationTemplate.Builder().setActionStrip(strip.build()).build()
    }
}
