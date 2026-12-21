package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.CurrentConvention
import pl.foxsoftware.batterywatch.data.CurrentNormalizer

class CurrentNormalizerTest {

    private fun learnAll(vararg readings: Pair<Int, Boolean>): CurrentConvention =
        readings.fold(CurrentConvention()) { c, (raw, onBattery) -> CurrentNormalizer.learn(c, raw, onBattery) }

    /** Odczyty na baterii przy włączonym ekranie. */
    private fun learnScreenOn(c: CurrentConvention, vararg raws: Int): CurrentConvention =
        raws.fold(c) { acc, raw -> CurrentNormalizer.learn(acc, raw, onBattery = true, screenOn = true) }

    @Test
    fun smallMicroAmpValueAfterLearningIsNotReadAsMilliAmps() {
        // Ekran włączony: 350 mA w µA, potem pełna bateria i 8 mA (8000 µA)
        val c = learnAll(-350_000 to true)
        assertEquals(true, c.microAmps)
        assertEquals(8, CurrentNormalizer.dischargeMa(-8_000, c, onBattery = true, charging = false))
    }

    @Test
    fun milliAmpDeviceIsLearnedFromScreenOnReadings() {
        // 4 odczyty z włączonym ekranem to jeszcze za mało
        var c = learnScreenOn(CurrentConvention(), 450, 380, 520, 410)
        assertNull(c.microAmps)
        assertNull(CurrentNormalizer.dischargeMa(450, c, onBattery = true, charging = false))
        c = learnScreenOn(c, 470)
        assertEquals(false, c.microAmps)
        assertEquals(450, CurrentNormalizer.dischargeMa(450, c, onBattery = true, charging = false))
        assertEquals(8, CurrentNormalizer.dischargeMa(8, c, onBattery = true, charging = false))
    }

    @Test
    fun smallReadingsWithScreenOffTeachNoUnit() {
        // Zgaszony ekran: 8000 może być 8 mA w µA albo 8 A w mA, więc nic z tego nie wynika
        val c = (1..10).fold(CurrentConvention()) { acc, _ -> CurrentNormalizer.learn(acc, 8_000, onBattery = true, screenOn = false) }
        assertNull(c.microAmps)
    }

    @Test
    fun freshInstallSmallMicroAmpReadingIsUnknownNotThousandTimesTooBig() {
        // Przykład z audytu: 8000 µA na świeżej instalacji nie może się stać 8000 mA
        val c = CurrentConvention()
        assertNull(CurrentNormalizer.dischargeMa(8_000, c, onBattery = true, charging = false))
        assertEquals(350, CurrentNormalizer.dischargeMa(-350_000, c, onBattery = true, charging = false))
        assertEquals(0, CurrentNormalizer.dischargeMa(0, c, onBattery = true, charging = false))
    }

    @Test
    fun largeReadingOverridesWronglyLearnedMilliAmps() {
        val c = CurrentNormalizer.learn(CurrentConvention(microAmps = false), -400_000, onBattery = true, screenOn = true)
        assertEquals(true, c.microAmps)
    }

    @Test
    fun confirmedSignShowsPhoneDrawingMoreThanCharger() {
        // Android: ujemny = rozładowanie, dodatni = ładowanie
        val c = learnAll(-400_000 to true, 2_000_000 to false)
        assertEquals(-1, c.dischargeSign)
        assertTrue(c.signed)
        // Ładowanie 2 A
        assertEquals(-2000, CurrentNormalizer.dischargeMa(2_000_000, c, onBattery = false, charging = true))
        // Status FULL/CHARGING, ale gra bierze więcej niż daje ładowarka: dodatni pobór
        assertEquals(300, CurrentNormalizer.dischargeMa(-300_000, c, onBattery = false, charging = true))
    }

    @Test
    fun invertedSignConventionIsLearned() {
        // Część producentów: dodatni = rozładowanie
        val c = learnAll(500_000 to true, -1_500_000 to false)
        assertEquals(1, c.dischargeSign)
        assertTrue(c.signed)
        assertEquals(-1500, CurrentNormalizer.dischargeMa(-1_500_000, c, onBattery = false, charging = true))
        assertEquals(200, CurrentNormalizer.dischargeMa(200_000, c, onBattery = false, charging = true))
    }

    @Test
    fun absoluteValueDeviceUsesStatus() {
        // Zawsze dodatnie: znak nigdy się nie potwierdza, kierunek ze statusu jak dotąd
        val c = learnAll(500_000 to true, 1_500_000 to false)
        assertFalse(c.signed)
        assertEquals(-1500, CurrentNormalizer.dischargeMa(1_500_000, c, onBattery = false, charging = true))
        assertEquals(400, CurrentNormalizer.dischargeMa(400_000, c, onBattery = false, charging = false))
    }

    @Test
    fun onBatteryIsAlwaysDischarge() {
        val c = learnAll(-400_000 to true, 2_000_000 to false)
        assertEquals(15, CurrentNormalizer.dischargeMa(15_000, c, onBattery = true, charging = false))
    }

    @Test
    fun signFlipOnBatteryResetsConfirmation() {
        val c = learnAll(-400_000 to true, 2_000_000 to false, 400_000 to true)
        assertEquals(1, c.dischargeSign)
        assertFalse(c.signed)
    }

    @Test
    fun noiseAndInvalidReadingsTeachNothing() {
        val c = learnAll(Int.MIN_VALUE to true, 0 to true, 3 to true)
        assertEquals(CurrentConvention(), c)
        assertNull(CurrentNormalizer.dischargeMa(Int.MIN_VALUE, c, onBattery = true, charging = false))
    }
}
