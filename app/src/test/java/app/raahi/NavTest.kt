package app.raahi

import app.raahi.core.Fix
import app.raahi.nav.Geo
import app.raahi.nav.Gpx
import app.raahi.nav.Guide
import app.raahi.nav.Place
import app.raahi.nav.PoiKind
import app.raahi.nav.Pois
import app.raahi.nav.Route
import app.raahi.nav.Routing
import app.raahi.nav.Saved
import app.raahi.nav.Search
import app.raahi.nav.Sim
import app.raahi.nav.Step
import app.raahi.nav.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/** Made-up geometry, used only here: a kilometre north, then a kilometre east. */
class NavTest {
    private val lat0 = 28.6; private val lon0 = 77.2
    private fun p(north: Double, east: Double) = Fix(0, lat0 + north / 111_195.0, lon0 + east / (111_195.0 * cos(Math.toRadians(lat0))), 0f, 0f, 0.0)
    private val line = (0..10).map { p(it * 100.0, 0.0) } + (1..10).map { p(1000.0, it * 100.0) }
    private val to = Place("Cafe", "", line.last().lat, line.last().lon)
    private val route = Route(to, line, 2000.0, 240.0, listOf(
        Step(Turn.START, "Head north.", "", 0.0, 120.0), Step(Turn.RIGHT, "Turn right onto East Road.", "East Road", 1000.0, 120.0), Step(Turn.ARRIVE, "Arrive at Cafe.", "", 2000.0, 0.0)))

    private fun fix(north: Double, east: Double, mps: Float = 10f) = p(north, east).copy(speed = mps, acc = 8f)

    @Test fun distancesAndProjection() {
        assertEquals(2000.0, Geo.cumulative(line).last(), 2.0)
        val (d, t) = Geo.project(p(50.0, 30.0).lat, p(50.0, 30.0).lon, line[0], line[1])
        assertEquals(30.0, d, 0.5); assertEquals(0.5, t, 0.01)
        assertEquals(90.0, Geo.bearing(line[10].lat, line[10].lon, line[11].lat, line[11].lon), 0.5)
        assertEquals(3, Geo.simplify(line, 20.0).size)
    }

    @Test fun progressAndRemaining() {
        val g = Guide(route)
        val s = g.update(fix(400.0, 6.0), 0.0)
        assertEquals(400.0, s.along, 3.0); assertEquals(1600.0, s.remainingM, 4.0)
        assertEquals(Turn.RIGHT, s.next!!.turn); assertEquals(600.0, s.toNextM, 3.0)
        assertEquals(192.0, s.remainingS, 2.0)          // 60 % of the first leg plus the second
        assertFalse(s.offRoute)
    }

    @Test fun aSimulatedRideHearsEachTurnOnceAndArrives() {
        val g = Guide(route); val sim = Sim(route, 36f)
        val said = ArrayList<String>(); var arrivedAt = -1; var turnedAt = -1
        for (i in 0 until 260) {
            val (f, b) = sim.next(1.0); val s = g.update(f, b)
            assertFalse(s.offRoute)
            s.say?.let { said.add(it) }
            if (s.next?.turn == Turn.ARRIVE && turnedAt < 0) turnedAt = s.along.toInt()
            if (s.arrived) { arrivedAt = i; break }
        }
        assertTrue(arrivedAt > 0)
        assertEquals(said.toString(), 1, said.count { it.startsWith("In ") && it.contains("turn right") })
        assertEquals(said.toString(), 1, said.count { it == "Turn right onto East Road." })
        assertEquals("You have arrived at Cafe.", said.last())
        assertTrue(turnedAt in 990..1020)
    }

    @Test fun noisyFixesDoNotCountAsLeaving() {
        val g = Guide(route)
        g.update(fix(100.0, 0.0), 0.0)
        assertFalse(g.update(fix(110.0, 90.0), 0.0).offRoute)           // one wild reading
        assertFalse(g.update(fix(120.0, 4.0), 0.0).offRoute)
        repeat(8) { assertFalse(g.update(fix(130.0, 300.0).copy(acc = 200f), 0.0).offRoute) }   // too vague to believe
        repeat(8) { assertFalse(g.update(fix(130.0, 30.0), 0.0).offRoute) }                     // the other side of a wide road
    }

    @Test fun leavingAndRejoining() {
        val g = Guide(route)
        g.update(fix(300.0, 0.0), 0.0)
        var s = g.update(fix(320.0, 80.0), 90.0)
        repeat(4) { s = g.update(fix(320.0, 90.0 + it * 10), 90.0) }
        assertTrue(s.offRoute); assertNull(s.say)
        assertEquals(300.0, s.along, 5.0)                                // progress is held, not invented
        s = g.update(fix(1003.0, 500.0), 90.0)                           // cut across and rejoined the second road
        assertFalse(s.offRoute); assertEquals(1500.0, s.along, 5.0)
    }

    @Test fun ridingTheWrongWayIsOffRoute() {
        val g = Guide(route)
        g.update(fix(500.0, 0.0), 0.0)
        var s = g.update(fix(490.0, 0.0), 180.0)
        repeat(4) { s = g.update(fix(480.0 - it * 10, 0.0), 180.0) }
        assertTrue(s.offRoute)
    }

    @Test fun anOutAndBackRoadIsNotFinishedAtTheStart() {
        val there = (0..10).map { p(it * 100.0, 0.0) }
        val r = Route(to.copy(lat = there[0].lat, lon = there[0].lon), there + there.reversed().drop(1), 2000.0, 200.0)
        val g = Guide(r)
        val first = g.update(fix(5.0, 0.0), 0.0)
        assertFalse(first.arrived); assertTrue(first.along < 50)
        var s = first
        for (m in 1..100) s = g.update(fix(m * 10.0, 0.0), 0.0)
        for (m in 1..50) s = g.update(fix(1000.0 - m * 10.0, 0.0), 180.0)
        assertEquals(1500.0, s.along, 15.0); assertFalse(s.offRoute)
    }

    @Test fun stopsArePassedInOrder() {
        val r = route.copy(stops = listOf(Place("Pump", "", p(1000.0, 0.0).lat, lon0)), stopAt = listOf(1000.0))
        val g = Guide(r); val sim = Sim(r, 36f); val said = ArrayList<String>(); var done = 0
        for (i in 0 until 130) { val (f, b) = sim.next(1.0); val s = g.update(f, b); s.say?.let { said.add(it) }; done = s.stopsDone }
        assertEquals(1, done); assertTrue(said.any { it == "You have reached Pump." })
    }

    @Test fun spokenDistances() {
        assertEquals("50 metres", Guide.spoken(20.0)); assertEquals("350 metres", Guide.spoken(340.0))
        assertEquals("1 kilometre", Guide.spoken(980.0)); assertEquals("2.5 kilometres", Guide.spoken(2400.0)); assertEquals("12 kilometres", Guide.spoken(12_200.0))
    }

    @Test fun readsValhallaWithAStop() {
        fun encode(pts: List<Pair<Double, Double>>): String {
            val out = StringBuilder(); var la = 0L; var lo = 0L
            fun put(v: Long) { var x = if (v < 0) (v shl 1).inv() else v shl 1; while (x >= 0x20) { out.append(((0x20L or (x and 0x1f)) + 63).toInt().toChar()); x = x shr 5 }; out.append((x + 63).toInt().toChar()) }
            pts.forEach { val a = Math.round(it.first * 1e6); val o = Math.round(it.second * 1e6); put(a - la); put(o - lo); la = a; lo = o }
            return out.toString()
        }
        val a = encode(listOf(28.6 to 77.2, 28.61 to 77.2)); val b = encode(listOf(28.61 to 77.2, 28.61 to 77.21))
        val body = """{"trip":{"summary":{"length":2.09,"time":200},"legs":[
          {"shape":${org.json.JSONObject.quote(a)},"maneuvers":[{"type":1,"instruction":"Drive north.","begin_shape_index":0,"time":100},{"type":4,"instruction":"x","begin_shape_index":1,"time":0}]},
          {"shape":${org.json.JSONObject.quote(b)},"maneuvers":[{"type":1,"instruction":"Drive east.","begin_shape_index":0,"time":0},{"type":26,"instruction":"Enter.","roundabout_exit_count":2,"begin_shape_index":0,"time":60},{"type":8,"instruction":"Continue.","begin_shape_index":0,"time":40},{"type":4,"instruction":"x","begin_shape_index":1,"time":0}]}]}}"""
        val r = Routing.parseValhalla(body, listOf(Place("Pump", "", 28.61, 77.2)), to).single()
        assertEquals(3, r.line.size); assertEquals(2090.0, r.metres, 0.1)
        assertEquals(listOf(Turn.START, Turn.ARRIVE, Turn.ROUNDABOUT, Turn.ARRIVE), r.steps.map { it.turn })
        assertEquals("Head north.", r.steps[0].text); assertEquals("At the roundabout, take the 2nd exit.", r.steps[2].text)
        assertEquals(100.0, r.steps[2].seconds, 0.0)
        assertEquals(1112.0, r.stopAt.single(), 3.0)
    }

    @Test fun readsOsrm() {
        val body = """{"routes":[{"distance":1200.0,"duration":180.0,"geometry":{"coordinates":[[77.20,28.60],[77.20,28.605],[77.205,28.605]]},
          "legs":[{"distance":1044,"steps":[{"distance":556,"duration":80,"name":"A","maneuver":{"type":"depart"}},{"distance":488,"duration":100,"name":"B","maneuver":{"type":"turn","modifier":"right"}},{"distance":0,"duration":0,"name":"B","maneuver":{"type":"arrive"}}]}]}]}"""
        val r = Routing.parseOsrm(body, emptyList(), to).single()
        assertEquals("Turn right onto B.", r.steps[1].text); assertEquals(556.0, r.steps[1].at, 3.0); assertEquals(1200.0, r.metres, 0.0)
        assertTrue(Routing.parseOsrm("""{"code":"NoRoute","routes":[]}""", emptyList(), to).isEmpty())
    }

    @Test fun motorcycleRequest() {
        val b = Routing.valhallaBody(28.6, 77.2, 90.0, emptyList(), to, true)
        assertEquals("motorcycle", b.getString("costing")); assertEquals(2, b.getInt("alternates"))
        assertEquals(90, b.getJSONArray("locations").getJSONObject(0).getInt("heading"))
        assertFalse(Routing.valhallaBody(28.6, 77.2, null, listOf(to), to, false).has("alternates"))
    }

    @Test fun placesAndSaved() {
        val n = Search.parseNominatim("""[{"name":"India Gate","display_name":"India Gate, Rajpath, New Delhi, India","lat":"28.6129","lon":"77.2295"}]""").single()
        assertEquals("India Gate", n.name); assertEquals("Rajpath, New Delhi, India", n.detail)
        assertEquals(28.61, Search.coordinates(" 28.61, 77.22 ")!!.lat, 1e-9); assertNull(Search.coordinates("MG Road 5, 2"))
        val list = Saved.front(listOf(n, to), n.copy(name = "Again"), 5)
        assertEquals(listOf("Again", "Cafe"), list.map { it.name })
        assertEquals(list, Saved.decode(Saved.encode(list)))
    }

    @Test fun poisAreOrderedAlongTheRoute() {
        val far = p(1000.0, 500.0); val near = p(300.0, 40.0)
        val body = """{"elements":[{"type":"node","lat":${far.lat},"lon":${far.lon},"tags":{"brand":"B"}},{"type":"way","center":{"lat":${near.lat},"lon":${near.lon}},"tags":{}}]}"""
        val list = Pois.parse(body, PoiKind.FUEL, line, 0.0)
        assertEquals(listOf("Fuel pump", "B"), list.map { it.place.name })
        assertEquals(300.0, list[0].along, 4.0); assertEquals(40.0, list[0].off, 2.0); assertEquals(1500.0, list[1].along, 6.0)
        assertEquals(listOf("B"), Pois.parse(body, PoiKind.FUEL, line, 800.0).map { it.place.name })
        assertTrue(Pois.query(PoiKind.FUEL, Pois.corridor(line, 0.0)).contains("around:400,28.6"))
    }

    @Test fun gpxRoundTripAndRubbish() {
        val r = Gpx.read(Gpx.write(route.copy(to = to.copy(name = "Tea & <Toast>"))).byteInputStream())
        assertNotNull(r); assertEquals(line.size, r!!.line.size); assertEquals("Tea & <Toast>", r.to.name)
        assertTrue(r.steps.isEmpty()); assertEquals(0.0, r.seconds, 0.0)
        assertNull(Gpx.read("not a file".byteInputStream()))
        assertNull(Gpx.read("""<!DOCTYPE x [<!ENTITY e "y">]><gpx/>""".byteInputStream()))
    }
}
