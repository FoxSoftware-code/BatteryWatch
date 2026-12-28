package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.HistoryDb
import pl.foxsoftware.batterywatch.data.LiveBattery
import pl.foxsoftware.batterywatch.data.Plug
import pl.foxsoftware.batterywatch.data.Sample
import pl.foxsoftware.batterywatch.domain.HistoryAnalyzer
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class HistoryAnalyzerTest {

    private val zone = ZoneId.of("Europe/Warsaw")
    private val min = 60_000L

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 11, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun sample(ts: Long, level: Int, charging: Boolean = false, screen: Double? = 0.0, temp: Double = 30.0) =
        Sample(ts, level, 200, temp, charging, screen)

    /** Próbki co 15 min od [start] przez [count] kroków, poziom spada o 1 co 4 próbki. */
    private fun steady(start: Long, count: Int, startLevel: Int = 100, screen: Double? = 0.0) =
        List(count) { i -> sample(start + i * 15 * min, startLevel - i / 4, screen = screen) }

    @Test
    fun seriesBreaksOnGap() {
        val a = steady(at(1, 8), 8)
        val b = steady(a.last().timestamp + 4 * 60 * min, 8, startLevel = 90)
        val segments = HistoryAnalyzer.series(a + b) { it.levelPct.toFloat() }
        assertEquals(2, segments.size)
        assertEquals(8, segments[0].size)
        assertEquals(8, segments[1].size)
    }

    @Test
    fun seriesKeepsShortGapsInOneSegment() {
        val a = steady(at(1, 8), 4)
        val b = steady(a.last().timestamp + 160 * min, 4) // nocne okno Doze, ok. 2,7 h
        assertEquals(1, HistoryAnalyzer.series(a + b) { it.levelPct.toFloat() }.size)
    }

    @Test
    fun seriesDownsamplesThirtyDays() {
        val month = steady(at(1, 0), 30 * 96)
        val segments = HistoryAnalyzer.series(month, maxPoints = 300) { it.levelPct.toFloat() }
        val points = segments.flatten()
        assertTrue("got ${points.size}", points.size in 200..301)
        assertTrue(points.zipWithNext().all { (p, q) -> q.t > p.t })
    }

    @Test
    fun dailySplitsAtLocalMidnightAndSumsDrop() {
        // 22:00 1 XI -> 02:00 2 XI, spadek o 1 pkt co godzinę
        val s = steady(at(1, 22), 17)
        val days = HistoryAnalyzer.daily(s, zone)
        assertEquals(listOf(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 1)), days.map { it.date })
        assertEquals(4, days.sumOf { it.dropPct })
        assertEquals(listOf(3, 1), days.map { it.dropPct })
        assertTrue(days.all { it.partial })
    }

    @Test
    fun dailyIgnoresChargingAndCountsCharges() {
        val t = at(3, 10)
        val s = listOf(
            sample(t, 50),
            sample(t + 15 * min, 48),
            sample(t + 30 * min, 55, charging = true),
            sample(t + 45 * min, 70, charging = true),
            sample(t + 60 * min, 69),
            sample(t + 75 * min, 67),
            sample(t + 90 * min, 80, charging = true),
        )
        val d = HistoryAnalyzer.daily(s, zone).single()
        assertEquals(2 + 2, d.dropPct) // spadki w trakcie i tuż po ładowaniu się nie liczą
        assertEquals(2, d.charges)
    }

    @Test
    fun dailyScreenTimeTemperatureAndFullDay() {
        val s = List(97) { i ->
            sample(at(4, 0) + i * 15 * min, 100 - i / 4, screen = if (i % 4 == 0) 1.0 else 0.0, temp = 30.0 + i % 10)
        }
        val day = HistoryAnalyzer.daily(s, zone).first { it.date == LocalDate.of(2026, 11, 4) }
        assertFalse(day.partial)
        // Ostatni przedział kończy się o 00:00 następnego dnia, więc należy już do niego
        assertEquals(23.75, day.coverageHours, 0.01)
        assertEquals(5.75, day.screenOnHours, 0.01) // co 4. przedział 15 min z ekranem
        assertEquals(39.0, day.maxTempC!!, 0.01)
        assertNotNull(day.screenOffPctPerHour)
    }

    @Test
    fun statsKeepDozeGapsButNotLongOnes() {
        // 2,5 h w Doze: -1%, potem 4 h bez próbek (telefon wyłączony): nie liczy się
        val s = listOf(
            sample(at(6, 0), 80), sample(at(6, 2, 30), 79), sample(at(6, 6, 30), 60),
        )
        val stats = HistoryDb.stats(s)
        assertEquals(2.5, stats.screenOffHours, 0.001)
        assertEquals(0.4, stats.screenOffPctPerHour!!, 0.001)
    }

    @Test
    fun unknownScreenStateIsNotCountedAsScreenOff() {
        val s = steady(at(7, 8), 9, screen = null)
        val stats = HistoryDb.stats(s)
        assertEquals(0.0, stats.screenOffHours, 0.0)
        assertNull(stats.screenOffPctPerHour)
        val day = HistoryAnalyzer.daily(s, zone).single()
        assertEquals(2, day.dropPct)
        assertEquals(0.0, day.screenOnHours, 0.0)
        assertTrue(HistoryAnalyzer.series(s) { it.levelPct.toFloat() }.flatten().all { it.shade == 0f })
    }

    @Test
    fun pluggedButNotChargingIsOnPower() {
        fun live(charging: Boolean, plugged: String?) = LiveBattery(0, 80, 0, 4000, 30.0, charging, plugged, null, false)
        assertTrue("ochrona baterii wstrzymała ładowanie", live(false, Plug.AC).onPower)
        assertTrue(live(true, Plug.AC).onPower)
        assertFalse(live(false, null).onPower)
    }

    @Test
    fun dailyCountsDropAcrossLongGapButNotCoverage() {
        val a = sample(at(5, 8), 80)
        val b = sample(at(5, 14), 60)
        val d = HistoryAnalyzer.daily(listOf(a, b), zone).single()
        assertEquals(20, d.dropPct)
        assertEquals(0.0, d.coverageHours, 0.0)
    }
}
