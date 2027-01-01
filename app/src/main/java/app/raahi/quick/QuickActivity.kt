package app.raahi.quick

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import app.raahi.MainActivity
import app.raahi.core.Live
import app.raahi.core.RideService
import app.raahi.core.Status
import app.raahi.dash.DashLink

/**
 * One tap from the home screen. It is a see-through activity because Android only lets an app
 * that is on screen join the dash's Wi-Fi or start reading location; it does its job and leaves.
 */
class QuickActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val located = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        when (intent.getStringExtra(DO)) {
            DASH -> {
                val p = getSharedPreferences("raahi", MODE_PRIVATE); val ssid = p.getString("dashSsid", "").orEmpty()
                if (ssid.isBlank() || !located) app("Set up the dash once in Raahi first, under Dash.")
                else {
                    if (!Live.active) RideService.send(this, RideService.START)
                    DashLink.start(this, ssid, p.getString("dashPass", DashLink.DEFAULT_PASS).orEmpty())
                    say("Connecting to the dash")
                }
            }
            SOS -> startActivity(Intent(this, MainActivity::class.java).putExtra("sos", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            RIDE -> if (!located) app("Allow location in Raahi first.") else {
                val s = Live.state.value.status
                RideService.send(this, when (s) { Status.IDLE -> RideService.START; Status.RIDING -> RideService.PAUSE; else -> RideService.RESUME })
                say(when (s) { Status.IDLE -> "Ride started"; Status.RIDING -> "Ride paused"; else -> "Riding again" })
            }
            else -> app(null)
        }
        finish()
    }

    private fun say(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()
    private fun app(why: String?) { why?.let(::say); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    companion object { const val DO = "do"; const val DASH = "dash"; const val RIDE = "ride"; const val SOS = "sos" }
}
