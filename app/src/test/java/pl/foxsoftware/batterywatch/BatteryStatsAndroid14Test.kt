package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.CsvExport
import pl.foxsoftware.batterywatch.domain.DeviceSnapshot
import pl.foxsoftware.batterywatch.domain.FindingsEngine
import pl.foxsoftware.batterywatch.domain.Txt

/** Zrzut z emulatora z Androidem 14: linie UID bez podziału na ekran włączony/zgaszony. */
class BatteryStatsAndroid14Test {

    private val report = BatteryStatsParser.parse(
        javaClass.classLoader!!.getResource("batterystats_android14.txt")!!.readText(),
    )

    @Test
    fun appsUseTotalWhenThereIsNoSplit() {
        val app = report.apps.first { it.uid == 10127 }
        assertFalse(app.splitByScreen)
        assertEquals(0.00897, app.totalMah, 1e-9)
        assertEquals(app.totalMah, app.onBatteryMah, 1e-9)
        assertEquals(0.0, app.onBatteryScreenOffMah, 0.0)
        assertTrue(report.apps.size > 20)
        assertEquals("największe zużycie pierwsze", 1000, report.apps.first().uid)
    }

    @Test
    fun globalComponentsWithEnergyNote() {
        val total = report.globalPower.getValue(BatteryStatsReport.STATE_TOTAL)
        assertEquals(0.000167, total.getValue("mobile_radio").mah, 1e-9)
        assertEquals(60_611L, total.getValue("screen").durationMs)
    }

    @Test
    fun noInventedScreenOffFindings() {
        val high = report.copy(screenOffTimeMs = 3 * 3_600_000L, dischargedPctScreenOff = 30)
        val findings = FindingsEngine.evaluate(high, DeviceSnapshot())
        assertTrue(findings.none { it.id.startsWith("bg_") })
        val detail = findings.first { it.id == "screen_off_drain" }.detail as Txt.Join
        assertTrue(detail.parts.any { it is Txt.Res && it.id == R.string.finding_screen_off_no_split })
    }

    @Test
    fun csvLeavesUnknownSplitEmpty() {
        val row = CsvExport.apps(report.apps.filter { it.uid == 10127 }, { "App" }, { "pkg" }).split("\r\n")[1]
        assertTrue(row, row.startsWith("10127,App,pkg,0.01,,,,0.01,"))
    }
}
