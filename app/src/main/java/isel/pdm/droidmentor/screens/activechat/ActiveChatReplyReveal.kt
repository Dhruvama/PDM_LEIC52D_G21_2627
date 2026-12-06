package isel.pdm.droidmentor.screens.activechat

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds


/** Time between two steps of the reveal of a new reply. */
internal val REVEAL_STEP: Duration = 30.milliseconds

/**
 * Longest the reveal takes to catch up with what has arrived: more text waiting to be
 * shown shows more characters per step, so the user never waits long for text that has
 * already arrived.
 */
internal val REVEAL_MAX_DURATION: Duration = 3.seconds

/** Fewest characters shown per step, so short replies are not revealed too slowly. */
internal const val REVEAL_MIN_CHARS_PER_STEP = 2

/** Most steps the reveal takes to show what is waiting (see [REVEAL_MAX_DURATION]). */
private val MAX_STEPS = (REVEAL_MAX_DURATION / REVEAL_STEP).toInt()

/**
 * How much of the reply the reveal targets: the [length] arrived so far, and whether the reply
 * is [complete] (no more will arrive).
 */
internal data class RevealTarget(val length: Int, val complete: Boolean)

/** How fast the reveal goes: [charsPerStep], set when [forLength] characters had arrived. */
private data class RevealPace(val forLength: Int, val charsPerStep: Int)

/**
 * The pace that shows what is waiting, with [arrived] characters arrived and [visible] shown,
 * in at most [MAX_STEPS] steps, and never slower than [REVEAL_MIN_CHARS_PER_STEP].
 */
private fun revealPaceFor(arrived: Int, visible: Int): RevealPace {
    val waiting = arrived - visible
    val charsPerStep = (waiting + MAX_STEPS - 1) / MAX_STEPS   // rounded up
    return RevealPace(forLength = arrived, charsPerStep = maxOf(REVEAL_MIN_CHARS_PER_STEP, charsPerStep))
}

/**
 * Keeps [target] up to date with the [arrived] lengths (never going back), and marks it
 * complete once [arrived] completes.
 */
private suspend fun followArrivals(arrived: Flow<Int>, target: MutableStateFlow<RevealTarget>) {
    arrived.collect { length -> target.update { it.copy(length = maxOf(it.length, length)) } }
    target.update { it.copy(complete = true) }
}

/** How much of the reply the reveal shows ([visible] characters), and how fast it goes. */
private data class RevealState(val visible: Int, val pace: RevealPace) {

    /**
     * The state after one step towards showing [arrived] characters. The pace is set again
     * if more has arrived since it was set.
     */
    fun stepTowards(arrived: Int): RevealState {
        val newPace = if (arrived != pace.forLength) revealPaceFor(arrived, visible) else pace
        return RevealState(
            visible = minOf(arrived, visible + newPace.charsPerStep),
            pace = newPace,
        )
    }
}

/**
 * The arrived length, once it is more than [visible]; or `null` if the reply is whole and all
 * of it is visible.
 */
private suspend fun StateFlow<RevealTarget>.awaitMoreThan(visible: Int): Int? {
    val current = first { it.length > visible || it.complete }
    return current.length.takeIf { it > visible }
}

/**
 * How many characters of a reply are visible at each step of its reveal, one step every
 * [REVEAL_STEP], following the [arrived] lengths of the reply (growing, as it arrives in
 * pieces). Completes once the reply is whole and all of it is visible.
 *
 * Whenever more arrives, the pace is set so that what is waiting takes at most
 * [REVEAL_MAX_DURATION] to show (see [revealPaceFor]). A reply that arrives whole is thus revealed in
 * at most that time.
 *
 * @param initiallyVisible How many characters are visible before the first step.
 */
internal fun revealedLengths(arrived: Flow<Int>, initiallyVisible: Int = 0): Flow<Int> = channelFlow {
    val target = MutableStateFlow(RevealTarget(initiallyVisible, complete = false))
    launch { followArrivals(arrived, target) }

    var reveal = RevealState(
        visible = initiallyVisible,
        pace = RevealPace(forLength = initiallyVisible, charsPerStep = REVEAL_MIN_CHARS_PER_STEP),
    )
    while (true) {
        val arrivedLength = target.awaitMoreThan(reveal.visible) ?: break
        reveal = reveal.stepTowards(arrivedLength)
        send(reveal.visible)
        if (reveal.visible < arrivedLength) delay(REVEAL_STEP)
    }
}