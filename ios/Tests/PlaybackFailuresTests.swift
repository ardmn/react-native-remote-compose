import RcComposePlayerSwiftUI
@testable import RemoteCompose
import XCTest

/// A frame the player could not draw whole reaches JS as one `onRemoteError` per document.
final class PlaybackFailuresTests: XCTestCase {
  private let failure = RemoteComposePlayerEvent.unsupported("PlaybackFailure(reason=too many)")

  func testAPlaybackFailureIsADocumentErrorWithThePlayersReason() throws {
    var failures = PlaybackFailures()

    let error = try XCTUnwrap(failures.error(for: failure))

    XCTAssertEqual(error.code, .document)
    XCTAssertEqual(
      error.message, "The document was drawn incompletely: PlaybackFailure(reason=too many)"
    )
  }

  func testAFailureRepeatedOnLaterFramesIsReportedOnce() {
    var failures = PlaybackFailures()

    XCTAssertNotNil(failures.error(for: failure))
    XCTAssertNil(failures.error(for: failure))
  }

  func testOtherEventsAreNotErrorsAndDoNotHideALaterFailure() {
    var failures = PlaybackFailures()

    XCTAssertNil(failures.error(for: .action(id: 1)))
    XCTAssertNil(failures.error(for: .debug(message: "trace", value: 1, flags: 0)))

    XCTAssertNotNil(failures.error(for: failure))
  }
}
