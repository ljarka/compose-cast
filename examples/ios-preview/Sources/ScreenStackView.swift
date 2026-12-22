#if canImport(RcComposePlayer)
  import RcComposePlayer
#endif
import RcComposePlayerSwiftUI
import SwiftUI

private struct LiveSessionKey: Equatable {
  let path: String
  let isLive: Bool
  let isActive: Bool
}

/// One back stack of server screens (a bottom navigation tab, or the whole app without tabs) with
/// the screen's native toolbar (T-086, ADR 0061) and the Preview app's own controls.
struct ScreenStackView: View {
  let serverUrl: String
  let rootPath: String
  /// Incremented by the tab bar when the selected tab is tapped again: back to [rootPath].
  let resetToken: Int
  /// Incremented when the server published something: reload in place.
  let refreshToken: Int
  /// Whether this stack is a tab of a bottom navigation bar.
  let inTabs: Bool
  let availableScreens: [String]
  let onShowServerSettings: () -> Void

  @Environment(\.colorScheme) private var colorScheme
  @Environment(\.openURL) private var openURL
  @Environment(\.scenePhase) private var scenePhase
  @State private var stack: [String] = []
  @State private var documentData: Data?
  @State private var title: String?
  @State private var chrome: ScreenChrome = .default
  @State private var errorMessage: String?
  @State private var lastEvent: String?
  @AppStorage("composecast.showControls") private var showControls = true
  /// An action waiting for the text of its `{{inputs.x}}`.
  @State private var pendingInput: ChromeAction?
  @State private var inputText = ""
  @State private var isLive: Bool = false
  @State private var isLiveConnected: Bool = false

  private var screenPath: String { stack.last ?? rootPath }
  private var canGoBack: Bool { stack.count > 1 }
  private var toolbar: ScreenToolbar { chrome.toolbar }

  var body: some View {
    NavigationStack {
      content
        .navigationTitle(title ?? screenId(of: screenPath))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { toolbarContent }
        .toolbar(toolbar.hidden ? .hidden : .visible, for: .navigationBar)
        .toolbar(chrome.bottomBar ? .visible : .hidden, for: .tabBar)
        .overlay(alignment: .topTrailing) {
          if toolbar.hidden && showControls {
            // No top bar on this screen: the Preview app's controls stay behind a floating ⋮.
            previewMenu(includeBack: canGoBack)
              .padding(8)
              .background(.ultraThinMaterial, in: Circle())
              .padding(.trailing, 12)
          }
        }
    }
    .task {
      if stack.isEmpty {
        stack = [rootPath]
        await load(rootPath)
      }
    }
    .alert("Text", isPresented: askingForText, presenting: pendingInput) { action in
      TextField("", text: $inputText)
      Button("OK") { run(action, input: inputText) }
      Button("Cancel", role: .cancel) {}
    }
    .onChange(of: refreshToken) { _ in Task { await load(screenPath) } }
    .onChange(of: resetToken) { _ in
      if stack != [rootPath] { replaceStack(with: [rootPath]) }
    }
    .task(
      id: LiveSessionKey(path: screenPath, isLive: isLive, isActive: scenePhase == .active)
    ) {
      guard isLive, scenePhase == .active else {
        isLiveConnected = false
        return
      }
      await runLiveLoop(for: screenPath)
    }
  }

  @ViewBuilder private var content: some View {
    if let data = documentData {
      RemoteComposePlayerView(
        data: data,
        // Compatible: draw a document with a text input (its hint is skipped) instead of refusing it.
        configuration: .init(
          theme: colorScheme == .dark ? .dark : .light, compatibility: .compatible),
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
          Button("Change server") { onShowServerSettings() }
        }
      }
    } else {
      ProgressView("Loading \(screenId(of: screenPath))…")
    }
  }

  @ToolbarContentBuilder private var toolbarContent: some ToolbarContent {
    if canGoBack && toolbar.navigation != "none" {
      ToolbarItem(placement: .navigationBarLeading) {
        Button(action: goBack) {
          Image(systemName: toolbar.navigation == "close" ? "xmark" : "chevron.backward")
        }
        .accessibilityLabel(toolbar.navigation == "close" ? "Close" : "Back")
      }
    }
    if isLive && showControls {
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
    // The screen's own actions first, then the Preview app's controls (in a ⋮ menu next to them).
    ToolbarItemGroup(placement: .navigationBarTrailing) {
      ForEach(Array(toolbar.actions.enumerated()), id: \.offset) { _, item in
        Button {
          perform(item.action)
        } label: {
          if let symbol = ChromeIcons.symbol(item.icon) {
            Image(systemName: symbol)
          } else {
            Text(item.label)
          }
        }
        .accessibilityLabel(item.label)
      }
      if !showControls {
        EmptyView()
      } else if toolbar.actions.isEmpty {
        screensMenu
        Button(action: onShowServerSettings) {
          Image(systemName: "gearshape")
        }
        .accessibilityLabel("Server settings")
      } else {
        previewMenu(includeBack: false)
      }
    }
    if let lastEvent, !inTabs, showControls {
      ToolbarItem(placement: .bottomBar) {
        Text(lastEvent).font(.caption).lineLimit(1)
      }
    }
  }

  private var screensMenu: some View {
    Menu("Screens") {
      ForEach(availableScreens, id: \.self) { id in
        Button(id) { push(id) }
      }
    }
  }

  private func previewMenu(includeBack: Bool) -> some View {
    Menu {
      if includeBack {
        Button(action: goBack) { Label("Back", systemImage: "chevron.backward") }
      }
      Menu("Screens") {
        ForEach(availableScreens, id: \.self) { id in
          Button(id) { push(id) }
        }
      }
      Button {
        Task { await load(screenPath) }
      } label: {
        Label("Reload", systemImage: "arrow.clockwise")
      }
      Button(action: onShowServerSettings) {
        Label("Server settings", systemImage: "gearshape")
      }
      if let lastEvent {
        Text(lastEvent)
      }
    } label: {
      Image(systemName: "ellipsis.circle")
    }
    .accessibilityLabel("Preview menu")
  }

  // MARK: - Navigation

  private func push(_ path: String) {
    replaceStack(with: stack + [path])
  }

  private func goBack() {
    guard canGoBack else { return }
    replaceStack(with: Array(stack.dropLast()))
  }

  private func replaceStack(with newStack: [String]) {
    isLive = false
    isLiveConnected = false
    stack = newStack
    let target = screenPath
    Task { await load(target) }
  }

  /// A toolbar action, handled like the same action inside the document.
  private func perform(_ action: ChromeAction) {
    // The player does not report typed text: ask for it when an action uses it.
    if needsInput(action.params ?? [:]) || needsInput(action.args ?? [:]) {
      inputText = ""
      pendingInput = action
      return
    }
    switch action.type {
    case "navigate":
      guard let screen = action.screen else { return }
      push(makeScreenPath(screen, params: action.params ?? [:]))
    case "reload":
      Task { await load(screenPath) }
    case "open_url":
      if let raw = action.url, let url = URL(string: raw) { openURL(url) }
    case "event":
      guard let name = action.name else { return }
      lastEvent = "Event: \(name)"
      let path = screenPath
      Task {
        let reply = await sendEvent(
          serverUrl: serverUrl.hasSuffix("/") ? String(serverUrl.dropLast()) : serverUrl,
          name: name, args: action.args ?? [:], screen: screenId(of: path))
        // The user moved on meanwhile: a late answer must not navigate another screen.
        if let reply, screenPath == path { perform(reply) }
      }
    case "track":
      lastEvent = "Track: \(action.event ?? "")"
    case "custom":
      lastEvent = "Custom: \(action.payload ?? "")"
    default:
      lastEvent = "Unsupported action: \(action.type)"
    }
  }

  private var askingForText: Binding<Bool> {
    Binding(get: { pendingInput != nil }, set: { if !$0 { pendingInput = nil } })
  }

  private func run(_ action: ChromeAction, input: String) {
    var filled = action
    filled.params = action.params.map { fillInputs($0, with: input) }
    filled.args = action.args.map { fillInputs($0, with: input) }
    perform(filled)
  }

  private func handleEvent(_ event: RemoteComposePlayerEvent) {
    switch event {
    case .namedAction(let name, _):
      lastEvent = "Action: \(name)"
      if name.hasPrefix("navigate:") {
        let raw = String(name.dropFirst("navigate:".count))
        let target = parseWireAction(raw)
        if needsInput(target.params) {
          perform(ChromeAction(type: "navigate", screen: target.name, params: target.params))
        } else {
          push(raw)
        }
      } else if name.hasPrefix("event:") {
        let event = parseWireAction(String(name.dropFirst("event:".count)))
        perform(ChromeAction(type: "event", name: event.name, args: event.params))
      } else if name == "back" {
        goBack()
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

  // MARK: - Loading

  private struct FetchedScreen {
    let data: Data
    let liveEveryMs: Int?
    let title: String?
    let chrome: ScreenChrome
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

  private func fetchScreen(_ path: String) async throws -> FetchedScreen {
    guard let url = screenURL(for: path) else {
      throw URLError(.badURL)
    }
    var request = serverRequest(url)
    // rc-players loads 1x1 URL bitmaps asynchronously via Coil 3 + Darwin (ADR 0049).
    request.setValue("url", forHTTPHeaderField: "X-Composecast-Client-Images")
    let (data, response) = try await URLSession.shared.data(for: request)
    guard let http = response as? HTTPURLResponse else {
      return FetchedScreen(data: data, liveEveryMs: nil, title: nil, chrome: .default)
    }
    guard http.statusCode == 200 else {
      throw ScreenFetchError.httpStatus(http.statusCode)
    }
    let title = http.value(forHTTPHeaderField: "X-Composecast-Screen-Title")
      .flatMap(decodeHeaderValue)
      .flatMap { $0.isEmpty ? nil : $0 }
    return FetchedScreen(
      data: data,
      liveEveryMs: http.value(forHTTPHeaderField: "X-Composecast-Live").flatMap(Int.init),
      title: title,
      chrome: ScreenChrome.fromHeader(http.value(forHTTPHeaderField: "X-Composecast-Screen-Chrome"))
    )
  }

  private func show(_ screen: FetchedScreen) {
    if screen.data != documentData { documentData = screen.data }
    title = screen.title
    chrome = screen.chrome
  }

  private func load(_ path: String) async {
    errorMessage = nil
    do {
      let result = try await fetchScreen(path)
      guard screenPath == path else { return }
      show(result)
      isLive = result.liveEveryMs != nil
      if !isLive { isLiveConnected = false }
    } catch {
      guard screenPath == path else { return }
      documentData = nil
      title = nil
      chrome = .default
      switch error {
      case ScreenFetchError.httpStatus(401):
        errorMessage = "This server needs its password. Type it in Change server."
      case ScreenFetchError.httpStatus(let code): errorMessage = "HTTP \(code) for \(path)"
      case URLError.badURL: errorMessage = "Invalid URL for \(path)"
      default: errorMessage = "Could not reach \(serverUrl): \(error.localizedDescription)"
      }
    }
  }

  private func runLiveLoop(for path: String) async {
    guard let wsUrl = liveWebSocketURL(for: path) else { return }
    var attempt = 0
    while !Task.isCancelled && screenPath == path && isLive {
      var wsRequest = serverRequest(wsUrl)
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
                show(refreshed)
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
}

private enum ScreenFetchError: Error {
  case httpStatus(Int)
}
