package pl.foxsoftware.batterywatch

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.Suppression

class SuppressionTest {

    private val stop = Suppression(atMs = 1_000_000L, elapsedMs = 500_000L, levelPct = 60)

    @Test
    fun sameSessionStaysSuppressed() {
        // Chwilę później, dalej na ładowarce, poziom wyżej
        assertFalse(stop.expired(nowMs = 1_600_000L, nowElapsedMs = 1_100_000L, levelPct = 64))
        // Wahanie o 1% (ochrona baterii) nie kończy blokady
        assertFalse(stop.expired(nowMs = 1_600_000L, nowElapsedMs = 1_100_000L, levelPct = 59))
    }

    @Test
    fun levelDropMeansThePhoneWasUnplugged() {
        assertTrue(stop.expired(nowMs = 4_000_000L, nowElapsedMs = 3_500_000L, levelPct = 58))
    }

    @Test
    fun rebootEndsTheSession() {
        assertTrue(stop.expired(nowMs = 2_000_000L, nowElapsedMs = 10_000L, levelPct = 70))
    }

    @Test
    fun oldSuppressionExpires() {
        val later = stop.atMs + Suppression.MAX_AGE_MS + 1
        assertTrue(stop.expired(nowMs = later, nowElapsedMs = stop.elapsedMs + Suppression.MAX_AGE_MS + 1, levelPct = 100))
    }

    @Test
    fun unknownLevelDoesNotExpire() {
        val noLevel = stop.copy(levelPct = -1)
        assertFalse(noLevel.expired(nowMs = 1_600_000L, nowElapsedMs = 1_100_000L, levelPct = 10))
    }
}
