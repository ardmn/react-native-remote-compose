/// The `USER` domain host-settable variables are declared in (AndroidX's `RemoteState.Domain.User`).
/// rc-players' Swift API does not export its rule (`RcHostNames`), so it is written once here.
enum UserDomain {
  private static let separator: Character = ":"
  private static let prefix = "USER\(separator)"

  /// The variable of `declared` that `name` addresses: in the `USER` domain, otherwise as written.
  static func declaredName(for name: String, in declared: Set<String>) -> String? {
    [qualify(name), name].first(where: declared.contains)
  }

  /// `title` → `USER:title`; a name that already has a domain is left alone.
  static func qualify(_ name: String) -> String {
    name.contains(separator) ? name : prefix + name
  }

  /// `USER:title` → `title`; names in other domains are left alone.
  static func unqualify(_ name: String) -> String {
    name.hasPrefix(prefix) ? String(name.dropFirst(prefix.count)) : name
  }
}
