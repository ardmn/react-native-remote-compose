import Foundation
import RcComposePlayerSwiftUI

/// A document that was loaded, with all that belongs to showing it. Each load makes a new one, so
/// nothing of an earlier document reaches it.
@MainActor
final class LoadedDocument {
  /// The `generation` of the load that it came from.
  let generation: Int
  let data: Data
  /// Its own: the player skips an update with the bytes and the controller it already has, even if
  /// it rejected them.
  let controller = RemoteComposePlayerController()
  /// What the player was last built with.
  var configuration: RemoteComposePlayerConfiguration
  var isRejected = false
  var hostValues = HostValueOverrides()
  var playbackFailures = PlaybackFailures()

  init(generation: Int, data: Data, configuration: RemoteComposePlayerConfiguration) {
    self.generation = generation
    self.data = data
    self.configuration = configuration
  }
}
