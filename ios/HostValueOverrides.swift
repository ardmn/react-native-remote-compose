/// What a document was last given as host values: the variables that hold one, so that it can be
/// taken back (rc-players' controller keeps a value until it is cleared), and the wrong types.
@MainActor
struct HostValueOverrides {
  /// Declared names: two host names can address one variable.
  private var names: Set<String> = []
  /// By the app's names.
  private var wrongTypes: [String: RemoteComposeNamedValueType] = [:]

  /// A document that is shown again reports all its wrong types again.
  mutating func forgetWrongTypes() {
    wrongTypes = [:]
  }

  /// Writes the values the shown document declares, clears every other one written before, and
  /// returns those whose declared type they cannot drive, unless the values before had the same
  /// error. Undeclared names are skipped: one set of values can serve many documents.
  mutating func apply(_ values: [HostValue], to writer: some NamedValueWriter) -> [HostValue] {
    let declared = Set(writer.names)
    var written: Set<String> = []
    var mismatches: [String: RemoteComposeNamedValueType] = [:]
    var newMismatches: [HostValue] = []
    for value in values {
      guard let declaredName = UserDomain.declaredName(for: value.name, in: declared) else { continue }
      if value.apply(to: writer) {
        written.insert(declaredName)
      } else {
        mismatches[value.name] = value.type
        if wrongTypes[value.name] != value.type {
          newMismatches.append(value)
        }
      }
    }
    names.subtracting(written).forEach { writer.clear($0) }
    names = written
    wrongTypes = mismatches
    return newMismatches
  }
}
