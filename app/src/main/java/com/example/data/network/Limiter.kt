package com.example.data.network

import com.example.data.model.LimiterSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.PriorityQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.random.Random

enum class Priority(val level: Int) {
    INTERACTIVE(0),
    FRESHNESS(1),
    JOB(2),
    WATCHER(3),
}

open class LimiterException(message: String) : Exception(message)

class PausedException(until: Double, now: Double) : LimiterException(
    "Traffic paused after repeated blocks; retry in ${max(0.0, until - now).toLong()}s"
) {
    val retryIn: Double = max(0.0, until - now)
}

class BudgetExhaustedException(val retryIn: Double) : LimiterException(
    "Hourly request budget used up; retry in ${max(0.0, retryIn).toLong()}s"
)

class BudgetLowException : LimiterException("Budget low; watcher yields")

/**
 * Adaptive (AIMD) rate limiter with hourly budget, priorities, and block pause.
 * Direct Kotlin coroutine port of vinted_scout/limiter.py.
 */
class Limiter(
    startS: Double = 25.0,
    floorS: Double = 6.0,
    hourlyBudget: Int = 120,
    private val jitter: Double = 0.3,
    private val clock: () -> Double = { System.nanoTime() / 1_000_000_000.0 },
    private val sleepFn: suspend (Double) -> Unit = { secs -> delay((secs * 1000.0).toLong().coerceAtLeast(1L)) },
    private val rng: () -> Double = { Random.nextDouble() },
    private val onPauseTriggered: ((Long) -> Unit)? = null,
) {
    companion object {
        const val CLEAN_STEP = 30
        const val SPEEDUP = 0.9
        const val SLOWDOWN = 2.0
        const val MAX_INTERVAL_S = 900.0
        const val BLOCKS_FOR_PAUSE = 3
        const val BLOCK_WINDOW_S = 3600.0
        const val PAUSE_S = 3600.0
        const val WATCHER_RESERVE = 0.25
    }

    private data class QueuedRequest(
        val priority: Int,
        val seq: Long,
        val deferred: CompletableDeferred<Unit>,
    ) : Comparable<QueuedRequest> {
        override fun compareTo(other: QueuedRequest): Int {
            val p = priority.compareTo(other.priority)
            return if (p != 0) p else seq.compareTo(other.seq)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateMutex = Mutex()
    private val seqGen = AtomicLong(0L)
    private val queue = PriorityQueue<QueuedRequest>()
    private var runnerJob: Job? = null

    @Volatile var start: Double = startS
        private set
    @Volatile var interval: Double = startS
        private set
    @Volatile var floor: Double = floorS
        private set
    @Volatile var budget: Int = hourlyBudget
        private set

    private var nextAllowed: Double = 0.0
    private var cleanCount: Int = 0
    private val stamps = ArrayDeque<Double>()
    private val blocks = ArrayDeque<Double>()
    @Volatile var pausedUntil: Double = 0.0
        private set
    @Volatile var totalBlocks: Int = 0
        private set

    suspend fun reconfigure(startS: Double, floorS: Double, hourlyBudget: Int) {
        stateMutex.withLock {
            start = startS
            floor = floorS
            budget = hourlyBudget
            interval = interval.coerceIn(floorS, MAX_INTERVAL_S)
        }
    }

    private fun prune(now: Double) {
        while (stamps.isNotEmpty() && now - stamps.first() >= 3600.0) {
            stamps.removeFirst()
        }
        while (blocks.isNotEmpty() && now - blocks.first() >= BLOCK_WINDOW_S) {
            blocks.removeFirst()
        }
    }

    suspend fun snapshot(): LimiterSnapshot = stateMutex.withLock {
        val now = clock()
        prune(now)
        LimiterSnapshot(
            intervalS = round(interval * 10.0) / 10.0,
            budgetUsed = stamps.size,
            budgetTotal = budget,
            recentBlocks = blocks.size,
            totalBlocks = totalBlocks,
            pausedForS = max(0.0, pausedUntil - now).toLong(),
            queued = queue.size,
        )
    }

    suspend fun recordOk() = stateMutex.withLock {
        cleanCount += 1
        if (cleanCount >= CLEAN_STEP) {
            interval = max(floor, interval * SPEEDUP)
            cleanCount = 0
        }
    }

    private fun slowDownLocked(now: Double, retryAfter: Double?) {
        interval = min(MAX_INTERVAL_S, interval * SLOWDOWN)
        cleanCount = 0
        nextAllowed = max(nextAllowed, now + max(interval, retryAfter ?: 0.0))
    }

    suspend fun recordBlock(retryAfter: Double? = null) {
        var triggerPauseSeconds: Long? = null
        stateMutex.withLock {
            val now = clock()
            slowDownLocked(now, retryAfter)
            totalBlocks += 1
            blocks.addLast(now)
            prune(now)
            if (blocks.size >= BLOCKS_FOR_PAUSE) {
                pausedUntil = now + PAUSE_S
                triggerPauseSeconds = PAUSE_S.toLong()
            }
        }
        triggerPauseSeconds?.let { onPauseTriggered?.invoke(it) }
    }

    suspend fun recordBackoff(retryAfter: Double? = null) = stateMutex.withLock {
        slowDownLocked(clock(), retryAfter)
    }

    suspend fun restore(
        nowWall: Double,
        requestTimes: List<Double>,
        blockTimes: List<Double>,
    ) = stateMutex.withLock {
        val now = clock()
        fun local(w: Double): Double = now - (nowWall - w)

        val restoredStamps = requestTimes
            .filter { nowWall - it < 3600.0 }
            .map { local(it) }
            .sorted()
        val restoredBlocks = blockTimes
            .filter { nowWall - it < 2.0 * BLOCK_WINDOW_S }
            .map { local(it) }
            .sorted()

        for (i in restoredBlocks.indices) {
            val b = restoredBlocks[i]
            val inWindow = restoredBlocks.subList(0, i + 1).count { b - it < BLOCK_WINDOW_S }
            if (inWindow >= BLOCKS_FOR_PAUSE) {
                pausedUntil = max(pausedUntil, b + PAUSE_S)
            }
        }
        stamps.clear()
        stamps.addAll(restoredStamps)
        blocks.clear()
        blocks.addAll(restoredBlocks.filter { now - it < BLOCK_WINDOW_S })
        if (blocks.isNotEmpty()) {
            val slowed = start * SLOWDOWN.pow(blocks.size.toDouble())
            interval = min(MAX_INTERVAL_S, max(interval, slowed))
        }
        if (stamps.isNotEmpty()) {
            nextAllowed = max(nextAllowed, stamps.last() + interval)
        }
    }

    suspend fun acquire(priority: Priority = Priority.INTERACTIVE) {
        val deferred = CompletableDeferred<Unit>()
        stateMutex.withLock {
            queue.add(QueuedRequest(priority.level, seqGen.incrementAndGet(), deferred))
            if (runnerJob == null || runnerJob?.isActive != true) {
                runnerJob = scope.launch { drainQueue() }
            }
        }
        deferred.await()
    }

    private suspend fun drainQueue() {
        while (true) {
            val next = stateMutex.withLock {
                if (queue.isEmpty()) {
                    runnerJob = null
                    return
                }
                queue.poll()
            } ?: return

            if (next.deferred.isCompleted) continue
            try {
                waitTurn(next.priority)
                next.deferred.complete(Unit)
            } catch (e: LimiterException) {
                next.deferred.completeExceptionally(e)
            } catch (t: Throwable) {
                next.deferred.completeExceptionally(t)
            }
        }
    }

    private suspend fun waitTurn(priorityLevel: Int) {
        while (true) {
            val sleepSeconds: Double? = stateMutex.withLock {
                val now = clock()
                prune(now)
                if (pausedUntil > now) {
                    throw PausedException(pausedUntil, now)
                }
                if (stamps.size >= budget) {
                    throw BudgetExhaustedException(3600.0 - (now - stamps.first()))
                }
                val remaining = budget - stamps.size
                if (priorityLevel == Priority.WATCHER.level && remaining <= budget * WATCHER_RESERVE) {
                    throw BudgetLowException()
                }
                val delayS = nextAllowed - now
                if (delayS <= 0.0) {
                    stamps.addLast(now)
                    val factor = 1.0 + jitter * (2.0 * rng() - 1.0)
                    nextAllowed = now + interval * factor
                    null
                } else {
                    delayS
                }
            }
            if (sleepSeconds == null) return
            sleepFn(sleepSeconds)
        }
    }
}
