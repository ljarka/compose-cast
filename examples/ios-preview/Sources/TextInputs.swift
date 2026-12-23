import RcComposePlayerSwiftUI

/// The text typed into the inputs of one screen (`textField`, ADR 0056).
@MainActor
final class TextInputs {
  /// The player that gets this controller lets the user edit the document's inputs.
  let controller = RemoteComposePlayerController()
  /// By the name of the string an input binds: `input:<name>`.
  private var texts: [String: String] = [:]

  init() {
    controller.configureTextInput { [weak self] name, text in self?.texts[name] = text }
  }

  /// Puts the typed text in place of every `{{inputs.<name>}}` of an action, like the Android SDK.
  func fill(_ value: String) -> String {
    value.replacing(/\{\{\s*inputs\.([A-Za-z_][A-Za-z0-9_-]*)\s*\}\}/) { texts["input:\($0.1)"] ?? "" }
  }
}
