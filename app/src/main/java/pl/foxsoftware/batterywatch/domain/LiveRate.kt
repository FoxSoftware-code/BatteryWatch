package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.LiveBattery

/** Tempo zużycia na ekranie Na żywo. Czysty Kotlin, bez Androida: testowany w LiveRateTest. */
object LiveRate {

    /** Średnia z tylu ms wygładza skoki prądu. */
    const val WINDOW_MS = 30_000L

    /**
     * Średni pobór w mA z ostatnich [WINDOW_MS], tylko z odczytów w tym samym stanie zasilania co ostatni:
     * zaraz po odłączeniu ładowarki ujemny prąd ładowania dawałby ujemne tempo, a po powrocie z tła
     * liczyłyby się odczyty sprzed wielu minut. null = brak odczytu prądu.
     */
    fun averageMa(samples: List<LiveBattery>): Double? {
        val last = samples.lastOrNull() ?: return null
        return samples.takeLastWhile { it.onPower == last.onPower && last.timestamp - it.timestamp <= WINDOW_MS }
            .mapNotNull { it.dischargeMa }
            .takeIf { it.isNotEmpty() }?.average()
    }
}
