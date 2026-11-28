package dev.couchtv.ontv

import org.junit.Assert.assertEquals
import org.junit.Test

/** Keep watching's rules for Android's Watch Next rows on the on-TV app (#122). */
class KeepMergeTest {
    private val self = "dev.couchtv.ontv"
    private fun wn(show: String, pkg: String, t: Long) = KeepMerge.Card(show, pkg, t, true, "wn $show $t")
    private fun mine(show: String, pkg: String, t: Long) = KeepMerge.Card(show, pkg, t, false, "history $show $t")

    @Test fun watchNextIsNewestFirstWithoutThisAppOrSkippedApps() {
        val rows = listOf(wn("ozark", "com.netflix.ninja", 1), wn("8 mile", "com.nuvio.tv", 3),
            wn("ours", self, 9), wn("a video", "com.amazon.firetv.youtube", 5))
        val out = KeepMerge.watchNext(rows, self, setOf("com.amazon.firetv.youtube"), 5)
        assertEquals(listOf("8 mile", "ozark"), out.map { it.show })
    }

    @Test fun watchNextKeepsAtMostPerAppFromOneApp() {
        val rows = (1..8).map { wn("show $it", "com.nuvio.tv", it.toLong()) } + wn("ozark", "com.netflix.ninja", 0)
        val out = KeepMerge.watchNext(rows, self, emptySet(), 3)
        assertEquals(listOf("show 8", "show 7", "show 6", "ozark"), out.map { it.show })
    }

    @Test fun watchNextPerAppStaysBetweenOneAndTwenty() {
        val rows = (1..30).map { wn("show $it", "com.nuvio.tv", it.toLong()) }
        assertEquals(1, KeepMerge.watchNext(rows, self, emptySet(), 0).size)
        assertEquals(20, KeepMerge.watchNext(rows, self, emptySet(), 99).size)
    }

    @Test fun anAppsTwoRowsForOneShowMakeOneCard() {
        val rows = listOf(wn("slow horses", "com.nuvio.tv", 5), wn("slow horses", "com.nuvio.tv", 2))
        assertEquals(listOf(5L), KeepMerge.watchNext(rows, self, emptySet(), 5).map { it.whenMs })
    }

    @Test fun theAppsNewerRowWinsOverOlderHistory() {
        // couch-tv saw S1E10 at 100, Netflix moved on to S2E3 at 200 (f1fd148, the Ozark case)
        val out = KeepMerge.merge(listOf(mine("ozark", "com.netflix.ninja", 100)), listOf(wn("ozark", "com.netflix.ninja", 200)), 10)
        assertEquals(listOf("wn ozark 200"), out.map { it.item })
    }

    @Test fun newerHistoryWinsOverAnOlderRow() {
        val out = KeepMerge.merge(listOf(mine("ozark", "com.netflix.ninja", 300)), listOf(wn("ozark", "com.netflix.ninja", 200)), 10)
        assertEquals(listOf("history ozark 300"), out.map { it.item })
    }

    @Test fun aTieKeepsCouchTvsOwnLine() {
        val out = KeepMerge.merge(listOf(mine("ozark", "x", 200)), listOf(wn("ozark", "x", 200)), 10)
        assertEquals(listOf("history ozark 200"), out.map { it.item })
    }

    @Test fun mergedRowIsNewestFirstAndCapped() {
        val history = (1..6).map { mine("mine $it", "a", it * 10L) }
        val rows = (1..6).map { wn("row $it", "b", it * 10L + 5) }
        val out = KeepMerge.merge(history, rows, 10)
        assertEquals(10, out.size)
        assertEquals(out.sortedByDescending { it.whenMs }, out)
        assertEquals("row 6", out.first().show)
    }

    @Test fun noRowsLeavesHistoryExactlyAsItWas() {
        val history = listOf(mine("c", "a", 30), mine("b", "a", 20), mine("a", "a", 10))
        assertEquals(history, KeepMerge.merge(history, emptyList<KeepMerge.Card<String>>(), 10))
    }

    private fun plex(show: String) = KeepMerge.Card(show, KeepMerge.PLEX_PKG, 0, false, "plex $show")

    @Test fun withoutAProviderTheShelfIsAsBefore() {
        val rest = listOf(mine("ozark", "com.netflix.ninja", 3), mine("bluey", KeepMerge.PLEX_PKG, 2))
        assertEquals(rest, KeepMerge.withProvider(emptyList(), rest, KeepMerge.PLEX_PKG, 10))
    }

    @Test fun providerFirstThenTheirOwnHistoryWithoutThePlexApp() {
        // D11: Plex's own list first in Plex's order, then Netflix and the rest, never a history card for Plex itself
        val rest = listOf(mine("ozark", "com.netflix.ninja", 9), mine("bluey", KeepMerge.PLEX_PKG, 8),
            mine("severance", "com.apple.atve.androidtv.appletv", 7), mine("dune", "com.netflix.ninja", 6))
        val out = KeepMerge.withProvider(listOf(plex("the bear"), plex("dune")), rest, KeepMerge.PLEX_PKG, 10)
        assertEquals(listOf("plex the bear", "plex dune", "history ozark 9", "history severance 7"), out.map { it.item })
    }

    @Test fun aFullRowKeepsPlacesForHistory() {
        // the home shows 10: Plex may not push every Netflix card out (D11)
        val out = KeepMerge.withProvider((1..12).map { plex("p$it") }, (1..12).map { mine("h$it", "com.netflix.ninja", it.toLong()) }, KeepMerge.PLEX_PKG, 10)
        assertEquals(10, out.size)
        assertEquals("plex p7", out[6].item)
        assertEquals("history h1 1", out[7].item)
    }

    @Test fun plexTakesTheWholeRowWhenThereIsNoHistory() {
        val out = KeepMerge.withProvider((1..12).map { plex("p$it") }, emptyList(), KeepMerge.PLEX_PKG, 10)
        assertEquals(10, out.size)
        assertEquals("plex p10", out[9].item)
    }

    @Test fun littleHistoryLeavesTheRestToPlex() {
        val out = KeepMerge.withProvider((1..12).map { plex("p$it") }, listOf(mine("ozark", "com.netflix.ninja", 5)), KeepMerge.PLEX_PKG, 10)
        assertEquals(listOf("plex p1", "plex p2", "plex p3", "plex p4", "plex p5", "plex p6", "plex p7", "plex p8", "plex p9", "history ozark 5"), out.map { it.item })
    }
}
