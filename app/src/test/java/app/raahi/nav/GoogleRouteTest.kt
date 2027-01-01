package app.raahi.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The two addresses below are what Google Maps really shared (December 2026), tracking parameters removed. */
class GoogleRouteTest {
    @Test fun shareTextGivesLinkDistanceAndTime() {
        val s = GoogleRoute.read("Shared route\nFrom India Gate to Qutb Minar via Sri Aurobindo Marg.\n\n1 hr 3 min (39\u00a0km)\nFor the best route in current traffic visit https://maps.app.goo.gl/abc123?g_st=ac")
        assertEquals("https://maps.app.goo.gl/abc123?g_st=ac", s.url)
        assertEquals(39.0, s.km!!, 0.001)
        assertEquals(63, s.minutes)
    }

    @Test fun stopsPickedByName() {
        val p = GoogleRoute.points("https://www.google.com/maps/dir/India+Gate/Hauz+Khas/Qutb+Minar/data=!4m20!4m19!1m5!1m4!1s0x390ce2db961be393:0xf6c7ef5ee6dd10ae!8m2!3d28.6110886!4d77.2345184!1m5!1m4!1s0x390ce2127da1cf23:0xd89ebc21c669134d!8m2!3d28.5478897!4d77.2031247!1m5!1m4!1s0x390d1e0667819b4f:0x834995f160759db8!8m2!3d28.5244754!4d77.18552059999999!3e0?utm_source=mstt_0&g_st=ac")
        assertEquals(listOf("India Gate", "Hauz Khas", "Qutb Minar"), p.map { it.name })
        assertEquals(28.5478897, p[1].lat!!, 1e-7)
        assertEquals(77.18552059999999, p[2].lon!!, 1e-7)
    }

    @Test fun stopsGivenAsCoordinates() {
        val p = GoogleRoute.points("https://www.google.com/maps/dir/28.6315,77.2167/28.5562,77.1/28.4595,77.0266/data=!4m8!4m7!1m1!4e1!1m1!4e1!1m1!4e1!3e0?g_st=ac")
        assertEquals(3, p.size)
        assertEquals(77.1, p[1].lon!!, 1e-9)
    }

    @Test fun draggedPointKeepsItsPlaceInTheOrder() {
        val p = GoogleRoute.points("https://www.google.com/maps/dir/28.6,77.2/28.4,77.0/data=!4m10!4m9!1m5!3m4!1m2!1d77.15!2d28.55!3s0x1:0x2!1m1!4e1!3e0")
        assertEquals(3, p.size)
        assertEquals(true, p[1].via)
        assertEquals(28.55, p[1].lat!!, 1e-9)
    }

    @Test fun otherShapes() {
        val place = GoogleRoute.points("https://www.google.com/maps/place/Red+Fort/@28.65,77.23,17z/data=!3m1!4b1!4m6!3m5!1s0x1:0x2!8m2!3d28.6561592!4d77.2410203")
        assertEquals("Red Fort", place[0].name); assertEquals(28.6561592, place[0].lat!!, 1e-7)
        val old = GoogleRoute.points("https://maps.google.com/?saddr=My+Location&daddr=28.5,77.1+to:Qutub+Minar&dirflg=d")
        assertEquals(3, old.size); assertNull(old[0].lat); assertEquals("Qutub Minar", old[2].name)
        val pin = GoogleRoute.points("geo:28.55,77.10?z=15")
        assertEquals(28.55, pin[0].lat!!, 1e-9)
        assertEquals(0, GoogleRoute.points("https://example.com/").size)
    }
}
