import Foundation
import RcComposePlayerSwiftUI

/// A document that was loaded, with all that belongs to showing it. Each load makes a new one, so
/// nothing of a document with other bytes reaches it.
@MainActor
final class LoadedDocument {
  /// The `generation` of the load that it came from.
  let generation: Int
  let data: Data
  /// The player skips an update with the bytes and the controller it already has: a document on
  /// screen plays on when its bytes are loaded again, and rejected ones need another controller.
  /// Other bytes do too: the player before still watches the values of the old one.
  let controller: RemoteComposePlayerController
  /// What the player was last built with.
  var configuration: RemoteComposePlayerConfiguration
  var isRejected = false
  /// Of `controller`.
  var hostValues: HostValueOverrides
  var playbackFailures = PlaybackFailures()

  init(
    generation: Int, data: Data, configuration: RemoteComposePlayerConfiguration,
    replacing previous: LoadedDocument?
  ) {
    self.generation = generation
    self.configuration = configuration
    if let previous, !previous.isRejected, previous.data == data {
      // The same bytes, once in memory.
      self.data = previous.data
      controller = previous.controller
      hostValues = previous.hostValues
    } else {
      self.data = data
      controller = RemoteComposePlayerController()
      hostValues = HostValueOverrides()
    }
  }
}
