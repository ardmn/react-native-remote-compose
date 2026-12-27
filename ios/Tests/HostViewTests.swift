@testable import RemoteCompose
import XCTest

/// The view with the real player: which document the props reach, and what JS hears of it.
@MainActor
final class HostViewTests: XCTestCase {
  /// Documents with one variable, `USER:value`, and an empty column. Made by
  /// `tools/remote-compose-json` from `{"variable": {"name": "value", "vtype": …, "export": true}}`.
  private enum Document: String {
    // swiftlint:disable line_length
    case number =
      "AASMAAEAAAABAAAAAAAAAAMABQAEAAAAZAAGAAQAAABkABsABAAAAAKJAAAAKgAAAAEAAAAKVVNFUjp2YWx1ZVAAAAAqP4AAAMj////+zP////3/////AAAAAQAAAAQAAAAAEAAAAAF/wAAAQwAAAAF/wAAAyf////zW1tY="
    case text =
      "AASMAAEAAAABAAAAAAAAAAMABQAEAAAAZAAGAAQAAABkABsABAAAAAJmAAAAKgAAAANvbmWJAAAAKgAAAAAAAAAKVVNFUjp2YWx1Zcj////+zP////3/////AAAAAQAAAAQAAAAAEAAAAAF/wAAAQwAAAAF/wAAAyf////zW1tY="
    /// `number` with a shader that nothing paints with and Skia does not accept: a `TextData` and a
    /// `ShaderData`, put before the layout with rc-players' `RcDocumentCodec`. Only `lenient` shows it.
    case needsLenient =
      "AASMAAEAAAABAAAAAAAAAAMABQAEAAAAZAAGAAQAAABkABsABAAAAAKJAAAAKgAAAAEAAAAKVVNFUjp2YWx1ZVAAAAAqP4AAAGYAAAAyAAAADG5vdCBhIHNoYWRlci0AAAAzAAAAMgAAAADI/////sz////9/////wAAAAEAAAAEAAAAABAAAAABf8AAAEMAAAABf8AAAMn////81tbW"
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
  private var errors: [RemoteComposeErrorEvent] = []
  private var loadEnded: XCTestExpectation?

  private func start() {
    view.onLoad = { [unowned self] event in
      loadedByteLengths.append(event.byteLength)
      loadEnded?.fulfill()
    }
    view.onError = { [unowned self] event in
      errors.append(event)
      loadEnded?.fulfill()
    }
  }

  private func update(
    _ document: Document, _ values: RemoteComposeNamedValue..., theme: RemoteComposeTheme = .light,
    lenient: Bool = false
  ) {
    view.update(
      RemoteComposeProps(
        documentBase64: document.rawValue, documentUri: "", documentHeaders: [], documentJson: "",
        namedValues: values, theme: theme, lenient: lenient
      )
    )
  }

  private func update(uri: String, theme: RemoteComposeTheme = .light, lenient: Bool = false) {
    view.update(
      RemoteComposeProps(
        documentBase64: "", documentUri: uri, documentHeaders: [], documentJson: "",
        namedValues: [], theme: theme, lenient: lenient
      )
    )
  }

  /// What the player built for the document on screen; it builds another one to start afresh.
  private var playerContent: UIViewController? {
    (view.subviews.first?.next as? UIViewController)?.children.first
  }

  /// The address of a new file with the document.
  private func uriOfCopy(of document: Document) throws -> String {
    let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try XCTUnwrap(Data(base64Encoded: document.rawValue)).write(to: file)
    addTeardownBlock { try FileManager.default.removeItem(at: file) }
    return file.absoluteString
  }

  /// Makes the change and waits for the end of the load it starts.
  private func load(_ change: () -> Void) async {
    let expectation = expectation(description: "onLoad or onError")
    // One event too many fails the test's own check; XCTest would end the whole run.
    expectation.assertForOverFulfill = false
    loadEnded = expectation
    change()
    await fulfillment(of: [expectation], timeout: 30)
    loadEnded = nil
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

  func testAWrongTypeIsReportedAgainOnlyAfterTheValueWasRight() async {
    let anotherText = RemoteComposeNamedValue(
      name: "value", valueType: .string, text: "three", number: 0
    )
    let other = RemoteComposeNamedValue(name: "other", valueType: .float, text: "", number: 1)
    start()
    await load { update(.number, text) }

    update(.number, text, other)
    update(.number, anotherText, other)
    XCTAssertEqual(errors.count, 1)

    update(.number, number)
    update(.number, text)
    XCTAssertEqual(errors.count, 2)
  }

  func testANewValueReachesTheShownDocument() async {
    start()
    await load { update(.number, number) }

    update(.number, text)

    XCTAssertEqual(errors.count, 1)
  }

  func testLenientDuringALoadLeavesTheDocumentOnScreenAlone() async {
    start()
    await load { update(.needsLenient, number, lenient: true) }

    await load {
      update(.text, text, lenient: true)
      update(.text, text, lenient: false)
    }

    XCTAssertEqual(errors, [])
    XCTAssertEqual(loadedByteLengths, [Document.needsLenient.byteLength, Document.text.byteLength])
  }

  func testLenientDuringALoadOfTheSameSourceAgainLeavesTheDocumentOnScreenAlone() async {
    start()
    await load { update(.needsLenient, number, lenient: true) }

    await load {
      update(.text, number, lenient: true)
      update(.needsLenient, number, lenient: true)
      update(.needsLenient, number, lenient: false)
      update(.needsLenient, number, lenient: true)
    }

    XCTAssertEqual(errors, [])
    XCTAssertEqual(
      loadedByteLengths, [Document.needsLenient.byteLength, Document.needsLenient.byteLength]
    )
  }

  func testLenientShowsARejectedDocumentAndGivesItItsValues() async {
    start()
    await load { update(.needsLenient, text) }
    XCTAssertEqual(errors.count, 1)
    XCTAssertEqual(loadedByteLengths, [])

    update(.needsLenient, text, theme: .dark)
    XCTAssertEqual(errors.count, 1)

    update(.needsLenient, text, theme: .dark, lenient: true)
    XCTAssertEqual(errors.count, 2, "a text for a number")
    XCTAssertEqual(loadedByteLengths, [Document.needsLenient.byteLength])
  }

  func testTheSameBrokenBytesFromAnotherSourceAreRejectedAgain() async throws {
    let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    addTeardownBlock { try FileManager.default.removeItem(at: directory) }
    start()

    for name in ["first.rc", "second.rc"] {
      let file = directory.appendingPathComponent(name)
      try Data("not a document".utf8).write(to: file)
      await load { update(uri: file.absoluteString) }
    }

    XCTAssertEqual(errors.map(\.code), [.document, .document])
    XCTAssertEqual(loadedByteLengths, [])
  }

  func testAFailedLoadLeavesTheRejectedDocumentBeforeItRejected() async {
    let missing = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    start()
    await load { update(.needsLenient, number) }

    await load { update(uri: missing.absoluteString, lenient: true) }
    update(uri: missing.absoluteString, theme: .dark, lenient: true)

    XCTAssertEqual(errors.map(\.code), [.document, .load])
    XCTAssertEqual(loadedByteLengths, [])
  }

  func testADocumentRejectedTogetherWithNewValuesReportsOnlyTheRejection() async {
    start()
    await load { update(.needsLenient, number, lenient: true) }

    update(.needsLenient, text, lenient: false)

    XCTAssertEqual(errors.count, 1)
    XCTAssertTrue(errors.first?.message.contains("not renderable") == true)
  }

  func testAWrongTypeAfterARequestForAnotherDocumentIsReported() async {
    let anotherText = RemoteComposeNamedValue(
      name: "value", valueType: .string, text: "three", number: 0
    )
    start()
    await load { update(.number, number) }

    // The values given with the source wait for its document; the next ones reach both.
    update(.text, text)
    XCTAssertEqual(errors, [])
    update(.text, anotherText)

    XCTAssertEqual(errors.count, 1)
  }

  func testADocumentShownAgainReportsItsWrongTypesAgain() async {
    start()
    await load { update(.needsLenient, text, lenient: true) }
    XCTAssertEqual(errors.count, 1)

    update(.needsLenient, text, lenient: false)
    XCTAssertEqual(errors.count, 2)
    update(.needsLenient, text, lenient: true)

    XCTAssertEqual(errors.count, 3)
    XCTAssertEqual(loadedByteLengths.count, 2)
  }

  func testTheSameBytesFromAnotherSourcePlayOn() async throws {
    let first = try uriOfCopy(of: .number)
    let second = try uriOfCopy(of: .number)
    start()
    await load { update(uri: first) }
    let playing = try XCTUnwrap(playerContent)

    await load { update(uri: second) }

    XCTAssertTrue(playerContent === playing)
    XCTAssertEqual(loadedByteLengths, [Document.number.byteLength, Document.number.byteLength])
  }

  func testOtherBytesGetAControllerOfTheirOwn() throws {
    func loaded(_ document: Document, replacing previous: LoadedDocument? = nil) throws
      -> LoadedDocument
    {
      try LoadedDocument(
        generation: 0, data: XCTUnwrap(Data(base64Encoded: document.rawValue)),
        configuration: .init(), replacing: previous
      )
    }
    let shown = try loaded(.number)

    XCTAssertTrue(try loaded(.number, replacing: shown).controller === shown.controller)
    XCTAssertFalse(try loaded(.text, replacing: shown).controller === shown.controller)
  }
}
