package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.foxsoftware.batterywatch.domain.ActionLog

class ActionLogTest {

    @Test
    fun idsAreUniqueWithinOneMillisecond() {
        val first = ActionLog.nextId(emptyList(), 1000)
        val second = ActionLog.nextId(listOf(first), 1000)
        assertEquals(listOf(1000L, 1001L), listOf(first, second))
        assertEquals("zegar cofnięty", 1002L, ActionLog.nextId(listOf(first, second), 500))
        assertEquals(5000L, ActionLog.nextId(listOf(first, second), 5000))
    }

    @Test
    fun exemptedBucketIsReplacedWithActive() {
        assertEquals(10, ActionLog.settableBucket(5))
        assertEquals(40, ActionLog.settableBucket(40))
        val old = "cmd appops set com.a.b5 RUN_ANY_IN_BACKGROUND allow && am set-standby-bucket com.a.b5 5"
        assertEquals(old.dropLast(1) + "10", ActionLog.fixUndoCommand(old))
        for (cmd in listOf("am set-standby-bucket com.a 10", "am set-standby-bucket com.a 45", "cmd wifi set-scan-always-available enabled")) {
            assertEquals(cmd, ActionLog.fixUndoCommand(cmd))
        }
    }
}
