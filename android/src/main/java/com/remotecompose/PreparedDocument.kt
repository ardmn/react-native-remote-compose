package com.remotecompose

import android.content.Context
import android.os.SystemClock
import com.remotecompose.contract.ErrorCode
import com.remotecompose.contract.LoadEvent
import ee.schimke.composeai.rcplayer.compose.RcComposeSupportReport
import ee.schimke.composeai.rcplayer.compose.RcTypefaceLoader
import ee.schimke.composeai.rcplayer.compose.composeSupportReport
import ee.schimke.composeai.rcplayer.protocol.RcDocument
import ee.schimke.composeai.rcplayer.protocol.RcDocumentCodec
import ee.schimke.composeai.rcplayer.runtime.RcDocumentCapabilities
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A decoded document and what the player can draw of it. Immutable. */
internal class PreparedDocument(
    val document: RcDocument,
    val capabilities: RcDocumentCapabilities,
    private val support: SupportCheck,
    private val byteLength: Int,
    private val loadNanos: Long,
    private val decodeNanos: Long
) {
    /** Why the player refuses the document, or null when it can be shown with [lenient]. */
    fun refusal(lenient: Boolean): String? = support.refusal(lenient)

    fun loadEvent(): LoadEvent = LoadEvent(
        byteLength = byteLength,
        loadMs = loadNanos / NANOS_PER_MILLI,
        decodeMs = decodeNanos / NANOS_PER_MILLI,
        namedValues = capabilities.namedValues.keys.map(UserDomain::unqualify).sorted()
    )

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000.0
    }
}

/**
 * The player's answers for a document, with `lenient` and without. Made off the main thread, as
 * part of decoding: a refusal lists every operation of [report] that cannot be drawn.
 */
internal class SupportCheck(report: RcComposeSupportReport) {
    private val strictRefusal = report.refusal(lenient = false)
    private val lenientRefusal = report.refusal(lenient = true)

    fun refusal(lenient: Boolean): String? = if (lenient) lenientRefusal else strictRefusal
}

private fun RcComposeSupportReport.refusal(lenient: Boolean): String? = try {
    requireRenderable(lenient)
    null
} catch (e: IllegalArgumentException) {
    e.message.orEmpty()
}

/** A failure reported to JS with the [code] the spec gives it. */
internal class RemoteComposeException(val code: ErrorCode, message: String, cause: Throwable? = null) :
    Exception(message, cause)

/**
 * Loads and decodes [source] off the main thread. Touches no view state, so the caller decides on
 * which thread the result is used. Throws [RemoteComposeException]; cancellation is
 * propagated unchanged.
 */
internal suspend fun prepareDocument(
    context: Context,
    source: DocumentSource,
    typefaces: RcTypefaceLoader
): PreparedDocument {
    val loadStart = SystemClock.elapsedRealtimeNanos()
    val bytes = stage(ErrorCode.LOAD) { DocumentLoader.load(context, source) }
    val decodeStart = SystemClock.elapsedRealtimeNanos()
    return stage(ErrorCode.DOCUMENT) {
        withContext(Dispatchers.Default) {
            val document = RcDocumentCodec.decode(bytes)
            PreparedDocument(
                document = document,
                capabilities = RcDocumentCapabilities.of(document),
                support = SupportCheck(document.composeSupportReport(availableFontFamilies = typefaces.families)),
                byteLength = bytes.size,
                loadNanos = decodeStart - loadStart,
                decodeNanos = SystemClock.elapsedRealtimeNanos() - decodeStart
            )
        }
    }
}

private suspend fun <T> stage(code: ErrorCode, block: suspend () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
    // Every failure of a stage, whatever AndroidX or rc-players throws, reaches JS as that stage's code.
    throw RemoteComposeException(code, e.message ?: e.toString(), e)
}
