import Foundation
import RcComposePlayerSwiftUI

/// A document that was loaded, with all that belongs to showing it. Each load makes a new one, so
/// nothing of an earlier document reaches it.
@MainActor
final class LoadedDocument {
  let data: Data
  /// Its own: the player skips an update with the bytes and the controller it already has, even if
  /// it rejected them.
  let controller = RemoteComposePlayerController()
  /// What the player was last built with.
  var configuration: RemoteComposePlayerConfiguration
  var isRejected = false
  var hostValues = HostValueOverrides()
  var playbackFailures = PlaybackFailures()

  init(data: Data, configuration: RemoteComposePlayerConfiguration) {
    self.data = data
    self.configuration = configuration
  }
}
