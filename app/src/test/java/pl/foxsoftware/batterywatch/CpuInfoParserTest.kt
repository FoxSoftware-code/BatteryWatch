package pl.foxsoftware.batterywatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.foxsoftware.batterywatch.data.CpuInfoParser

class CpuInfoParserTest {

    private val sample = """
        Load: 7.21 / 6.98 / 6.85
        CPU usage from 60123ms to 30120ms ago (2026-11-30 06:40:01.000 to 2026-11-30 06:40:31.000):
          12% 1580/system_server: 8.1% user + 3.9% kernel / faults: 1200 minor
          4.5% 2210/com.android.systemui: 3% user + 1.5% kernel
          1,2% 4321/com.example.app:remote: 0,8% user + 0,4% kernel
         +0.9% 9876/com.new.process: 0.5% user + 0.4% kernel
         -0.3% 5555/com.dead.process: 0.2% user + 0.1% kernel
            0.2% 1600/Jit thread pool: 0.1% user + 0.1% kernel
        23% TOTAL: 15% user + 7.1% kernel + 0.4% iowait
    """.trimIndent()

    @Test
    fun parsesStandardOutput() {
        val info = CpuInfoParser.parse(sample)
        assertEquals(30L, info.windowSeconds)
        assertEquals("7.21 / 6.98 / 6.85", info.load)
        assertEquals("system_server", info.processes.first().name)
        val names = info.processes.map { it.name }
        assertTrue("com.example.app:remote" in names)
        assertTrue("com.new.process" in names)
        assertTrue("com.dead.process" in names)
        assertTrue("Jit thread pool" in names)
        assertNull(info.rawHead)
    }

    @Test
    fun unrecognizedOutputKeepsRawHead() {
        val info = CpuInfoParser.parse("\nSomething unexpected from the vendor\nsecond line\n")
        assertTrue(info.processes.isEmpty())
        assertNotNull(info.rawHead)
        assertTrue(info.rawHead!!.startsWith("Something unexpected"))
    }

    @Test
    fun emptyOutput() {
        val info = CpuInfoParser.parse("")
        assertTrue(info.processes.isEmpty())
        assertEquals("", info.rawHead)
    }
}
