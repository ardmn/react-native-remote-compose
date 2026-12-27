/// The host values a document's variables hold, so one the app no longer passes can be taken back:
/// rc-players' controller keeps a value until it is cleared, for later documents too.
@MainActor
struct HostValueOverrides {
  /// Declared names: two host names can address one variable.
  private var names: Set<String> = []

  /// Writes the values the shown document declares, clears every other one written before, and
  /// returns those whose declared type they cannot drive. Undeclared names are skipped: one set of
  /// values can serve many documents.
  mutating func apply(_ values: [HostValue], to writer: some NamedValueWriter) -> [HostValue] {
    let declared = Set(writer.names)
    var written: Set<String> = []
    var mismatches: [HostValue] = []
    for value in values {
      guard let declaredName = UserDomain.declaredName(for: value.name, in: declared) else { continue }
      if value.apply(to: writer) {
        written.insert(declaredName)
      } else {
        mismatches.append(value)
      }
    }
    names.subtracting(written).forEach { writer.clear($0) }
    names = written
    return mismatches
  }

  /// Clears every value while the document that declares them is still shown.
  mutating func clear(in writer: some NamedValueWriter) {
    names.forEach { writer.clear($0) }
    names = []
  }
}
