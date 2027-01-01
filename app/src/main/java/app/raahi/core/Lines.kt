package app.raahi.core

/** Every line the app says. Dry, never preachy, never a lecture. */
object Lines {
    fun greeting(name: String, hour: Int): String {
        val n = name.ifBlank { "rider" }
        return when (hour) {
            in 4..6 -> "Up before the traffic, $n. Respect."
            in 7..10 -> "Morning, $n. Roads are still half asleep."
            in 11..15 -> "Helmet on, $n. Sun's out, visor down."
            in 16..18 -> "Golden hour, $n. The bike looks its best now."
            in 19..22 -> "Night ride, $n? High beam is not a personality."
            else -> "Late one, $n. The dogs own the road at this hour."
        }
    }

    val taglines = listOf(
        "Four wheels move the body. Two move the soul.",
        "The road doesn't ask your designation.",
        "Nobody ever took a photo of their commute by cab.",
        "Chai tastes better 80 km from home.",
        "Kilometres are the only currency that matters here.",
        "Sunday is not a day. It's a route.",
    )

    fun rank(km: Double): String = when {
        km < 50 -> "Fresh tyres"
        km < 300 -> "Weekend rider"
        km < 1000 -> "Chai stop regular"
        km < 3000 -> "Highway regular"
        km < 8000 -> "Saddle-sore veteran"
        km < 20000 -> "Iron butt"
        else -> "Raahi"
    }

    fun nextRank(km: Double): Pair<String, Double>? = listOf(
        50.0 to "Weekend rider", 300.0 to "Chai stop regular", 1000.0 to "Highway regular",
        3000.0 to "Saddle-sore veteran", 8000.0 to "Iron butt", 20000.0 to "Raahi",
    ).firstOrNull { km < it.first }?.let { it.second to it.first - km }

    /** Said once when the speed crosses a mark. Mocking, never ordering. */
    fun speed(kmh: Int): String? = when {
        kmh >= 140 -> listOf("$kmh. Your guardian angel just filed for overtime.", "$kmh. The ambulance does 90. Just saying.").random()
        kmh >= 120 -> listOf("$kmh. The speedo is not a leaderboard.", "$kmh. Nobody at the next signal is handing out trophies.").random()
        kmh >= 100 -> listOf("Triple digits. The view was nicer at 80.", "$kmh. Cows don't use indicators, remember.").random()
        else -> null
    }
    val speedMarks = listOf(100, 120, 140)

    val autoPaused = listOf("Standing still. Clock's on hold.", "Chai break detected.", "Signal, chai or photo? Paused either way.")
    val resumed = listOf("Rolling again.", "Back on it.", "And we're moving.")

    fun verdict(km: Double, maxKmh: Float, movingMin: Long): String = when {
        maxKmh >= 130 -> "Top speed ${maxKmh.toInt()}. Fast is fun. Home is better."
        km >= 500 -> "${km.toInt()} km in one go. Your back has filed a complaint."
        km >= 200 -> "${km.toInt()} km. That's a proper ride, not an errand."
        km >= 60 -> "${km.toInt()} km. A decent excuse to skip the gym."
        km >= 10 -> "${km.toInt()} km. Short, but the bike got its walk."
        movingMin < 3 -> "That was a test start, not a ride. Still counts."
        else -> "Every kilometre counts. Even the ones to the chai tapri."
    }

    fun breakLine(minutes: Long): String = listOf(
        "$minutes minutes without a stop. Your back votes for chai.",
        "$minutes minutes in the saddle. Even the engine would like a breather.",
        "$minutes minutes straight. Stretch, sip water, admire the bike. In that order.").random()

    val endHold = "Hold to put the kickstand down"
    val noGps = listOf("Looking for satellites. Step out from under the roof.", "GPS is still finding you. Give it a second.")
    val emptyGarage = "No rides yet. The bike is giving you that look."
    val emptyTrips = "No trips planned. Ladakh is not going to ride itself."
    val packPuns = listOf("Rain cover. It only rains when you forget it.", "Bungee cords. You will need one more than you packed.")

    val starterPack = listOf(
        "Documents" to listOf("RC, insurance, PUC", "Driving licence", "Some cash, UPI dies in the hills"),
        "Riding gear" to listOf("Helmet, clear and tinted visor", "Jacket, gloves, boots", "Rain gear"),
        "Bike" to listOf("Tyre pressure and chain lube", "Puncture kit and inflator", "Spare clutch and throttle cable", "Bungee cords"),
        "Carry" to listOf("Power bank and charging cable", "Water", "First aid kit"),
    )
}
