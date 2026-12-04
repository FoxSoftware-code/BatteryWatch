package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.domain.AppSearch

class AppSearchTest {

    private val report = BatteryStatsParser.parse(
        javaClass.classLoader!!.getResource("batterystats_cph2609.txt")!!.readText(),
    )

    private val names = mapOf(10340 to "Facebook", 10285 to "YouTube Music", 10456 to "Call Summaries")
    private val packages = mapOf(10340 to "com.facebook.katana", 10285 to "com.google.android.apps.youtube.music")
    private val name: (Int) -> String = { names[it] ?: "UID $it" }
    private val pkg: (Int) -> String? = { packages[it] }

    private fun search(q: String) = AppSearch.search(report.apps, q, name, pkg)

    @Test
    fun emptyQueryReturnsNothing() {
        assertTrue(search("").isEmpty())
        assertTrue(search("   ").isEmpty())
    }

    @Test
    fun matchesNameIgnoringCase() {
        assertEquals(listOf(10340), search("FACEbook").map { it.uid })
        assertEquals(10285, search("music").first().uid)
    }

    @Test
    fun matchesPackageName() {
        assertEquals(listOf(10340), search("katana").map { it.uid })
    }

    @Test
    fun matchesUidLabel() {
        assertEquals(listOf(10340), search("u0a340").map { it.uid })
    }

    @Test
    fun includesAppsBelowDisplayThreshold() {
        // Call Summaries ma < 20 mAh na baterii, ale ma się dać znaleźć niezależnie od progu listy
        assertEquals(listOf(10456), search("call sum").map { it.uid })
    }

    @Test
    fun prefixMatchesComeFirst() {
        val n = mapOf(1 to "Music Player", 2 to "YouTube Music")
        val apps = report.apps.take(2).mapIndexed { i, a -> a.copy(uid = i + 1, onBatteryScreenOnMah = if (i == 0) 0.0 else 999.0) }
        val r = AppSearch.search(apps, "music", { n.getValue(it) }, { null })
        assertEquals(listOf(1, 2), r.map { it.uid })
    }

    @Test
    fun wakelocksOnlyOfThatUid() {
        val wl = AppSearch.wakelocksOf(report, 10285)
        assertTrue(wl.isNotEmpty())
        assertTrue(wl.all { it.owner == "u0a285" })
        assertTrue(wl.any { it.name == "AudioMix" })
    }
}
