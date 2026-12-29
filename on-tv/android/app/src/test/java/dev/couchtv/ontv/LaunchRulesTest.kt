package dev.couchtv.ontv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchRulesTest {
    @Test fun moonfinStartsFreshSoItAsksWhoIsWatching() {
        assertTrue(LaunchRules.startsFresh(LaunchRules.MOONFIN, "dev.couchtv.ontv"))
        assertTrue(LaunchRules.startsFresh(LaunchRules.MOONFIN, null))
    }

    @Test fun moonfinOnScreenIsNotRestarted() =
        assertFalse(LaunchRules.startsFresh(LaunchRules.MOONFIN, LaunchRules.MOONFIN))

    @Test fun otherAppsCarryOnWhereTheyWere() =
        assertFalse(LaunchRules.startsFresh("com.netflix.ninja", "dev.couchtv.ontv"))

    @Test fun theFlagsAmStartGets() {
        assertEquals(0x10008000, LaunchRules.flags(true))
        assertEquals(0x10200000, LaunchRules.flags(false))
    }
}
