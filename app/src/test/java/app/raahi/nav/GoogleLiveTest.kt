package app.raahi.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The first two are what Google Maps really posted while navigating (December 2026). */
class GoogleLiveTest {
    @Test fun distanceRoadAndArrival() {
        val s = GoogleLive.parse("900 m", "Janpath Rd", "22 min · 14 km · 1:59 AM ETA")!!
        assertEquals("900 m", s.distance); assertEquals("Janpath Rd", s.road)
        assertEquals("22 min", s.minutes); assertEquals("14 km", s.left); assertEquals("1:59 AM", s.eta)
    }

    @Test fun beforeTheFirstTurnThereIsNoDistance() {
        val s = GoogleLive.parse("", "toward Baba Kharak Singh Rd", "23 min · 15 km · 1:59\u202fAM ETA")!!
        assertEquals("", s.distance); assertEquals("toward Baba Kharak Singh Rd", s.road)
    }

    @Test fun otherLayoutsAndOtherNotices() {
        val s = GoogleLive.parse("200 m - Turn left", "", "1 hr 5 min · 40 km · 18:20 ETA")!!
        assertEquals("200 m", s.distance); assertEquals("Turn left", s.road); assertEquals("18:20", s.eta)
        assertNull(GoogleLive.parse("Traffic near you", "Tap to see", ""))
    }
}
