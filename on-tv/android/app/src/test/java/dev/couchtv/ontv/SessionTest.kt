package dev.couchtv.ontv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Who is on the couch, and the generation that goes up with every switch (Session.kt, contract C1). */
class SessionTest {
    private var saved: Pair<String?, Long> = "anna" to 4L
    private fun session() = Session({ saved }, { w, g -> saved = w to g })

    @Test fun startsFromWhatWasSaved() {
        val s = session().get()
        assertEquals("anna", s.who)
        assertEquals(4L, s.gen)
    }

    @Test fun everySwitchGoesUpByOne() {
        val s = session()
        assertEquals(5L, s.switchTo("ben").gen)
        assertEquals(6L, s.switchTo("anna").gen)
        // the same person again still counts: an answer started before it is dropped all the same
        assertEquals(7L, s.switchTo("anna").gen)
        assertEquals("anna" to 7L, saved)
    }

    @Test fun keepsGoingUpAcrossARestart() {
        session().switchTo("ben")
        val after = session()
        assertEquals("ben", after.get().who)
        assertEquals(6L, after.switchTo("anna").gen)
    }

    @Test fun nobodyIsNull() {
        val s = session()
        assertNull(s.switchTo("").who)
        assertNull(s.switchTo(null).who)
        assertEquals(6L, s.get().gen)
    }

    @Test fun aBadSavedNumberStartsAtNought() {
        saved = null to -9L
        assertEquals(1L, session().switchTo("anna").gen)
    }
}
