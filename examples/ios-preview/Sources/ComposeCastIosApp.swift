#if canImport(RcComposePlayer)
  import RcComposePlayer
#endif
import RcComposePlayerSwiftUI
import SwiftUI

@main
struct ComposeCastIosPreviewApp: App {
  var body: some Scene {
    WindowGroup {
      PreviewRootView()
    }
  }
}

private let defaultServerUrl = "http://127.0.0.1:8080"
private let savedServerUrlKey = "composecast.serverUrl"

private let demoScreenIds = [
  "main", "dashboard", "charts", "controls", "custom", "interactive", "collections",
  "layouts", "components", "adaptive", "onboarding", "actions",
  "data", "live", "host",
]

private struct BrandResponse: Decodable {
  let homeScreen: String?
}

private struct LiveSessionKey: Equatable {
  let serverUrl: String
  let path: String
  let isLive: Bool
  let isActive: Bool
}

struct PreviewRootView: View {
  @Environment(\.colorScheme) private var colorScheme
  @Environment(\.openURL) private var openURL
  @Environment(\.scenePhase) private var scenePhase
  @State private var screenPath: String =
    ProcessInfo.processInfo.environment["COMPOSECAST_SCREEN"] ?? "main"
  @State private var serverUrl: String =
    ProcessInfo.processInfo.environment["COMPOSECAST_URL"]
    ?? UserDefaults.standard.string(forKey: savedServerUrlKey)
    ?? defaultServerUrl
  @State private var availableScreens: [String] = demoScreenIds
  @State private var showServerSheet: Bool = false
  @State private var documentData: Data?
  @State private var errorMessage: String?
  @State private var lastEvent: String?
  @State private var history: [String] = []
  @State private var isLive: Bool = false
  @State private var isLiveConnected: Bool = false

  var body: some View {
    NavigationStack {
      Group {
        if let data = documentData {
          RemoteComposePlayerView(
            data: data,
            configuration: .init(theme: colorScheme == .dark ? .dark : .light),
            onEvent: handleEvent,
            onError: { err in
              errorMessage = "Player error: \(err)"
            }
          )
          .id("\(serverUrl)|\(screenPath)|\(colorScheme)")
        } else if let errorMessage {
          VStack(spacing: 12) {
            Text(errorMessage).foregroundStyle(.red).multilineTextAlignment(.center).padding()
            HStack(spacing: 16) {
              Button("Retry") { Task { await load(screenPath) } }
              Button("Change server") { showServerSheet = true }
            }
          }
        } else {
          ProgressView("Loading \(screenPath)…")
        }
      }
      .navigationTitle(screenPath)
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        if !history.isEmpty {
          ToolbarItem(placement: .navigationBarLeading) {
            Button("Back") {
              if let prev = history.popLast() {
                navigate(to: prev)
              }
            }
          }
        }
        if isLive {
          ToolbarItem(placement: .navigationBarTrailing) {
            HStack(spacing: 4) {
              Circle()
                .fill(isLiveConnected ? Color.green : Color.orange)
                .frame(width: 8, height: 8)
              Text("Live")
                .font(.caption)
                .foregroundStyle(.secondary)
            }
          }
        }
        ToolbarItem(placement: .navigationBarTrailing) {
          Menu("Screens") {
            ForEach(availableScreens, id: \.self) { id in
              Button(id) {
                history.append(screenPath)
                navigate(to: id)
              }
            }
          }
        }
        ToolbarItem(placement: .navigationBarTrailing) {
          Button {
            showServerSheet = true
          } label: {
            Image(systemName: "gearshape")
          }
          .accessibilityLabel("Server settings")
        }
        if let lastEvent {
          ToolbarItem(placement: .bottomBar) {
            Text(lastEvent).font(.caption).lineLimit(1)
          }
        }
      }
    }
    .sheet(isPresented: $showServerSheet) {
      ServerSettingsSheet(
        initialUrl: serverUrl,
        onConnect: { newUrl in
          showServerSheet = false
          applyServer(url: newUrl)
        }
      )
    }
    .task {
      await connectAndLoadInitial(overrideScreen: ProcessInfo.processInfo.environment["COMPOSECAST_SCREEN"])
    }
    .task(
      id: LiveSessionKey(
        serverUrl: serverUrl,
        path: screenPath,
        isLive: isLive,
        isActive: scenePhase == .active
      )
    ) {
      guard isLive, scenePhase == .active else {
        isLiveConnected = false
        return
      }
      await runLiveLoop(for: screenPath)
    }
  }

  private func applyServer(url: String) {
    let normalized = normalizeServerUrl(url)
    serverUrl = normalized
    UserDefaults.standard.set(normalized, forKey: savedServerUrlKey)
    history.removeAll()
    documentData = nil
    isLive = false
    isLiveConnected = false
    Task {
      await connectAndLoadInitial(overrideScreen: nil)
    }
  }

  private func connectAndLoadInitial(overrideScreen: String?) async {
    await refreshScreensList()
    let trimmedOverride = overrideScreen?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    if !trimmedOverride.isEmpty {
      screenPath = trimmedOverride
    } else if let home = await fetchHomeScreen() {
      screenPath = home
    } else if !availableScreens.contains("main"), let first = availableScreens.first {
      screenPath = first
    } else {
      screenPath = "main"
    }
    await load(screenPath)
  }

  private func fetchHomeScreen() async -> String? {
    let base = serverUrl.hasSuffix("/") ? String(serverUrl.dropLast()) : serverUrl
    guard let url = URL(string: "\(base)/brand") else { return nil }
    do {
      let (data, response) = try await URLSession.shared.data(from: url)
      guard (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
      let brand = try JSONDecoder().decode(BrandResponse.self, from: data)
      let home = brand.homeScreen?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
      return home.isEmpty ? nil : home
    } catch {
      return nil
    }
  }

  private func normalizeServerUrl(_ raw: String) -> String {
    var trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
    if trimmed.isEmpty { return defaultServerUrl }
    if !trimmed.contains("://") { trimmed = "http://\(trimmed)" }
    while trimmed.hasSuffix("/") { trimmed.removeLast() }
    return trimmed
  }

  private func refreshScreensList() async {
    let base = serverUrl.hasSuffix("/") ? String(serverUrl.dropLast()) : serverUrl
    guard let url = URL(string: "\(base)/screens") else { return }
    do {
      let (data, response) = try await URLSession.shared.data(from: url)
      guard (response as? HTTPURLResponse)?.statusCode == 200 else { return }
      let decoded = try JSONDecoder().decode([String].self, from: data)
      if !decoded.isEmpty { availableScreens = decoded }
    } catch {
      // Keep the current list (defaults to demoScreenIds) if /screens is unreachable.
    }
  }

  private func navigate(to target: String) {
    isLive = false
    isLiveConnected = false
    screenPath = target
    Task { await load(target) }
  }

  private func screenURL(for path: String) -> URL? {
    let base = serverUrl.hasSuffix("/") ? String(serverUrl.dropLast()) : serverUrl
    return URL(string: "\(base)/screens/\(path)")
  }

  private func liveWebSocketURL(for path: String) -> URL? {
    guard let httpUrl = screenURL(for: path),
      var components = URLComponents(url: httpUrl, resolvingAgainstBaseURL: false)
    else { return nil }
    switch components.scheme?.lowercased() {
    case "http": components.scheme = "ws"
    case "https": components.scheme = "wss"
    case "ws", "wss": break
    default: return nil
    }
    components.path += "/live"
    return components.url
  }

  private func fetchScreen(_ path: String) async throws -> (data: Data, liveEveryMs: Int?) {
    guard let url = screenURL(for: path) else {
      throw URLError(.badURL)
    }
    var request = URLRequest(url: url)
    // rc-players loads 1x1 URL bitmaps asynchronously via Coil 3 + Darwin (ADR 0049).
    request.setValue("url", forHTTPHeaderField: "X-Composecast-Client-Images")
    let (data, response) = try await URLSession.shared.data(for: request)
    if let http = response as? HTTPURLResponse {
      guard http.statusCode == 200 else {
        throw ScreenFetchError.httpStatus(http.statusCode)
      }
      let liveEveryMs = http.value(forHTTPHeaderField: "X-Composecast-Live").flatMap(Int.init)
      return (data, liveEveryMs)
    }
    return (data, nil)
  }

  private func load(_ path: String) async {
    errorMessage = nil
    do {
      let result = try await fetchScreen(path)
      guard screenPath == path else { return }
      documentData = result.data
      isLive = result.liveEveryMs != nil
      if !isLive { isLiveConnected = false }
    } catch ScreenFetchError.httpStatus(let code) {
      errorMessage = "HTTP \(code) for \(path)"
    } catch URLError.badURL {
      errorMessage = "Invalid URL for \(path)"
    } catch {
      errorMessage = "Could not reach \(serverUrl): \(error.localizedDescription)"
    }
  }

  private func runLiveLoop(for path: String) async {
    guard let wsUrl = liveWebSocketURL(for: path) else { return }
    var attempt = 0
    while !Task.isCancelled && screenPath == path && isLive {
      var wsRequest = URLRequest(url: wsUrl)
      wsRequest.setValue("url", forHTTPHeaderField: "X-Composecast-Client-Images")
      let wsTask = URLSession.shared.webSocketTask(with: wsRequest)
      // Default URLSessionWebSocketTask maximumMessageSize is 1 MiB, which truncates/fails
      // screens with embedded images (e.g. >1 MiB full RC documents).
      wsTask.maximumMessageSize = 32 * 1024 * 1024
      wsTask.resume()
      var refused = false
      do {
        try await withTaskCancellationHandler {
          while !Task.isCancelled {
            let message = try await wsTask.receive()
            attempt = 0
            isLiveConnected = true
            guard case .data(let frameData) = message else { continue }
            guard screenPath == path else { break }
            if frameData == documentData { continue }
            if isDataUpdateDocument(frameData) {
              // RcComposePlayerSwiftUI renders full documents only; re-fetch the latest full screen.
              if let refreshed = try? await fetchScreen(path), screenPath == path {
                if refreshed.data != documentData {
                  documentData = refreshed.data
                }
                if refreshed.liveEveryMs == nil {
                  isLive = false
                  refused = true
                  break
                }
              }
            } else {
              documentData = frameData
            }
          }
        } onCancel: {
          wsTask.cancel(with: .goingAway, reason: nil)
        }
      } catch {
        // Closed or network failure; handled below.
      }
      isLiveConnected = false
      wsTask.cancel(with: .goingAway, reason: nil)
      if wsTask.closeCode == .unsupportedData {
        // Server refused the live stream (not live, unknown, or upgrade required).
        isLive = false
        refused = true
      }
      if Task.isCancelled || refused || screenPath != path || !isLive { break }
      let delaySeconds = min(1 << min(attempt, 5), 30)
      attempt += 1
      try? await Task.sleep(for: .seconds(delaySeconds))
    }
  }

  private func isDataUpdateDocument(_ data: Data) -> Bool {
    #if canImport(RcComposePlayer)
      guard data.count <= Int(Int32.max) else { return false }
      let bytes = RcDataBridgeKt.rcByteArray(data: data)
      let prepared = RcPreparedDocument.companion.decode(bytes: bytes)
      let key = RcHeader.companion.DOC_DATA_UPDATE
      return prepared.document.header.properties.contains { prop in
        guard prop.key == key else { return false }
        if let intVal = prop.value as? RcHeaderValueIntValue {
          return intVal.value != 0
        }
        return true
      }
    #else
      return false
    #endif
  }

  private func handleEvent(_ event: RemoteComposePlayerEvent) {
    switch event {
    case .namedAction(let name, _):
      lastEvent = "Action: \(name)"
      if name.hasPrefix("navigate:") {
        let target = String(name.dropFirst("navigate:".count))
        history.append(screenPath)
        navigate(to: target)
      } else if name == "back", let prev = history.popLast() {
        navigate(to: prev)
      } else if name == "reload" || name == "reload:" {
        Task { await load(screenPath) }
      } else if name.hasPrefix("open_url:"),
        let url = URL(string: String(name.dropFirst("open_url:".count)))
      {
        openURL(url)
      }
    default:
      lastEvent = "Event: \(event)"
    }
  }
}

private struct ServerSettingsSheet: View {
  @Environment(\.dismiss) private var dismiss
  @State private var urlText: String
  let onConnect: (String) -> Void

  init(initialUrl: String, onConnect: @escaping (String) -> Void) {
    _urlText = State(initialValue: initialUrl)
    self.onConnect = onConnect
  }

  var body: some View {
    NavigationStack {
      Form {
        Section("Server URL") {
          TextField(defaultServerUrl, text: $urlText)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .keyboardType(.URL)
            .submitLabel(.go)
            .onSubmit { onConnect(urlText) }
        }
        Section {
          Button("Connect") { onConnect(urlText) }
            .frame(maxWidth: .infinity)
          Button("Reset to default", role: .destructive) {
            onConnect(defaultServerUrl)
          }
          .frame(maxWidth: .infinity)
        }
      }
      .navigationTitle("Server settings")
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) {
          Button("Cancel") { dismiss() }
        }
      }
    }
  }
}

private enum ScreenFetchError: Error {
  case httpStatus(Int)
}
