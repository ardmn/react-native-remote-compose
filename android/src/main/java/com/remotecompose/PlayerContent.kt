package com.remotecompose

import androidx.annotation.MainThread
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.remotecompose.contract.ContractEvent
import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.ErrorEvent
import com.remotecompose.contract.NamedValueType
import com.remotecompose.contract.Theme
import ee.schimke.composeai.rcplayer.compose.RcComposePlayer
import ee.schimke.composeai.rcplayer.compose.RcPlayerTheme
import ee.schimke.composeai.rcplayer.compose.RcTypefaceLoader
import ee.schimke.composeai.rcplayer.runtime.RcNamedValue
import ee.schimke.composeai.rcplayer.runtime.RcPlayerEvent

/**
 * What the player shows, as Compose state. Written on the main thread only (from the view's
 * commit and load completion), read by composition; the setters are the only way to change it.
 */
@Stable
internal class PlayerContent(private val typefaces: RcTypefaceLoader) {
    private var shown by mutableStateOf<ShownDocument?>(null)
    private var theme by mutableStateOf(RcPlayerTheme.System)
    private var playbackFailures = PlaybackFailures()

    /** The last loaded document, shown or refused. */
    private var loaded: PreparedDocument? = null

    /** Replaces the document with a newly loaded one, or with none. [update] shows it. */
    @MainThread
    fun load(prepared: PreparedDocument?) {
        playbackFailures = PlaybackFailures()
        loaded = prepared
        shown = null
    }

    /**
     * Applies [props] to the loaded document and returns the events to emit. The [previous] ones have
     * the same source; null right after [load], to show the document. While another document
     * [isLoading], `lenient` is for that one.
     */
    @MainThread
    fun update(previous: RemoteComposeProps?, props: RemoteComposeProps, isLoading: Boolean): List<ContractEvent> {
        val candidate = loaded ?: return emptyList()
        val shownBefore = shown
        val isChecked = previous == null || (props.lenient != previous.lenient && !isLoading)
        val refusal = if (isChecked) candidate.refusal(props.lenient) else null
        if (isChecked) shown = if (refusal == null) shownBefore ?: ShownDocument(candidate) else null

        val document = shown
        return when {
            refusal != null -> listOf(ErrorEvent(code = ErrorCode.DOCUMENT, message = refusal))
            document == null -> emptyList()
            shownBefore == null -> document.setHostValues(props.namedValues) + candidate.loadEvent()
            props.namedValues != previous?.namedValues -> document.setHostValues(props.namedValues)
            else -> emptyList()
        }
    }

    /** The error to emit for [event] of the shown document, or null: see [PlaybackFailures]. */
    @MainThread
    fun errorFor(event: RcPlayerEvent): ErrorEvent? = playbackFailures.errorFor(event)

    @MainThread
    fun setTheme(value: Theme) {
        theme =
            when (value) {
                Theme.SYSTEM -> RcPlayerTheme.System
                Theme.LIGHT -> RcPlayerTheme.Light
                Theme.DARK -> RcPlayerTheme.Dark
            }
    }

    @Composable
    fun Content(onEvent: (RcPlayerEvent) -> Unit) {
        val document = shown ?: return
        // The player keeps its state for an equal document, as on iOS: the same bytes play on.
        RcComposePlayer(
            document = document.prepared.document,
            modifier = Modifier.fillMaxSize(),
            theme = theme,
            namedValues = document.namedValues,
            onEvent = onEvent,
            typefaces = typefaces
        )
    }
}

/**
 * [prepared] on screen, with the host values it was last given. They are its own: the player of the
 * document before still watches the old ones, and throws on a value of another type.
 */
@Stable
private class ShownDocument(val prepared: PreparedDocument) {
    val namedValues = mutableStateMapOf<String, RcNamedValue>()

    /** The values of a wrong type among those it was last given, by name. */
    private var wrongTypes: Map<String, NamedValueType> = emptyMap()

    /**
     * Writes the values the document declares with a compatible type and returns an error for each
     * it declares with an incompatible type (the player would throw on those), unless the values it
     * was given before had the same error.
     */
    fun setHostValues(values: List<HostValue>): List<ErrorEvent> {
        val resolution = resolveHostValues(values, prepared.capabilities)
        namedValues.keys.retainAll(resolution.values.keys)
        for ((name, value) in resolution.values) {
            if (namedValues[name] != value) namedValues[name] = value
        }
        val mismatches = mutableMapOf<String, NamedValueType>()
        val errors = mutableListOf<ErrorEvent>()
        for (value in resolution.mismatches) {
            mismatches[value.name] = value.type
            if (wrongTypes[value.name] != value.type) errors += wrongTypeError(value)
        }
        wrongTypes = mismatches
        return errors
    }

    private fun wrongTypeError(value: HostValue) = ErrorEvent(
        code = ErrorCode.DOCUMENT,
        message = "Named value '${value.name}' (${value.type.wireValue}) does not match the document's type"
    )
}
