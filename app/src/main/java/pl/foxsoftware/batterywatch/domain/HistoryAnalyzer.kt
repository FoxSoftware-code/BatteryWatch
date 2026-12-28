package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.HistoryDb
import pl.foxsoftware.batterywatch.data.Sample
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Punkt wykresu z osią czasu; [shade] = udział czasu z włączonym ekranem (0..1). */
data class TimePoint(val t: Long, val value: Float, val shade: Float)

data class DaySummary(
    val date: LocalDate,
    /**
     * Suma spadków poziomu baterii w ciągu dnia (bez ładowania), w punktach procentowych.
     * Przy doładowaniach w ciągu dnia może przekroczyć 100.
     */
    val dropPct: Int,
    val screenOffPctPerHour: Double?,
    val screenOnHours: Double,
    /** Liczba podłączeń ładowarki (przejścia "nie ładuje" -> "ładuje"). */
    val charges: Int,
    /** null = żadna próbka dnia nie miała temperatury. */
    val maxTempC: Double?,
    /** Ile godzin dnia ma ciągłe dane; mało = dzień niepełny (np. pierwszy dzień, wyłączony telefon). */
    val coverageHours: Double,
) {
    val partial get() = coverageHours < PARTIAL_DAY_HOURS

    companion object {
        const val PARTIAL_DAY_HOURS = 18.0
    }
}

/** Przygotowanie historii do wykresów z osią czasu i do podsumowania dziennego. Czysty Kotlin, testowany na JVM. */
object HistoryAnalyzer {

    /**
     * Przerwa między próbkami, po której linia wykresu się urywa, a przedział nie liczy się do pokrycia dnia.
     * Nocą Doze odkłada pomiar WorkManagera do okna konserwacyjnego, co daje przerwy ok. 2–2,7 h przy ciągłych danych.
     */
    const val GAP_MS = 3 * 3_600_000L

    /**
     * Dzieli próbki na ciągłe odcinki (przerwa > [GAP_MS] = nowy odcinek) i uśrednia je w kubełkach czasowych,
     * tak żeby łącznie było najwyżej ok. [maxPoints] punktów.
     */
    /** [value] null = brak danych w tej próbce (np. temperatury): punkt jest pomijany. */
    fun series(samples: List<Sample>, maxPoints: Int = 300, value: (Sample) -> Float?): List<List<TimePoint>> {
        if (samples.isEmpty()) return emptyList()
        val segments = mutableListOf<MutableList<Sample>>(mutableListOf(samples.first()))
        for ((a, b) in samples.zipWithNext()) {
            if (b.timestamp - a.timestamp > GAP_MS) segments += mutableListOf<Sample>()
            segments.last() += b
        }
        val span = samples.last().timestamp - samples.first().timestamp
        // Szerokość kubełka liczona dla całego zakresu, żeby gęstość punktów była równa we wszystkich odcinkach
        val bucketMs = if (samples.size <= maxPoints || span <= 0) 0L else span / maxPoints + 1
        return segments.map { seg ->
            if (bucketMs == 0L) {
                seg.mapNotNull { s -> value(s)?.let { TimePoint(s.timestamp, it, (s.screenOnFraction ?: 0.0).toFloat()) } }
            } else {
                val start = seg.first().timestamp
                seg.groupBy { (it.timestamp - start) / bucketMs }.values.mapNotNull { b ->
                    val values = b.mapNotNull { value(it)?.toDouble() }
                    if (values.isEmpty()) return@mapNotNull null
                    TimePoint(
                        t = b.map { it.timestamp }.average().toLong(),
                        value = values.average().toFloat(),
                        shade = b.mapNotNull { it.screenOnFraction }.ifEmpty { listOf(0.0) }.average().toFloat(),
                    )
                }
            }
        }.filter { it.isNotEmpty() }
    }

    /** Podsumowanie każdego dnia (lokalna data próbki kończącej przedział), od najnowszego. */
    fun daily(samples: List<Sample>, zone: ZoneId = ZoneId.systemDefault()): List<DaySummary> {
        if (samples.size < 2) return emptyList()
        fun dateOf(s: Sample) = Instant.ofEpochMilli(s.timestamp).atZone(zone).toLocalDate()
        val pairsByDay = samples.zipWithNext().groupBy { (_, b) -> dateOf(b) }
        return pairsByDay.map { (date, pairs) ->
            var drop = 0; var screenOnH = 0.0; var coverageH = 0.0; var charges = 0
            for ((a, b) in pairs) {
                val ms = b.timestamp - a.timestamp
                if (ms <= 0) continue
                if (!a.charging && b.charging) charges++
                // Spadek liczymy także przez dłuższą przerwę: bateria się rozładowywała, tylko nie było próbki
                if (!a.charging && !b.charging && a.levelPct > b.levelPct) drop += a.levelPct - b.levelPct
                if (ms > GAP_MS) continue
                val h = ms / 3_600_000.0
                coverageH += h
                screenOnH += (b.screenOnFraction ?: 0.0) * h
            }
            val daySamples = (pairs.map { it.first } + pairs.last().second)
            DaySummary(
                date = date,
                dropPct = drop,
                screenOffPctPerHour = HistoryDb.stats(daySamples).screenOffPctPerHour,
                screenOnHours = screenOnH,
                charges = charges,
                maxTempC = pairs.mapNotNull { it.second.temperatureC }.maxOrNull(),
                coverageHours = coverageH,
            )
        }.sortedByDescending { it.date }
    }
}
