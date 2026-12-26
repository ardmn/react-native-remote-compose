package com.remotecompose

import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import com.remotecompose.contract.Theme
import ee.schimke.composeai.rcplayer.compose.RcTypefaceLoader
import ee.schimke.composeai.rcplayer.runtime.RcPlayerEvent
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every order of what can happen to a playing document: each shown document reports one failure. */
class PlaybackFailuresSpaceTest {
    private enum class Step { FAILURE, OTHER_FAILURE, ACTION, THEME_CHANGE, NEW_DOCUMENT }

    @Test
    fun `a shown document reports its first playback failure and no later one`() {
        val pairs = Step.entries.flatMap { first -> Step.entries.map { second -> listOf(first, second) } }
        val sequences = pairs.flatMap { pair -> Step.entries.map { third -> pair + third } }

        for (steps in sequences) {
            val firstFailures = steps.splitByDocument().mapNotNull { played -> played.firstOrNull { it in reasons } }

            assertEquals("$steps", firstFailures.map(::errorOf), reportedErrors(steps))
        }
    }

    private val reasons = mapOf(Step.FAILURE to "too many operations", Step.OTHER_FAILURE to "unknown shader")

    private fun errorOf(failure: Step) = ErrorEvent(
        code = ErrorCode.DOCUMENT,
        message = "The document was drawn incompletely: ${reasons.getValue(failure)}"
    )

    private fun List<Step>.splitByDocument(): List<List<Step>> = fold(listOf(emptyList())) { documents, step ->
        when (step) {
            Step.NEW_DOCUMENT -> documents.plusElement(emptyList())
            else -> documents.dropLast(1).plusElement(documents.last() + step)
        }
    }

    private fun reportedErrors(steps: List<Step>): List<ErrorEvent> {
        val content = PlayerContent(RcTypefaceLoader.Default)
        return steps.mapNotNull { step ->
            when (step) {
                Step.FAILURE, Step.OTHER_FAILURE ->
                    content.errorFor(RcPlayerEvent.PlaybackFailure(reasons.getValue(step)))

                Step.ACTION -> content.errorFor(RcPlayerEvent.HostAction(1))

                Step.THEME_CHANGE -> null.also { content.setTheme(Theme.DARK) }

                Step.NEW_DOCUMENT -> null.also { content.show(null) }
            }
        }
    }
}
