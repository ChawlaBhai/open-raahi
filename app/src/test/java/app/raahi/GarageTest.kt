package app.raahi

import app.raahi.core.Days
import app.raahi.core.DocReader
import app.raahi.core.Due
import app.raahi.core.GarageMath
import app.raahi.core.Reminders
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sample certificates below are invented. */
class RcReaderTest {
    @Test fun readsACardWithLabelsAndValues() {
        val r = DocReader.rc("""
            INDIAN UNION VEHICLE REGISTRATION CERTIFICATE
            Regn. Number: KA05 AB 1234
            Date of Regn.
            12-03-2024
            Regn. Validity: 11-03-2039
            Chassis Number: ME3XXXXXXXX000000
            Fuel: PETROL
            Maker's Name: ROYAL-ENFIELD (UNIT OF EICHER LTD)
            Model Name: HIMALAYAN 450
            Month-Year of Mfg.: 02/2024
            Cubic Cap.: 452.00
        """.trimIndent())
        assertEquals("KA05AB1234", r.plate); assertEquals("Royal Enfield", r.brand); assertEquals("Himalayan 450", r.model)
        assertEquals("Petrol", r.fuel); assertEquals(452, r.cc); assertEquals("02/2024", r.mfg)
        assertEquals(Days.endOf(2024, 2, 12), r.regDate); assertEquals(Days.endOf(2039, 2, 11), r.regValid)
    }
    @Test fun findsTheDatesWhenColumnsComeOutOfOrder() {
        val r = DocReader.rc("DL8SAB0001\nDate of Regn.\nRegn. Validity\nBAJAJ AUTO LTD\n05/01/2038\n06/01/2023")
        assertEquals(Days.endOf(2023, 0, 6), r.regDate); assertEquals(Days.endOf(2038, 0, 5), r.regValid); assertEquals("Bajaj", r.brand)
    }
    @Test fun aPhotoOfSomethingElseGivesNothing() { assertTrue(DocReader.rc("Masala chai 20\nBun maska 40\nTHANK YOU").isEmpty) }
    @Test fun platesAndBharatSeries() {
        assertEquals("22BH1234AA", DocReader.plate("Regn 22 BH 1234 AA")); assertEquals("", DocReader.plate("ORDER XY12 ZZ 9999 MB7ABCDE1234"))
    }
    @Test fun expiryIsTheLatestDateAndBadDatesAreSkipped() {
        val now = Days.endOf(2026, 11, 29)
        assertEquals(Days.endOf(2027, 2, 11), DocReader.expiry("Policy period From 12/03/2026 to Midnight of 11 March 2027", now))
        assertEquals(Days.endOf(2027, 5, 4), DocReader.expiry("Date 05-12-2026  Valid upto 04-Jun-2027", now))
        assertEquals(null, DocReader.expiry("31/02/2027 and no.12/34/5678", now))
    }
}

class DaysTest {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")
    @Test fun aPickedDateStaysThatDateInIndia() {
        val utcMidnight = 1_804_723_200_000L          // 11 March 2027, as the picker gives it
        val t = Days.fromPicker(utcMidnight, india)
        assertEquals(Days.endOf(2027, 2, 11, india), t); assertEquals(utcMidnight, Days.toPicker(t, india))
        assertEquals(t, Days.repair(utcMidnight + 86_399_000L, india)); assertEquals(t, Days.repair(t, india)); assertEquals(0L, Days.repair(0, india))
    }
}

class ReminderTest {
    private val now = Days.endOf(2026, 11, 29) - 50_000_000
    private fun due(days: Int) = Due("p", "Insurance", now + days * 86_400_000L + 1000)
    @Test fun oncePerStage() {
        assertTrue(Reminders.papers(listOf(due(45)), now, emptySet()).isEmpty())
        val first = Reminders.papers(listOf(due(20)), now, emptySet()).single()
        assertTrue(first.key.endsWith(":30"))
        assertTrue(Reminders.papers(listOf(due(20)), now, setOf(first.key)).isEmpty())
        assertTrue(Reminders.papers(listOf(due(7)), now, setOf(first.key)).single().key.endsWith(":7"))
        assertTrue(Reminders.papers(listOf(due(-5)), now, emptySet()).single().key.endsWith(":-1"))
        assertTrue(Reminders.papers(listOf(Due("x", "RC", 0)), now, emptySet()).isEmpty())
    }
    @Test fun bikeNamesStayUnique() {
        assertEquals("Kaali", GarageMath.uniqueName("Kaali", listOf("Bijli"))); assertEquals("Kaali 3", GarageMath.uniqueName("Kaali", listOf("kaali", "Kaali 2")))
    }
}
