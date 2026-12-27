@testable import RemoteCompose
import XCTest

/// The view with the real player: which document the props reach, and what JS hears of it.
@MainActor
final class HostViewTests: XCTestCase {
  /// Two documents with one variable, `USER:value`: a float in one, a string in the other. Made by
  /// `tools/remote-compose-json` from `{"variable": {"name": "value", "vtype": …, "export": true}}`
  /// and an empty column.
  private enum Document: String {
    // swiftlint:disable line_length
    case number =
      "AASMAAEAAAABAAAAAAAAAAMABQAEAAAAZAAGAAQAAABkABsABAAAAAKJAAAAKgAAAAEAAAAKVVNFUjp2YWx1ZVAAAAAqP4AAAMj////+zP////3/////AAAAAQAAAAQAAAAAEAAAAAF/wAAAQwAAAAF/wAAAyf////zW1tY="
    case text =
      "AASMAAEAAAABAAAAAAAAAAMABQAEAAAAZAAGAAQAAABkABsABAAAAAJmAAAAKgAAAANvbmWJAAAAKgAAAAAAAAAKVVNFUjp2YWx1Zcj////+zP////3/////AAAAAQAAAAQAAAAAEAAAAAF/wAAAQwAAAAF/wAAAyf////zW1tY="
    // swiftlint:enable line_length

    var byteLength: Int32 {
      Int32(Data(base64Encoded: rawValue)?.count ?? 0)
    }
  }

  private let number = RemoteComposeNamedValue(
    name: "value", valueType: .float, text: "", number: 2
  )
  private let text = RemoteComposeNamedValue(
    name: "value", valueType: .string, text: "two", number: 0
  )

  private let view = RemoteComposeHostView(frame: CGRect(x: 0, y: 0, width: 100, height: 100))
  private var loadedByteLengths: [Int32] = []
  private var errors: [String] = []
  private var loaded: XCTestExpectation?

  private func start() {
    view.onLoad = { [unowned self] event in
      loadedByteLengths.append(event.byteLength)
      loaded?.fulfill()
    }
    view.onError = { [unowned self] event in errors.append(event.message) }
  }

  private func update(
    _ document: Document, _ value: RemoteComposeNamedValue, theme: RemoteComposeTheme = .light,
    lenient: Bool = false
  ) {
    view.update(
      RemoteComposeProps(
        documentBase64: document.rawValue, documentUri: "", documentHeaders: [], documentJson: "",
        namedValues: [value], theme: theme, lenient: lenient
      )
    )
  }

  /// Makes the change and waits for the load it starts.
  private func load(_ change: () -> Void) async {
    let expectation = expectation(description: "onLoad")
    // One event too many fails the test's own check; XCTest would end the whole run.
    expectation.assertForOverFulfill = false
    loaded = expectation
    change()
    await fulfillment(of: [expectation], timeout: 30)
    loaded = nil
  }

  func testANewConfigurationDuringALoadGivesTheOldDocumentNoneOfTheNewValues() async {
    start()
    await load { update(.number, number) }

    // The load cannot end between the two: it hands its result to this actor.
    await load {
      update(.text, text)
      update(.text, text, theme: .dark, lenient: true)
    }

    XCTAssertEqual(errors, [])
    XCTAssertEqual(loadedByteLengths, [Document.number.byteLength, Document.text.byteLength])
  }

  func testAValueOfTheWrongTypeIsReportedOnceForAsLongAsItDoesNotChange() async {
    start()
    await load { update(.number, text) }
    XCTAssertEqual(errors.count, 1)

    update(.number, text, theme: .dark)
    update(.number, text, theme: .dark, lenient: true)

    XCTAssertEqual(errors.count, 1)
    XCTAssertEqual(loadedByteLengths, [Document.number.byteLength])
  }

  func testANewValueReachesTheShownDocument() async {
    start()
    await load { update(.number, number) }

    update(.number, text)

    XCTAssertEqual(errors.count, 1)
  }
}
