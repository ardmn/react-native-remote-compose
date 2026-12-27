@testable import RemoteCompose
import XCTest

/// Host values arrive from JS typed as the app gave them.
final class HostValueTests: XCTestCase {
  private func wire(_ type: RemoteComposeNamedValueType, text: String = "", number: Double = 0)
    -> RemoteComposeNamedValue
  {
    RemoteComposeNamedValue(name: "v", valueType: type, text: text, number: number)
  }

  func testEveryWireTypeBecomesTheHostValueOfThatType() {
    let types: [RemoteComposeNamedValueType] = [.float, .int, .boolean, .string, .color]
    XCTAssertEqual(types.map { HostValue(wire($0)).type }, types)
  }

  func testValuesKeepWhatTheAppGave() {
    XCTAssertEqual(HostValue(wire(.float, number: 2.5)), .float(name: "v", value: 2.5))
    XCTAssertEqual(HostValue(wire(.int, number: 3)), .int(name: "v", value: 3))
    XCTAssertEqual(HostValue(wire(.boolean, number: 1)), .boolean(name: "v", value: true))
    XCTAssertEqual(HostValue(wire(.boolean, number: 0)), .boolean(name: "v", value: false))
    XCTAssertEqual(HostValue(wire(.string, text: "Hi")), .text(name: "v", value: "Hi"))
  }

  func testAColorKeepsAllFourChannelsWhetherJsPackedItSignedOrUnsigned() {
    let argb: UInt32 = 0xFF00_897B
    let unsigned = HostValue(wire(.color, number: Double(argb)))
    let signed = HostValue(wire(.color, number: Double(Int32(bitPattern: argb))))
    XCTAssertEqual(unsigned, .color(name: "v", argb: argb))
    XCTAssertEqual(signed, .color(name: "v", argb: argb))
  }

  func testAnIntegerOutOfRangeSaturatesInsteadOfCrashing() {
    XCTAssertEqual(HostValue(wire(.int, number: .nan)), .int(name: "v", value: 0))
    XCTAssertEqual(HostValue(wire(.int, number: .infinity)), .int(name: "v", value: .max))
    XCTAssertEqual(HostValue(wire(.int, number: -1e300)), .int(name: "v", value: .min))
    XCTAssertEqual(HostValue(wire(.int, number: 5e9)), .int(name: "v", value: .max))
  }
}

/// A document's typed variables, accepting a write only through the setter of the declared type and
/// finding a name as rc-players' controller does (`RcHostNames`): in `USER:`, then as written.
@MainActor
private final class FakeWriter: NamedValueWriter {
  enum Declared { case float, integer, long, string, color }

  private let declared: [String: Declared]
  private(set) var writes: [String] = []
  /// What the document shows instead of its own values, by declared name.
  private(set) var values: [String: String] = [:]

  var names: [String] {
    Array(declared.keys)
  }

  init(_ declared: [String: Declared]) {
    self.declared = declared
  }

  private func resolve(_ name: String) -> String {
    let userName = "USER:" + name
    return !name.contains(":") && declared[userName] != nil ? userName : name
  }

  private func write(_ name: String, _ type: Declared, _ value: String) -> Bool {
    guard declared[resolve(name)] == type else { return false }
    values[resolve(name)] = value
    writes.append("\(name)=\(value)")
    return true
  }

  func setFloat(_ value: Float, for name: String) -> Bool {
    write(name, .float, "\(value)")
  }

  func setInteger(_ value: Int, for name: String) -> Bool {
    write(name, .integer, "\(value)")
  }

  func setLong(_ value: Int64, for name: String) -> Bool {
    write(name, .long, "\(value)")
  }

  func setBoolean(_ value: Bool, for name: String) -> Bool {
    write(name, .integer, "\(value)")
  }

  func setString(_ value: String, for name: String) -> Bool {
    write(name, .string, value)
  }

  func setColor(_ argb: UInt32, for name: String) -> Bool {
    write(name, .color, "\(argb)")
  }

  func clear(_ name: String) -> Bool {
    guard declared[resolve(name)] != nil else { return false }
    values[resolve(name)] = nil
    return true
  }
}

/// Host values reach the variable types Android's `toRcValue` lets them drive.
@MainActor
final class HostValueApplyTests: XCTestCase {
  private let writer = FakeWriter(["f": .float, "i": .integer, "l": .long, "s": .string, "c": .color])

  func testANumberDrivesAFloatOrAnIntegerVariable() {
    XCTAssertTrue(HostValue.float(name: "f", value: 2.5).apply(to: writer))
    XCTAssertTrue(HostValue.float(name: "i", value: 3.9).apply(to: writer))
    XCTAssertTrue(HostValue.int(name: "i", value: 7).apply(to: writer))
    XCTAssertTrue(HostValue.int(name: "f", value: 7).apply(to: writer))
    XCTAssertEqual(writer.writes, ["f=2.5", "i=3", "i=7", "f=7.0"])
  }

  func testABooleanDrivesOnlyAnIntegerVariableAsAndroidXStoresIt() {
    XCTAssertTrue(HostValue.boolean(name: "i", value: true).apply(to: writer))
    XCTAssertTrue(HostValue.boolean(name: "i", value: false).apply(to: writer))
    XCTAssertFalse(HostValue.boolean(name: "f", value: true).apply(to: writer))
    XCTAssertEqual(writer.writes, ["i=true", "i=false"])
  }

  func testNegativeZeroAndInfinityReachAnIntegerVariableLikeKotlinsToInt() {
    XCTAssertTrue(HostValue.float(name: "i", value: -0.0).apply(to: writer))
    XCTAssertTrue(HostValue.float(name: "i", value: .infinity).apply(to: writer))
    XCTAssertEqual(writer.writes, ["i=0", "i=\(Int32.max)"])
  }

  func testANumberDrivesALongVariableBeyondThe32BitRange() {
    let epochMillis = 1_798_243_200_000.0

    XCTAssertTrue(HostValue.float(name: "l", value: epochMillis).apply(to: writer))
    XCTAssertTrue(HostValue.int(name: "l", value: 7).apply(to: writer))
    XCTAssertFalse(HostValue.boolean(name: "l", value: true).apply(to: writer))

    XCTAssertEqual(writer.writes, ["l=1798243200000", "l=7"])
  }

  func testANumberOutsideThe64BitRangeClampsLikeKotlinsToLong() {
    let twoToThe63 = 9_223_372_036_854_775_808.0
    let largestBelow = twoToThe63.nextDown
    let negativeFraction = -1.9

    for number in [twoToThe63, largestBelow, -twoToThe63, -1e300, negativeFraction] {
      XCTAssertTrue(HostValue.float(name: "l", value: number).apply(to: writer))
    }

    XCTAssertEqual(
      writer.writes,
      ["l=\(Int64.max)", "l=9223372036854774784", "l=\(Int64.min)", "l=\(Int64.min)", "l=-1"]
    )
  }

  func testAnIntegerOutsideThe32BitRangeClampsLikeKotlinsToInt() {
    XCTAssertTrue(HostValue.int(name: "i", value: .max).apply(to: writer))
    XCTAssertTrue(HostValue.float(name: "i", value: -1e300).apply(to: writer))
    XCTAssertTrue(HostValue.float(name: "i", value: .nan).apply(to: writer))
    XCTAssertEqual(writer.writes, ["i=\(Int32.max)", "i=\(Int32.min)", "i=0"])
  }

  func testTextAndColorDriveOnlyTheirOwnType() {
    XCTAssertTrue(HostValue.text(name: "s", value: "Hi").apply(to: writer))
    XCTAssertFalse(HostValue.text(name: "i", value: "Hi").apply(to: writer))
    XCTAssertTrue(HostValue.color(name: "c", argb: 0xFF00_897B).apply(to: writer))
    XCTAssertFalse(HostValue.color(name: "i", argb: 1).apply(to: writer))
    XCTAssertFalse(HostValue.float(name: "s", value: 1).apply(to: writer))
  }
}

/// A value the app stops passing gives the variable back to the document.
@MainActor
final class HostValueOverridesTests: XCTestCase {
  private let writer = FakeWriter(["USER:start": .long, "USER:title": .string, "now": .long])
  private var overrides = HostValueOverrides()
  private let start = HostValue.float(name: "start", value: 5)
  private let title = HostValue.text(name: "title", value: "Hi")

  func testAValueNoLongerPassedIsCleared() {
    XCTAssertEqual(overrides.apply([start, title], to: writer), [])
    XCTAssertEqual(writer.values, ["USER:start": "5", "USER:title": "Hi"])

    XCTAssertEqual(overrides.apply([title], to: writer), [])

    XCTAssertEqual(writer.values, ["USER:title": "Hi"])
  }

  func testAValueReplacedByOneOfAWrongTypeIsCleared() {
    let text = HostValue.text(name: "start", value: "Hi")

    _ = overrides.apply([start], to: writer)

    XCTAssertEqual(overrides.apply([text], to: writer), [text])
    XCTAssertEqual(writer.values, [:])
  }

  func testAValueStaysWhenOnlyTheSpellingOfItsNameChanges() {
    let qualified = HostValue.float(name: "USER:start", value: 6)

    _ = overrides.apply([start], to: writer)
    _ = overrides.apply([qualified], to: writer)
    XCTAssertEqual(writer.values, ["USER:start": "6"])

    _ = overrides.apply([start, qualified], to: writer)
    _ = overrides.apply([start], to: writer)
    XCTAssertEqual(writer.values, ["USER:start": "5"])

    _ = overrides.apply([], to: writer)
    XCTAssertEqual(writer.values, [:])
  }

  func testAVariableDeclaredWithoutADomainIsWrittenAndCleared() {
    _ = overrides.apply([.float(name: "now", value: 7)], to: writer)
    XCTAssertEqual(writer.values, ["now": "7"])

    _ = overrides.apply([], to: writer)
    XCTAssertEqual(writer.values, [:])
  }

  func testAnUndeclaredNameIsSkippedAndAWrongTypeIsReturned() {
    let wrongType = HostValue.float(name: "title", value: 1)
    let undeclared = HostValue.float(name: "other", value: 1)

    XCTAssertEqual(overrides.apply([wrongType, undeclared], to: writer), [wrongType])
    XCTAssertEqual(writer.values, [:])
  }

  func testAWrongTypeIsReturnedAgainOnlyAfterTheValueWasRightOrGone() {
    let text = HostValue.text(name: "start", value: "Hi")
    let anotherText = HostValue.text(name: "start", value: "Ho")

    XCTAssertEqual(overrides.apply([text], to: writer), [text])
    XCTAssertEqual(overrides.apply([anotherText, title], to: writer), [])
    XCTAssertEqual(overrides.apply([start], to: writer), [])
    XCTAssertEqual(overrides.apply([text], to: writer), [text])
    XCTAssertEqual(overrides.apply([], to: writer), [])
    XCTAssertEqual(overrides.apply([text], to: writer), [text])
  }

  func testAValueRemovedWhileItsDocumentWasHiddenIsGivenBack() {
    let text = HostValue.text(name: "now", value: "Hi")
    XCTAssertEqual(overrides.apply([start, text], to: writer), [text])

    overrides.forgetWrongTypes()

    XCTAssertEqual(overrides.apply([text], to: writer), [text])
    XCTAssertEqual(writer.values, [:])
  }

  func testAValueGivenToADocumentIsGivenBackAfterItsBytesWereLoadedAgain() {
    let bytes = Data([1])
    let first = LoadedDocument(generation: 1, data: bytes, configuration: .init(), replacing: nil)
    XCTAssertEqual(first.hostValues.apply([start], to: writer), [])

    let again = LoadedDocument(generation: 2, data: bytes, configuration: .init(), replacing: first)

    XCTAssertEqual(again.hostValues.apply([], to: writer), [])
    XCTAssertEqual(writer.values, [:])
  }

  func testAnotherWrongTypeAndTheSameOneOfAnotherValueAreReturned() {
    let text = HostValue.text(name: "start", value: "Hi")
    let color = HostValue.color(name: "start", argb: 1)
    let colorForNow = HostValue.color(name: "now", argb: 1)

    XCTAssertEqual(overrides.apply([text], to: writer), [text])
    XCTAssertEqual(overrides.apply([color], to: writer), [color])
    XCTAssertEqual(overrides.apply([color, colorForNow], to: writer), [colorForNow])
  }
}

/// Host-settable variables live in the `USER` domain.
final class UserDomainTests: XCTestCase {
  func testABareNameIsQualifiedAndANamespacedOneIsLeftAlone() {
    XCTAssertEqual(UserDomain.qualify("title"), "USER:title")
    XCTAssertEqual(UserDomain.qualify("SYSTEM:x"), "SYSTEM:x")
  }

  func testANameAddressesTheUserDomainThenTheNameAsWritten() {
    XCTAssertEqual(UserDomain.declaredName(for: "now", in: ["now", "USER:now"]), "USER:now")
    XCTAssertEqual(UserDomain.declaredName(for: "now", in: ["now"]), "now")
    XCTAssertEqual(UserDomain.declaredName(for: "SYSTEM:now", in: ["SYSTEM:now"]), "SYSTEM:now")
    XCTAssertNil(UserDomain.declaredName(for: "now", in: ["SYSTEM:now"]))
    XCTAssertNil(UserDomain.declaredName(for: "SYSTEM:now", in: ["now", "USER:now"]))
  }

  func testOnlyTheUserDomainIsStrippedForTheApp() {
    XCTAssertEqual(UserDomain.unqualify("USER:title"), "title")
    XCTAssertEqual(UserDomain.unqualify("SYSTEM:x"), "SYSTEM:x")
  }
}

/// The document source follows the spec's priority: base64, then JSON, then uri.
final class HostViewPropsTests: XCTestCase {
  func testSourcePriority() {
    var props = HostViewProps()
    props.documentBase64 = "AA=="
    props.documentJson = "{}"
    props.documentUri = "https://example.com/a.rc"
    props.documentHeaders = ["Authorization", "t"]
    XCTAssertEqual(props.source, .base64("AA=="))
    props.documentBase64 = ""
    XCTAssertEqual(props.source, .json("{}"))
    props.documentJson = ""
    XCTAssertEqual(props.source, .uri("https://example.com/a.rc", headers: ["Authorization", "t"]))
  }

  func testEmptyPropsShowNoDocument() {
    XCTAssertNil(HostViewProps().source)
    var props = HostViewProps()
    props.documentBase64 = ""
    props.documentUri = ""
    props.documentJson = ""
    XCTAssertNil(props.source)
  }

  func testThemeAndLenientReachThePlayerConfiguration() {
    var props = HostViewProps()
    XCTAssertEqual(props.configuration.theme, .system)
    XCTAssertEqual(props.configuration.compatibility, .strict)
    props.theme = .dark
    props.lenient = true
    XCTAssertEqual(props.configuration.theme, .dark)
    XCTAssertEqual(props.configuration.compatibility, .compatible)
  }
}
