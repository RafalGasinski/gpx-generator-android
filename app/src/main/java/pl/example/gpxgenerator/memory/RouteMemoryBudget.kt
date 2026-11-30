package pl.example.gpxgenerator.memory

import java.io.IOException
import java.io.InterruptedIOException

/** Controlled refusal before an allocation; distinct from unavailable roads and server failures. */
class RoutingMemoryException(val stage: String, val usedBytes: Long, val limitBytes: Long) : IOException(
    "Przerwano wyznaczanie trasy: za mało pamięci ($stage). " +
        "Sterta ${usedBytes / 1_048_576}/${limitBytes / 1_048_576} MiB. " +
        "Wybierz mniejszy obszar lub krótszą trasę.")

/** Cooperative managed-heap budget, not a guarantee against native OOM or concurrent allocations. */
internal class MemoryBudget(
    private val readUsedBytes: () -> Long,
    val limitBytes: Long,
    val reserveBytes: Long = (limitBytes / 8).coerceIn(16L * MIB, 32L * MIB),
    private val enforceHeadroom: Boolean = true
) {
    init { require(limitBytes > 0 && reserveBytes in 0..limitBytes) }

    fun check(stage: String, upcomingBytes: Long = 0) {
        require(upcomingBytes >= 0)
        // Used heap includes garbage awaiting natural GC. Production must not reject
        // working routes on that estimate. Only impossible single allocations are refused.
        if (!enforceHeadroom && upcomingBytes <= limitBytes) return
        val used = readUsedBytes().coerceAtLeast(0)
        // Subtraction prevents overflow when a corrupt/oversized input requests a huge allocation.
        val remaining = limitBytes - used - reserveBytes
        if (remaining < 0 || upcomingBytes > remaining) throw RoutingMemoryException(stage, used, limitBytes)
    }

    companion object {
        const val MIB = 1_048_576L
        fun system(): MemoryBudget {
            val runtime = Runtime.getRuntime()
            return MemoryBudget({ runtime.totalMemory() - runtime.freeMemory() }, runtime.maxMemory(),
                reserveBytes = 0, enforceHeadroom = false)
        }
    }
}

/** Routing is synchronous on one IO worker. No global flag/sampler races or interference with other tasks. */
internal object RouteMemoryBudget {
    private val active = ThreadLocal<MemoryBudget>()

    fun check(stage: String, upcomingBytes: Long = 0) {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("Przerwano wyznaczanie trasy")
        active.get()?.check(stage, upcomingBytes)
    }

    fun <T> run(budget: MemoryBudget = MemoryBudget.system(), action: () -> T): T {
        val previous = active.get()
        active.set(budget)
        try { check("rozpoczęcie"); return action() }
        finally { if (previous == null) active.remove() else active.set(previous) }
    }
}

internal class QueueGrowthGuard(private val stage: String) {
    private var capacity = 11L // java.util.PriorityQueue default
    fun beforeInsert(size: Int) {
        if (size < capacity) return
        val next = capacity + if (capacity < 64) capacity + 2 else capacity / 2
        RouteMemoryBudget.check(stage, next * 8 + 64)
        capacity = next
    }
}
