package pl.foxsoftware.batterywatch.domain

import pl.foxsoftware.batterywatch.data.AppUsage
import pl.foxsoftware.batterywatch.data.BatteryStatsParser
import pl.foxsoftware.batterywatch.data.BatteryStatsReport
import pl.foxsoftware.batterywatch.data.TimedEntry

/** Wyszukiwanie konkretnej aplikacji w raporcie batterystats. Czysty Kotlin, nazwy podawane z zewnątrz. */
object AppSearch {

    const val LIMIT = 30

    /**
     * Aplikacje, których nazwa albo pakiet zawiera [query] (bez rozróżniania wielkości liter).
     * Najpierw te, których nazwa zaczyna się od zapytania, potem wg zużycia na baterii.
     */
    fun search(
        apps: List<AppUsage>,
        query: String,
        name: (Int) -> String,
        pkg: (Int) -> String?,
        limit: Int = LIMIT,
    ): List<AppUsage> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return apps
            .mapNotNull { app ->
                val n = name(app.uid).lowercase()
                val p = pkg(app.uid)?.lowercase()
                when {
                    n.startsWith(q) -> app to 0
                    n.contains(q) || p?.contains(q) == true || app.uidLabel.lowercase() == q -> app to 1
                    else -> null
                }
            }
            .sortedWith(compareBy<Pair<AppUsage, Int>> { it.second }.thenByDescending { it.first.onBatteryMah })
            .take(limit)
            .map { it.first }
    }

    /** Wakelocki trzymane przez dany UID, od najdłuższego. */
    fun wakelocksOf(report: BatteryStatsReport, uid: Int): List<TimedEntry> =
        report.partialWakelocks.filter { e -> e.owner?.let(BatteryStatsParser::parseUid) == uid }
}
