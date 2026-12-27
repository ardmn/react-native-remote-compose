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

  /// The props last applied; the shown (or loading) document was requested with them.
  private var committedProps: HostViewProps?
  /// The last document loaded, on screen or rejected by the player.
  private var document: LoadedDocument?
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

  /// Applies a new set of props: loads a new source, and otherwise passes what changed to the
  /// document.
  @objc public func update(_ newProps: RemoteComposeProps) {
    let props = HostViewProps(newProps)
    let previous = committedProps
    committedProps = props
    guard props.source == previous?.source else {
      load(props.source)
      return
    }
    guard let document else { return }
    var configuration = props.configuration
    if document.generation != generation {
      // `lenient` is for the document of the latest load, which has not ended or has failed; the
      // theme is also for the one on screen.
      configuration.compatibility = document.configuration.compatibility
    }
    let wasRejected = document.isRejected
    let changes =
      wasRejected
        ? configuration.compatibility != document.configuration.compatibility
        : configuration != document.configuration
    if changes {
      // Theme and compatibility are fixed when the player is built: build it again. The controller
      // keeps the host values.
      document.configuration = configuration
      let decodeMs = build(document)
      if wasRejected {
        finishShowing(document, loadMs: 0, decodeMs: decodeMs, values: props.namedValues)
        return
      }
    }
    let previousValues = previous?.namedValues ?? []
    if props.namedValues != previousValues {
      applyHostValues(props.namedValues, previous: previousValues, to: document)
    }
  }

  @objc public func prepareForRecycle() {
    cancelLoad()
    removePlayer()
    committedProps = nil
  }

  // MARK: - Loading

  private func cancelLoad() {
    loadTask?.cancel()
    generation += 1
  }

  private func load(_ source: DocumentSource?) {
    cancelLoad()
    let current = generation
    guard let source else {
      removePlayer()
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
    guard loaded == generation, let props = committedProps else { return }
    switch result {
    case let .success(data):
      let document = LoadedDocument(
        generation: loaded, data: data, configuration: props.configuration
      )
      self.document = document
      let decodeMs = build(document)
      finishShowing(document, loadMs: loadMs, decodeMs: decodeMs, values: props.namedValues)
    case let .failure(error as RemoteComposeJson.UnsupportedError):
      emitError(.unsupported, error.localizedDescription)
    case let .failure(error):
      emitError(.load, error.localizedDescription)
    }
  }

  /// Builds the player for `document`. On iOS the player decodes and validates inside its controller
  /// factory, which runs on the main thread; returns that cost in milliseconds.
  private func build(_ document: LoadedDocument) -> Double {
    document.isRejected = false
    let start = DispatchTime.now().uptimeNanoseconds
    let onEvent: (RemoteComposePlayerEvent) -> Void = { [weak self] event in
      guard let self else { return }
      if let action = ActionEvents.make(event) {
        onAction?(action)
      }
      if let error = document.playbackFailures.error(for: event) {
        onError?(error)
      }
    }
    let onError: (RemoteComposePlayerError) -> Void = { [weak self] error in
      guard let self, self.document === document else { return }
      document.isRejected = true
      emitError(.document, error.localizedDescription)
    }
    if let player = playerViewController {
      player.update(
        data: document.data, controller: document.controller,
        configuration: document.configuration, onEvent: onEvent, onError: onError
      )
    } else {
      attach(
        RemoteComposePlayerViewController(
          data: document.data, controller: document.controller,
          configuration: document.configuration, onEvent: onEvent, onError: onError
        )
      )
    }
    // Loading the controller's view builds the Compose content synchronously, so a document the
    // player rejects has reported it by the time this returns.
    playerViewController?.loadViewIfNeeded()
    return Self.milliseconds(since: start)
  }

  /// Gives a document that was not shown before its host values, and tells JS that it loaded,
  /// unless the player rejected it.
  private func finishShowing(
    _ document: LoadedDocument, loadMs: Double, decodeMs: Double, values: [HostValue]
  ) {
    guard !document.isRejected else { return }
    applyHostValues(values, previous: [], to: document)
    onLoad?(
      RemoteComposeLoadEvent(
        byteLength: Int32(clamping: document.data.count),
        loadMs: loadMs,
        decodeMs: decodeMs,
        namedValues: document.controller.names.map(UserDomain.unqualify).sorted()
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
    document = nil
    guard let player = playerViewController else { return }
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

  /// Writes the host values and reports the ones whose declared type they cannot drive, unless the
  /// `previous` values had the same error.
  private func applyHostValues(
    _ values: [HostValue], previous: [HostValue], to document: LoadedDocument
  ) {
    guard !document.isRejected else { return }
    let mismatches = document.hostValues.apply(values, to: document.controller)
    for mismatch in mismatches
      where !previous.contains(where: { $0.name == mismatch.name && $0.type == mismatch.type })
    {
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
