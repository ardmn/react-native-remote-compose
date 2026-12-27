import RcComposePlayerSwiftUI

/// Turns the player's failures to draw a whole frame into one `onRemoteError` per load: create
/// one for each document that is loaded.
struct PlaybackFailures {
  /// The player repeats a failure on every frame; only the first one is reported.
  private var reported = false

  /// The error to emit for `event`, or nil for any other event and for a repeated failure.
  /// rc-players' Swift API has no case for a playback failure: it arrives as `unsupported`, with the
  /// Kotlin event's text.
  mutating func error(for event: RemoteComposePlayerEvent) -> RemoteComposeErrorEvent? {
    guard case let .unsupported(description) = event, !reported else { return nil }
    reported = true
    return RemoteComposeErrorEvent(
      code: .document, message: "The document was drawn incompletely: \(description)"
    )
  }
}
