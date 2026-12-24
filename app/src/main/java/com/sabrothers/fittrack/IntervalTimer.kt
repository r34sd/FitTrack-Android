package com.sabrothers.fittrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Interval (HIIT) timer: alternates work and rest phases for a number of rounds.
 * Time is kept against the clock, so it stays right after the app is backgrounded.
 */
class IntervalTimer(
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onPhase: () -> Unit = { app.buzz() },
) {
    var workSec by mutableIntStateOf(40)
        private set
    var restSec by mutableIntStateOf(20)
        private set
    var rounds by mutableIntStateOf(8)
        private set
    var running by mutableStateOf(false)
        private set
    var started by mutableStateOf(false)
        private set
    var isWork by mutableStateOf(true)
        private set
    var round by mutableIntStateOf(1)
        private set
    var remaining by mutableIntStateOf(40)
        private set
    var finished by mutableStateOf(false)
        private set
    var logged by mutableStateOf(false)

    private var phaseEnd = 0L
    private var ticker: Job? = null

    val totalSec get() = workSec * rounds + restSec * (rounds - 1)
    val totalMinutes get() = maxOf(1, (totalSec + 59) / 60)
    val phaseTotal get() = if (isWork) workSec else restSec

    fun configure(work: Int = workSec, rest: Int = restSec, rounds: Int = this.rounds) {
        if (started) return
        workSec = work.coerceIn(5, 600)
        restSec = rest.coerceIn(0, 600)
        this.rounds = rounds.coerceIn(1, 50)
        remaining = workSec
    }

    fun toggle() {
        if (finished) reset()
        started = true
        if (running) {
            tick()
            running = false
            ticker?.cancel()
        } else {
            running = true
            phaseEnd = clock() + remaining * 1000L
            ticker?.cancel()
            ticker = scope.launch {
                while (running) { delay(200); tick() }
            }
        }
    }

    fun reset() {
        ticker?.cancel()
        running = false; started = false; finished = false; logged = false
        isWork = true; round = 1; remaining = workSec
    }

    fun skip() = advance(clock())

    fun tick() {
        val now = clock()
        // Catch up on any phases that ended while the app was in the background.
        while (running && phaseEnd <= now) advance(phaseEnd)
        if (running) remaining = ((phaseEnd - now + 999) / 1000).toInt()
    }

    private fun advance(boundary: Long) {
        if (finished) return
        if (isWork && restSec > 0 && round < rounds) {
            isWork = false
            remaining = restSec
        } else if (round < rounds) {
            round++
            isWork = true
            remaining = workSec
        } else {
            remaining = 0
            running = false
            finished = true
        }
        phaseEnd = boundary + remaining * 1000L
        onPhase()
    }
}
