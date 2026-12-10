package pl.example.gpxgenerator.generator

import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Process-wide managed heap, not per-route allocation, native memory or Android PSS. */
data class HeapUsage(val beforeBytes: Long, val afterBytes: Long, val sampledMaxBytes: Long,
    val limitBytes: Long, val intervalMs: Long, val stageMaxBytes: Map<String, Long> = emptyMap()) {
    val differenceBytes: Long get() = afterBytes - beforeBytes
}

/** Retain a sampled high-water mark even when GC releases memory before the final sample. */
internal class HeapRecorder(private val readBytes: () -> Long, private val limitBytes: Long,
                            private val intervalMs: Long) {
    private val before = readBytes()
    private var maximum = before
    private var stage = "Przygotowanie"
    private val stageMaxima = linkedMapOf(stage to before)
    private var finished: HeapUsage? = null

    @Synchronized fun sample() {
        if (finished == null) {
            val used = readBytes()
            maximum = maxOf(maximum, used)
            stageMaxima[stage] = maxOf(stageMaxima[stage] ?: 0L, used)
        }
    }

    @Synchronized fun beginStage(name: String) {
        sample()
        stage = name
        sample()
    }

    @Synchronized fun finish(): HeapUsage {
        finished?.let { return it }
        sample()
        val after = readBytes()
        maximum = maxOf(maximum, after)
        return HeapUsage(before, after, maximum, limitBytes, intervalMs, stageMaxima.toMap()).also { finished = it }
    }
}

/** A task-scoped sampler; shutdown also runs when fetching/routing fails. No explicit GC. */
internal class HeapMonitor : Closeable {
    private val runtime = Runtime.getRuntime()
    private val recorder = HeapRecorder({ runtime.totalMemory() - runtime.freeMemory() }, runtime.maxMemory(), INTERVAL_MS)
    private val executor = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "route-heap-sampler").apply { isDaemon = true }
    }
    private val sampling = executor.scheduleAtFixedRate({ recorder.sample() }, INTERVAL_MS, INTERVAL_MS, TimeUnit.MILLISECONDS)

    fun sample() = recorder.sample()
    fun beginStage(name: String) = recorder.beginStage(name)
    fun finish(): HeapUsage {
        close()
        return recorder.finish()
    }

    override fun close() {
        sampling.cancel(false)
        executor.shutdownNow()
    }

    companion object { const val INTERVAL_MS = 100L }
}
