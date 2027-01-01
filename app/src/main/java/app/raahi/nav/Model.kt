package app.raahi.nav

import app.raahi.core.Fix

data class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

/** Which way to go, kept small so a dash can draw its own arrow for each. */
enum class Turn { START, STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, UTURN, KEEP_LEFT, KEEP_RIGHT, EXIT_LEFT, EXIT_RIGHT, MERGE, ROUNDABOUT, FERRY, ARRIVE }

/** One instruction. `at` is metres from the start of the line, `seconds` the riding time until the next one. */
data class Step(val turn: Turn, val text: String, val street: String, val at: Double, val seconds: Double)

data class Route(
    val to: Place, val line: List<Fix>, val metres: Double, val seconds: Double,
    val steps: List<Step> = emptyList(),
    val stops: List<Place> = emptyList(),
    /** Metres along the line at which each stop is reached. */
    val stopAt: List<Double> = emptyList(),
    /** Who worked it out, shown to the rider. */
    val source: String = "",
)
