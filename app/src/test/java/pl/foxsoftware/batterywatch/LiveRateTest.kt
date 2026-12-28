package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.foxsoftware.batterywatch.data.LiveBattery
import pl.foxsoftware.batterywatch.data.Plug
import pl.foxsoftware.batterywatch.domain.LiveRate

class LiveRateTest {

    private fun live(second: Int, ma: Int?, plugged: Boolean = false) =
        LiveBattery(second * 1000L, 50, ma, 4000, 30.0, plugged, if (plugged) Plug.AC else null, null, true)

    @Test
    fun ignoresChargingReadingsRightAfterUnplug() {
        assertEquals(300.0, LiveRate.averageMa(listOf(live(0, -2000, true), live(2, -2000, true), live(4, 200), live(6, 400)))!!, 0.01)
    }

    @Test
    fun ignoresReadingsFromBeforeABreak() {
        assertEquals(200.0, LiveRate.averageMa(listOf(live(0, 900), live(2, 900), live(600, 200)))!!, 0.01)
    }

    @Test
    fun unknownCurrentGivesNoRate() {
        assertNull(LiveRate.averageMa(emptyList()))
        assertNull(LiveRate.averageMa(listOf(live(0, null), live(2, null))))
        assertEquals(100.0, LiveRate.averageMa(listOf(live(0, null), live(2, 100)))!!, 0.01)
    }
}
