import Foundation

// Live links (`WS /updates`, ADR 0065) and app events (`POST /events`, ADR 0067).

let savedPasswordKey = "composecast.password"

/// A request with the password of a locked server (ADR 0069), typed in Server settings.
func serverRequest(_ url: URL) -> URLRequest {
  var request = URLRequest(url: url)
  let password = UserDefaults.standard.string(forKey: savedPasswordKey) ?? ""
  if !password.isEmpty {
    request.setValue(
      password.addingPercentEncoding(withAllowedCharacters: .alphanumerics),
      forHTTPHeaderField: "X-Composecast-Password")
  }
  return request
}

/// What the server's address shows right now. Wire JSON of `io.composecast.protocol.AppUpdate`.
struct AppUpdate: Decodable, Equatable {
  let app: String
  let revision: Int64
  var screen: String?

  func sameTarget(_ other: AppUpdate) -> Bool { app == other.app && screen == other.screen }
}

/// Listens to `/updates` until cancelled, reconnecting with backoff.
@MainActor
func listenForUpdates(serverUrl: String, onUpdate: (AppUpdate) async -> Void) async {
  guard serverUrl.hasPrefix("http"), let url = URL(string: "ws\(serverUrl.dropFirst(4))/updates")
  else { return }
  var attempt = 0
  while !Task.isCancelled {
    let socket = URLSession.shared.webSocketTask(with: serverRequest(url))
    socket.resume()
    await withTaskCancellationHandler {
      while !Task.isCancelled, let message = try? await socket.receive() {
        attempt = 0
        guard case .string(let text) = message,
          let update = try? JSONDecoder().decode(AppUpdate.self, from: Data(text.utf8))
        else { continue }
        await onUpdate(update)
      }
    } onCancel: {
      socket.cancel(with: .goingAway, reason: nil)
    }
    // The address serves no app (any more); older servers fail the handshake and are retried.
    if socket.closeCode == .unsupportedData { return }
    try? await Task.sleep(for: .seconds(min(1 << min(attempt, 4), 15)))
    attempt += 1
  }
}

private struct AppEvent: Encodable {
  let name: String
  let args: [String: String]
  let screen: String
  let clientId: String
}

private struct AppEventReply: Decodable { var action: ChromeAction? }

/// A random id of this installation, sent with events ("one vote per phone").
private func clientId() -> String {
  let key = "composecast.clientId"
  if let stored = UserDefaults.standard.string(forKey: key) { return stored }
  let fresh = UUID().uuidString.lowercased()
  UserDefaults.standard.set(fresh, forKey: key)
  return fresh
}

/// Sends an event the app does not handle itself; returns what the server wants next, if anything.
func sendEvent(serverUrl: String, name: String, args: [String: String], screen: String) async
  -> ChromeAction?
{
  guard let url = URL(string: "\(serverUrl)/events") else { return nil }
  var request = serverRequest(url)
  request.httpMethod = "POST"
  request.setValue("application/json", forHTTPHeaderField: "Content-Type")
  request.httpBody = try? JSONEncoder().encode(
    AppEvent(name: name, args: args, screen: screen, clientId: clientId()))
  guard let (data, response) = try? await URLSession.shared.data(for: request),
    (response as? HTTPURLResponse)?.statusCode == 200
  else { return nil }
  return (try? JSONDecoder().decode(AppEventReply.self, from: data))?.action
}

/// Parses the wire form `name?key=value&…` of an action (percent-encoded like `ActionCodec`).
func parseWireAction(_ text: String) -> (name: String, params: [String: String]) {
  let parts = text.split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false)
  var params: [String: String] = [:]
  for pair in (parts.count > 1 ? parts[1] : "").split(separator: "&") {
    let sides = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
    guard let key = String(sides[0]).removingPercentEncoding else { continue }
    params[key] = sides.count > 1 ? String(sides[1]).removingPercentEncoding ?? "" : ""
  }
  return (String(parts[0]).removingPercentEncoding ?? String(parts[0]), params)
}

private let inputPattern = "\\{\\{\\s*inputs\\.[\\w-]+\\s*\\}\\}"

func needsInput(_ values: [String: String]) -> Bool {
  values.values.contains { $0.range(of: inputPattern, options: .regularExpression) != nil }
}

/// Replaces every `{{inputs.x}}` with [text] (this app asks for one text per action).
func fillInputs(_ values: [String: String], with text: String) -> [String: String] {
  values.mapValues { value in
    var result = value
    while let range = result.range(of: inputPattern, options: .regularExpression) {
      result.replaceSubrange(range, with: text.replacingOccurrences(of: "{{", with: "{ {"))
    }
    return result
  }
}
