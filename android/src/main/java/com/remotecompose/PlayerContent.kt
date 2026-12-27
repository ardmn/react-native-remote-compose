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
    private var document by mutableStateOf<PreparedDocument?>(null)
    private var theme by mutableStateOf(RcPlayerTheme.System)
    private val namedValues = mutableStateMapOf<String, RcNamedValue>()
    private var playbackFailures = PlaybackFailures()

    /** The last loaded document, shown or refused. */
    private var loaded: PreparedDocument? = null

    /** Replaces the document with a newly loaded one, or with none. [check] shows it. */
    @MainThread
    fun load(prepared: PreparedDocument?) {
        namedValues.clear()
        playbackFailures = PlaybackFailures()
        loaded = prepared
        document = null
    }

    /**
     * Applies [props], which have the source of the [previous] ones, and returns the events to emit.
     * While a document [isLoading], `lenient` is for that one.
     */
    @MainThread
    fun update(previous: RemoteComposeProps, props: RemoteComposeProps, isLoading: Boolean): List<ContractEvent> {
        val wasShown = document != null
        val isCheckNeeded = props.lenient != previous.lenient && !isLoading
        val events = if (isCheckNeeded) check(props) else emptyList()
        // A document that the check has just shown has its values already, and a refused one takes none.
        val areValuesNew = wasShown && props.namedValues != previous.namedValues
        return if (areValuesNew) events + setHostValues(props.namedValues) else events
    }

    /**
     * Shows the loaded document, or nothing when the player refuses it, and returns the events to
     * emit: why it was refused, or that it loaded, unless it is shown already.
     */
    @MainThread
    fun check(props: RemoteComposeProps): List<ContractEvent> {
        val candidate = loaded ?: return emptyList()
        val refusal = candidate.refusal(props.lenient)
        val wasShown = document != null
        document = candidate.takeIf { refusal == null }
        return when {
            refusal != null -> listOf(ErrorEvent(code = ErrorCode.DOCUMENT, message = refusal))
            wasShown -> emptyList()
            else -> setHostValues(props.namedValues) + candidate.loadEvent()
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

    /**
     * Writes the host values the shown document declares with a compatible type and returns an
     * error for each it declares with an incompatible type (the player would throw on those).
     */
    @MainThread
    fun setHostValues(values: List<HostValue>): List<ErrorEvent> {
        val capabilities = document?.capabilities ?: return emptyList()
        val resolution = resolveHostValues(values, capabilities)
        namedValues.keys.retainAll(resolution.values.keys)
        for ((name, value) in resolution.values) {
            if (namedValues[name] != value) namedValues[name] = value
        }
        return resolution.mismatches.map { value ->
            ErrorEvent(
                code = ErrorCode.DOCUMENT,
                message = "Named value '${value.name}' (${value.type.wireValue}) does not match the document's type"
            )
        }
    }

    @Composable
    fun Content(onEvent: (RcPlayerEvent) -> Unit) {
        val shown = document ?: return
        RcComposePlayer(
            document = shown.document,
            modifier = Modifier.fillMaxSize(),
            theme = theme,
            namedValues = namedValues,
            onEvent = onEvent,
            typefaces = typefaces
        )
    }
}
