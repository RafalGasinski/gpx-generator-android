package pl.example.gpxgenerator.generator

import org.junit.Assert.*
import org.junit.Test

class HeapRecorderTest {
    @Test fun stagePeaksKeepTheirOwnMaximumAcrossGarbageCollection() {
        var used = 10L
        val recorder = HeapRecorder({ used }, 1000, 100)
        recorder.beginStage("Odczyt")
        used = 200
        recorder.sample()
        used = 50
        recorder.beginStage("Graf")
        used = 150
        val result = recorder.finish()
        assertEquals(200L, result.stageMaxBytes["Odczyt"])
        assertEquals(150L, result.stageMaxBytes["Graf"])
        assertEquals(200L, result.sampledMaxBytes)
    }

    @Test fun `sampled high water mark survives GC and negative final difference`() {
        var heap = 80L * 1024 * 1024
        val recorder = HeapRecorder({ heap }, 256L * 1024 * 1024, 100)
        heap = 170L * 1024 * 1024
        recorder.sample()
        heap = 65L * 1024 * 1024
        val result = recorder.finish()
        assertEquals(170L * 1024 * 1024, result.sampledMaxBytes)
        assertEquals(-15L * 1024 * 1024, result.differenceBytes)
        assertEquals(80L * 1024 * 1024, result.beforeBytes)
        assertEquals(heap, result.afterBytes)
    }

    @Test fun `final sample counts when work finishes between timer ticks`() {
        var heap = 1L
        val recorder = HeapRecorder({ heap }, 1000, 100)
        heap = 500
        val result = recorder.finish()
        assertEquals(500L, result.sampledMaxBytes)
        assertEquals(499L, result.differenceBytes)
        assertEquals(1000L, result.limitBytes)
        assertEquals(100L, result.intervalMs)
    }

    @Test fun `finished measurement cannot include later allocations or be replaced by a later finish`() {
        var heap = 1L
        val recorder = HeapRecorder({ heap }, 1000, 100)
        val result = recorder.finish()
        heap = 900
        recorder.sample()
        assertSame(result, recorder.finish())
        assertEquals(1L, result.sampledMaxBytes)
    }
}
