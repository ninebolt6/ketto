package net.ninebolt.ketto.application.fixtures

import net.ninebolt.ketto.application.port.Cancellation
import net.ninebolt.ketto.application.port.SchedulerPort

class FakeScheduler : SchedulerPort {
    class Timer(
        val delay: Long,
        val period: Long,
        private val action: (Cancellation, Int) -> Unit,
    ) : Cancellation {
        var cancelled = false
            private set

        private var runs = 0

        override fun cancel() {
            cancelled = true
        }

        fun run() = action(this, runs++)
    }

    class OneShot(val delayTicks: Long, val action: () -> Unit) : Cancellation {
        var cancelled = false
            private set

        override fun cancel() {
            cancelled = true
        }

        fun run() {
            if (!cancelled) action()
        }
    }

    val timers = mutableListOf<Timer>()
    val oneShots = mutableListOf<OneShot>()

    override fun schedule(delayTicks: Long, action: () -> Unit): Cancellation = OneShot(delayTicks, action).also {
        oneShots += it
    }

    override fun repeat(
        initialDelayTicks: Long,
        periodTicks: Long,
        action: (Cancellation, Int) -> Unit,
    ): Cancellation = Timer(initialDelayTicks, periodTicks, action).also { timers += it }

    fun tick(times: Int = 1) {
        repeat(times) { timers.lastOrNull()?.run() }
    }

    fun runOneShots() {
        val pending = oneShots.toList()
        oneShots.clear()
        pending.forEach { it.run() }
    }
}
