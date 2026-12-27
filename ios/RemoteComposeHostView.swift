import Foundation
import RcComposePlayerSwiftUI
import UIKit

/// The UIKit side of `RemoteComposeView`: loads a document off the main thread and hosts
/// rc-players' `RemoteComposePlayerViewController` (the Compose Multiplatform player).
///
/// **Threading.** The class is `@MainActor`, so the compiler confines all its state to the main
/// thread. Loading runs in a detached task that touches no view state and hands its result back to
/// the main actor, where a newer load (`generation`) discards an older one's result.
@objc(RemoteComposeHostView)
@MainActor
public final class RemoteComposeHostView: UIView {
  @objc public var onAction: ((RemoteComposeActionEvent) -> Void)?
  @objc public var onError: ((RemoteComposeErrorEvent) -> Void)?
  @objc public var onLoad: ((RemoteComposeLoadEvent) -> Void)?

  /// A document that was loaded and handed to the player.
  private struct Shown {
    let source: DocumentSource
    let data: Data
    let configuration: RemoteComposePlayerConfiguration
    let isRejected: Bool
  }

  /// The props last applied; the shown (or loading) document was requested with them.
  private var committedProps: HostViewProps?
  private var shown: Shown?

  private let playerController = RemoteComposePlayerController()
  private var hostValues = HostValueOverrides()
  /// Those of the shown document: a theme change rebuilds its player, not this.
  private var playbackFailures = PlaybackFailures()
  private var playerViewController: RemoteComposePlayerViewController?
  private var loadTask: Task<Void, Never>?
  /// Incremented by every load, so a finished load can tell whether it is still the latest.
  private var generation = 0

  override public init(frame: CGRect) {
    super.init(frame: frame)
    backgroundColor = .clear
  }

  @available(*, unavailable)
  required init?(coder _: NSCoder) {
    fatalError("init(coder:) is not supported")
  }

  // MARK: - Props

  /// Applies a new set of props: reloads when the source changed, rebuilds the player when only
  /// its configuration changed, and otherwise just writes the host values.
  @objc public func update(_ newProps: RemoteComposeProps) {
    let props = HostViewProps(newProps)
    let previous = committedProps
    committedProps = props
    if props.source != previous?.source {
      load(props)
      return
    }
    if let shown, props.configuration != shown.configuration {
      // Theme and compatibility are fixed when the player is built: rebuild it. The controller
      // keeps the host values.
      let decodeMs = install(shown.data, from: shown.source, configuration: props.configuration)
      // While another source loads, the props are for that one.
      if let decodeMs, shown.isRejected, shown.source == props.source {
        finishShowing(shown.data, loadMs: 0, decodeMs: decodeMs, values: props.namedValues)
        return
      }
    }
    if props.namedValues != previous?.namedValues {
      applyHostValues(props.namedValues)
    }
  }

  @objc public func prepareForRecycle() {
    loadTask?.cancel()
    generation += 1
    removePlayer()
    committedProps = nil
    shown = nil
  }

  // MARK: - Loading

  private func load(_ props: HostViewProps) {
    loadTask?.cancel()
    generation += 1
    let current = generation
    guard let source = props.source else {
      removePlayer()
      shown = nil
      return
    }
    loadTask = Task.detached(priority: .userInitiated) { [weak self] in
      let start = DispatchTime.now().uptimeNanoseconds
      let result: Result<Data, Error>
      do {
        result = try await .success(DocumentLoader.load(source))
      } catch is CancellationError {
        return
      } catch {
        result = .failure(error)
      }
      let loadMs = Self.milliseconds(since: start)
      await self?.finishLoad(result, generation: current, loadMs: loadMs)
    }
  }

  private func finishLoad(_ result: Result<Data, Error>, generation loaded: Int, loadMs: Double) {
    guard loaded == generation, let props = committedProps, let source = props.source
    else { return }
    switch result {
    case let .success(data):
      hostValues.clear(in: playerController)
      playbackFailures = PlaybackFailures()
      if let decodeMs = install(data, from: source, configuration: props.configuration) {
        finishShowing(data, loadMs: loadMs, decodeMs: decodeMs, values: props.namedValues)
      }
    case let .failure(error as RemoteComposeJson.UnsupportedError):
      emitError(.unsupported, error.localizedDescription)
    case let .failure(error):
      emitError(.load, error.localizedDescription)
    }
  }

  /// Builds the player. On iOS the player decodes and validates inside its controller factory,
  /// which runs on the main thread; returns that cost, or nil when the player rejected the document.
  private func install(
    _ data: Data, from source: DocumentSource, configuration: RemoteComposePlayerConfiguration
  ) -> Double? {
    let current = generation
    var rejected = false
    let start = DispatchTime.now().uptimeNanoseconds
    let onEvent: (RemoteComposePlayerEvent) -> Void = { [weak self] event in
      guard let self else { return }
      if let action = ActionEvents.make(event) {
        onAction?(action)
      }
      // The player drops events of content it has replaced; a load that failed left this one shown.
      if let error = playbackFailures.error(for: event) {
        onError?(error)
      }
    }
    let onError: (RemoteComposePlayerError) -> Void = { [weak self] error in
      guard let self, generation == current else { return }
      rejected = true
      emitError(.document, error.localizedDescription)
    }
    if let player = playerViewController {
      player.update(data: data, configuration: configuration, onEvent: onEvent, onError: onError)
    } else {
      attach(
        RemoteComposePlayerViewController(
          data: data, controller: playerController, configuration: configuration,
          onEvent: onEvent, onError: onError
        )
      )
    }
    // Loading the controller's view builds the Compose content synchronously, so a document the
    // player rejects has reported it by the time this returns.
    playerViewController?.loadViewIfNeeded()
    let decodeMs = Self.milliseconds(since: start)
    shown = Shown(
      source: source, data: data, configuration: configuration, isRejected: rejected
    )
    return rejected ? nil : decodeMs
  }

  /// Gives a document that was not shown before its host values, and tells JS that it loaded.
  private func finishShowing(_ data: Data, loadMs: Double, decodeMs: Double, values: [HostValue]) {
    applyHostValues(values)
    onLoad?(
      RemoteComposeLoadEvent(
        byteLength: Int32(clamping: data.count),
        loadMs: loadMs,
        decodeMs: decodeMs,
        namedValues: playerController.names.map(UserDomain.unqualify).sorted()
      )
    )
  }

  private func attach(_ player: RemoteComposePlayerViewController) {
    playerViewController = player
    player.view.frame = bounds
    player.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    player.view.backgroundColor = .clear
    addSubview(player.view)
    if let parent = parentViewController {
      parent.addChild(player)
      player.didMove(toParent: parent)
    }
  }

  private func removePlayer() {
    guard let player = playerViewController else { return }
    hostValues.clear(in: playerController)
    player.willMove(toParent: nil)
    player.view.removeFromSuperview()
    player.removeFromParent()
    playerViewController = nil
  }

  override public func didMoveToWindow() {
    super.didMoveToWindow()
    // Re-parent the controller once the view is in a hierarchy, so it gets lifecycle callbacks.
    guard let player = playerViewController, player.parent == nil, let parent = parentViewController
    else { return }
    parent.addChild(player)
    player.didMove(toParent: parent)
  }

  private var parentViewController: UIViewController? {
    sequence(first: next, next: { $0?.next }).lazy.compactMap { $0 as? UIViewController }.first
  }

  // MARK: - Named values and errors

  /// Writes the host values and reports the ones whose declared type they cannot drive.
  private func applyHostValues(_ values: [HostValue]) {
    guard let shown, !shown.isRejected else { return }
    for mismatch in hostValues.apply(values, to: playerController) {
      emitError(
        .document,
        "Named value '\(mismatch.name)' (\(mismatch.type.wireValue)) does not match the document's type"
      )
    }
  }

  private func emitError(_ code: RemoteComposeErrorCode, _ message: String) {
    onError?(RemoteComposeErrorEvent(code: code, message: message))
  }

  private nonisolated static func milliseconds(since start: UInt64) -> Double {
    Double(DispatchTime.now().uptimeNanoseconds - start) / 1_000_000
  }
}
