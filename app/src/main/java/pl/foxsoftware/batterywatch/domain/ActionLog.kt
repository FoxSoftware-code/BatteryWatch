package pl.foxsoftware.batterywatch.domain

/** Reguły dziennika zmian. Czysty Kotlin, bez Androida: testowany w ActionLogTest. */
object ActionLog {

    /** Kubełek ACTIVE: najłagodniejszy, jaki da się ustawić poleceniem. */
    const val MIN_SETTABLE_BUCKET = 10

    private val exemptedBucket = Regex("""(set-standby-bucket \S+) (\d+)\b""")

    /** Kolejne id: czas, ale zawsze większe od poprzednich, bo dwie zmiany w tej samej ms miałyby wspólny wpis. */
    fun nextId(existingIds: List<Long>, nowMs: Long): Long = maxOf(nowMs, (existingIds.maxOrNull() ?: 0L) + 1)

    /**
     * Aplikacje wyłączone z optymalizacji baterii mają kubełek 5 (EXEMPTED), którego system nie pozwala ustawić:
     * cofnięcie kończyłoby się błędem. Wracamy wtedy do 10, a system sam przywraca im 5.
     */
    fun settableBucket(bucket: Int): Int = bucket.coerceAtLeast(MIN_SETTABLE_BUCKET)

    /** Ta sama poprawka dla poleceń cofania zapisanych przez starsze wersje. */
    fun fixUndoCommand(command: String): String = exemptedBucket.replace(command) {
        val bucket = it.groupValues[2].toIntOrNull() ?: return@replace it.value
        "${it.groupValues[1]} ${settableBucket(bucket)}"
    }
}
