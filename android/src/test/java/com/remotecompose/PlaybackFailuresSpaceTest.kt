package com.remotecompose

import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import ee.schimke.composeai.rcplayer.runtime.RcPlayerEvent
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

private const val REASON_A = "unsupported operation"
private const val REASON_B = "missing bitmap"
private const val EMPTY_REASON = ""
private const val MESSAGE_PREFIX = "The document was drawn incompletely: "
private const val EXHAUSTIVE_MAX_LENGTH = 4
private const val RANDOM_MIN_LENGTH = EXHAUSTIVE_MAX_LENGTH + 1
private const val RANDOM_MAX_LENGTH = 40
private const val RANDOM_SEQUENCE_COUNT = 300
private const val RANDOM_SEED = 20261226

class PlaybackFailuresSpaceTest {
    @Test
    fun `each shown document reports only its first playback failure in every short sequence`() {
        val sequences = sequencesUpTo(maxLength = EXHAUSTIVE_MAX_LENGTH)

        sequences.forEach(::assertOneErrorPerShownDocument)
    }

    @Test
    fun `each shown document reports only its first playback failure in long random sequences`() {
        val sequences = randomSequences(random = Random(seed = RANDOM_SEED))

        sequences.forEach(::assertOneErrorPerShownDocument)
    }

    private enum class Step(val failureReason: String? = null) {
        FAILURE_A(failureReason = REASON_A),
        FAILURE_B(failureReason = REASON_B),
        FAILURE_EMPTY(failureReason = EMPTY_REASON),
        HOST_ACTION,
        DEBUG_MESSAGE,
        DOCUMENT_CHANGE
    }

    private fun assertOneErrorPerShownDocument(steps: List<Step>) =
        assertEquals("steps: ${steps.joinToString()}", expectedErrors(steps = steps), actualErrors(steps = steps))

    // A failure is reported when no other failure precedes it since the last document change.
    private fun expectedErrors(steps: List<Step>): List<ErrorEvent?> = steps.mapIndexed { index, step ->
        step.failureReason
            ?.takeIf {
                steps
                    .take(n = index)
                    .takeLastWhile { it != Step.DOCUMENT_CHANGE }
                    .all { it.failureReason == null }
            }?.let { reason -> ErrorEvent(code = ErrorCode.DOCUMENT, message = MESSAGE_PREFIX + reason) }
    }

    private fun actualErrors(steps: List<Step>): List<ErrorEvent?> =
        PlaybackFailures().let { failures -> steps.map { step -> play(step = step, failures = failures) } }

    private fun play(step: Step, failures: PlaybackFailures): ErrorEvent? = when (step) {
        Step.FAILURE_A, Step.FAILURE_B, Step.FAILURE_EMPTY ->
            failures.errorFor(
                event = RcPlayerEvent.PlaybackFailure(reason = requireNotNull(step.failureReason))
            )

        Step.HOST_ACTION -> failures.errorFor(event = RcPlayerEvent.HostAction(1))

        Step.DEBUG_MESSAGE ->
            failures.errorFor(event = RcPlayerEvent.DebugMessage(message = "trace", value = 1f, flags = 0))

        Step.DOCUMENT_CHANGE -> null.also { failures.documentChanged() }
    }

    private fun sequencesUpTo(maxLength: Int): List<List<Step>> =
        generateSequence(listOf(emptyList<Step>())) { shorter ->
            shorter.flatMap { prefix -> Step.entries.map { prefix + it } }
        }.drop(n = 1)
            .take(n = maxLength)
            .flatten()
            .toList()

    private fun randomSequences(random: Random): List<List<Step>> = List(size = RANDOM_SEQUENCE_COUNT) {
        val length = random.nextInt(from = RANDOM_MIN_LENGTH, until = RANDOM_MAX_LENGTH + 1)
        List(size = length) { Step.entries.random(random = random) }
    }
}
