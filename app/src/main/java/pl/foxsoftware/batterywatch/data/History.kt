package pl.foxsoftware.batterywatch.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Process
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import pl.foxsoftware.batterywatch.charging.ChargingTrigger
import pl.foxsoftware.batterywatch.domain.HistoryAnalyzer
import java.util.concurrent.TimeUnit

data class Sample(
    val timestamp: Long,
    val levelPct: Int,
    /** null = brak odczytu prądu. */
    val dischargeMa: Int?,
    /** null = brak odczytu temperatury. */
    val temperatureC: Double?,
    /** Podłączony do zasilania, także gdy ochrona baterii wstrzymała ładowanie (np. na 80%). */
    val charging: Boolean,
    /** Udział czasu z włączonym ekranem od poprzedniej próbki (0..1); null = nieznany (brak dostępu do statystyk użycia). */
    val screenOnFraction: Double?,
)

data class HistoryStats(
    val screenOffPctPerHour: Double?,
    val screenOnPctPerHour: Double?,
    val screenOffHours: Double,
    val screenOnHours: Double,
)

class HistoryDb(context: Context) : SQLiteOpenHelper(context, "history.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE samples (ts INTEGER PRIMARY KEY, level INTEGER, ma INTEGER, temp REAL, charging INTEGER, screen_on REAL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insert(s: Sample) {
        writableDatabase.insertWithOnConflict("samples", null, ContentValues().apply {
            put("ts", s.timestamp)
            put("level", s.levelPct)
            put("ma", s.dischargeMa)
            put("temp", s.temperatureC)
            put("charging", if (s.charging) 1 else 0)
            put("screen_on", s.screenOnFraction)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        writableDatabase.delete("samples", "ts < ?", arrayOf((s.timestamp - RETENTION_DAYS * 86_400_000L).toString()))
    }

    fun since(fromTs: Long): List<Sample> =
        readableDatabase.rawQuery(
            "SELECT ts, level, ma, temp, charging, screen_on FROM samples WHERE ts >= ? ORDER BY ts",
            arrayOf(fromTs.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    sampleAt(c),
                )
            }
        }

    fun last(): Sample? = readableDatabase.rawQuery(
        "SELECT ts, level, ma, temp, charging, screen_on FROM samples ORDER BY ts DESC LIMIT 1", null,
    ).use { c ->
        if (c.moveToFirst()) sampleAt(c) else null
    }

    private fun sampleAt(c: android.database.Cursor) = Sample(
        timestamp = c.getLong(0),
        levelPct = c.getInt(1),
        dischargeMa = if (c.isNull(2)) null else c.getInt(2),
        temperatureC = if (c.isNull(3)) null else c.getDouble(3),
        charging = c.getInt(4) == 1,
        screenOnFraction = if (c.isNull(5)) null else c.getDouble(5),
    )

    companion object {
        /** Jak długo trzymamy próbki (co ~15 min, ok. 2900 wierszy na 30 dni). */
        const val RETENTION_DAYS = 30

        /**
         * Tempo rozładowania osobno dla przedziałów z ekranem prawie stale zgaszonym / włączonym. Granica przerwy
         * jak w [HistoryAnalyzer.GAP_MS]: krótsza wyrzucałaby noce, bo Doze odkłada wtedy pomiar o 2–2,7 h.
         */
        fun stats(samples: List<Sample>): HistoryStats {
            var offDrop = 0.0; var offH = 0.0; var onDrop = 0.0; var onH = 0.0
            for ((a, b) in samples.zipWithNext()) {
                val ms = b.timestamp - a.timestamp
                if (a.charging || b.charging || ms <= 0 || ms > HistoryAnalyzer.GAP_MS) continue
                val screenOn = b.screenOnFraction ?: continue
                val h = ms / 3_600_000.0
                val drop = (a.levelPct - b.levelPct).toDouble()
                if (drop < 0) continue
                when {
                    screenOn < 0.05 -> { offDrop += drop; offH += h }
                    screenOn > 0.8 -> { onDrop += drop; onH += h }
                }
            }
            return HistoryStats(
                screenOffPctPerHour = if (offH >= 1) offDrop / offH else null,
                screenOnPctPerHour = if (onH >= 0.5) onDrop / onH else null,
                screenOffHours = offH,
                screenOnHours = onH,
            )
        }
    }
}

/** Co 15 min zapisuje próbkę. Bez stałej usługi, żeby narzędzie samo nie zużywało baterii. */
class HistoryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val live = DeviceReader(applicationContext).live()
        HistoryDb(applicationContext).use { db ->
            val from = db.last()?.timestamp ?: (live.timestamp - 15 * 60_000)
            db.insert(
                Sample(
                    timestamp = live.timestamp,
                    levelPct = live.levelPct,
                    dischargeMa = live.dischargeMa,
                    temperatureC = live.temperatureC,
                    charging = live.onPower,
                    screenOnFraction = screenOnFraction(applicationContext, from, live.timestamp, live.screenOn),
                ),
            )
        }
        // Wyzwalacz monitora ładowania uzbrajamy tylko przy odłączonej ładowarce, inaczej odpalałby co 15 min
        if (!live.onPower) {
            ChargingPrefs(applicationContext).suppressedUntilUnplug = false
            ChargingTrigger.arm(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "history-sampler"

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<HistoryWorker>(15, TimeUnit.MINUTES).build(),
            )
        }

        /**
         * Na podstawie zdarzeń SCREEN_INTERACTIVE/NON_INTERACTIVE z UsageStats. Bez dostępu system zwraca pustą listę,
         * a nie wyjątek, co wyglądałoby jak brak zmian: dlatego uprawnienie sprawdzamy sami i zwracamy null.
         */
        fun screenOnFraction(context: Context, from: Long, to: Long, screenOnNow: Boolean): Double? {
            if (!canReadUsage(context)) return null
            if (to <= from) return if (screenOnNow) 1.0 else 0.0
            val usm = context.getSystemService(UsageStatsManager::class.java)
            val events = try {
                usm.queryEvents(from, to)
            } catch (_: SecurityException) {
                return null
            }
            val changes = mutableListOf<Pair<Long, Boolean>>()
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    UsageEvents.Event.SCREEN_INTERACTIVE -> changes += e.timeStamp to true
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> changes += e.timeStamp to false
                }
            }
            if (changes.isEmpty()) return if (screenOnNow) 1.0 else 0.0
            // Stan początkowy to przeciwieństwo pierwszej zmiany
            var state = !changes.first().second
            var t = from
            var onMs = 0L
            for ((ts, s) in changes) {
                if (state) onMs += ts - t
                state = s; t = ts
            }
            if (state) onMs += to - t
            return onMs.toDouble() / (to - from)
        }

        /** Do statystyk użycia wystarcza appop; w trybie domyślnym decyduje uprawnienie. */
        private fun canReadUsage(context: Context): Boolean {
            val mode = context.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
            return mode == AppOpsManager.MODE_ALLOWED || (
                mode == AppOpsManager.MODE_DEFAULT &&
                    context.checkSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
                )
        }
    }
}
