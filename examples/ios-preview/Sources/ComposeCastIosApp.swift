import SwiftUI

@main
struct ComposeCastIosPreviewApp: App {
  var body: some Scene {
    WindowGroup {
      PreviewRootView()
    }
  }
}

let defaultServerUrl = "http://127.0.0.1:8080"
private let savedServerUrlKey = "composecast.serverUrl"

private let demoScreenIds = [
  "main", "dashboard", "charts", "controls", "custom", "interactive", "collections",
  "layouts", "components", "adaptive", "onboarding", "actions",
  "data", "live", "host",
]

private struct BrandResponse: Decodable {
  let homeScreen: String?
}

/// What the app shows after connecting to a server.
private struct Connection: Equatable {
  /// Changes with every connect, so every back stack starts again.
  let id = UUID()
  /// The bottom navigation (T-086, ADR 0061); fewer than 2 items = no bar.
  let tabs: [NavigationItem]
  /// The one screen without a bar (home screen or `COMPOSECAST_SCREEN`).
  let startScreen: String
  /// The tab selected first.
  let startTab: String?
}

struct PreviewRootView: View {
  @State private var serverUrl: String =
    ProcessInfo.processInfo.environment["COMPOSECAST_URL"]
    ?? UserDefaults.standard.string(forKey: savedServerUrlKey)
    ?? defaultServerUrl
  @State private var availableScreens: [String] = demoScreenIds
  @State private var connection: Connection?
  @State private var selectedTab: String = ""
  /// Per tab: incremented when the selected tab is tapped again (back to its first screen).
  @State private var resetTokens: [String: Int] = [:]
  @State private var showServerSheet: Bool = false
  /// Incremented when something was published: stacks reload the shown screen in place.
  @State private var refreshToken: Int = 0
  /// The last `/updates` message (ADR 0065).
  @State private var update: AppUpdate?
  @Environment(\.scenePhase) private var scenePhase

  var body: some View {
    Group {
      if let connection {
        if connection.tabs.count >= 2 {
          TabView(selection: tabSelection) {
            ForEach(connection.tabs) { item in
              stackView(root: item.rootPath, tab: item.id, inTabs: true)
                .tabItem {
                  if let symbol = ChromeIcons.symbol(item.icon) {
                    Label(item.label, systemImage: symbol)
                  } else {
                    Text(item.label)
                  }
                }
                .tag(item.id)
            }
          }
        } else {
          stackView(root: connection.startScreen, tab: "", inTabs: false)
        }
      } else {
        ProgressView("Connecting to \(serverUrl)…")
      }
    }
    .id(connection?.id)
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
      await connect(overrideScreen: ProcessInfo.processInfo.environment["COMPOSECAST_SCREEN"])
    }
    // Only while the app is visible; after a reconnect the first message shows what was missed.
    .task(id: UpdatesKey(serverUrl: serverUrl, isActive: scenePhase == .active)) {
      guard scenePhase == .active else { return }
      await listenForUpdates(serverUrl: baseUrl) { await apply($0) }
    }
  }

  private struct UpdatesKey: Equatable {
    let serverUrl: String
    let isActive: Bool
  }

  private func apply(_ next: AppUpdate) async {
    let previous = update
    update = next
    guard let previous else { return }
    if !previous.sameTarget(next) {
      await connect(overrideScreen: nil)  // a live link shows another app: start over
    } else {
      let tabs = await fetchNavigation()
      if let connection, connection.tabs != (tabs.count >= 2 ? tabs : []) {
        await connect(overrideScreen: nil)
      } else {
        refreshToken += 1
      }
    }
  }

  private func stackView(root: String, tab: String, inTabs: Bool) -> some View {
    ScreenStackView(
      serverUrl: serverUrl,
      rootPath: root,
      resetToken: resetTokens[tab, default: 0],
      refreshToken: refreshToken,
      inTabs: inTabs,
      availableScreens: availableScreens,
      onShowServerSettings: { showServerSheet = true }
    )
  }

  /// Selecting the selected tab again takes it back to its first screen (like Android's tabs).
  private var tabSelection: Binding<String> {
    Binding(
      get: { selectedTab },
      set: { newValue in
        if newValue == selectedTab {
          resetTokens[newValue, default: 0] += 1
        } else {
          selectedTab = newValue
        }
      }
    )
  }

  private func applyServer(url: String) {
    let normalized = normalizeServerUrl(url)
    serverUrl = normalized
    UserDefaults.standard.set(normalized, forKey: savedServerUrlKey)
    connection = nil
    update = nil
    Task { await connect(overrideScreen: nil) }
  }

  private func connect(overrideScreen: String?) async {
    async let screens = fetchScreensList()
    async let home = fetchHomeScreen()
    async let navigation = fetchNavigation()
    let (screenList, homeScreen, tabs) = await (screens, home, navigation)
    // Also when empty: the list of the app shown before must not decide this app's first screen.
    if let screenList { availableScreens = screenList }

    let override = overrideScreen?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    let startScreen: String
    if !override.isEmpty {
      startScreen = override
    } else if let homeScreen {
      startScreen = homeScreen
    } else if !availableScreens.contains("main"), let first = availableScreens.first {
      startScreen = first
    } else {
      startScreen = "main"
    }
    // With an override that is not a tab's screen (screenshots of one screen), show it alone.
    let overrideTab = tabs.first { screenId(of: $0.rootPath) == override }
    let useTabs = tabs.count >= 2 && (override.isEmpty || overrideTab != nil)
    let next = Connection(
      tabs: useTabs ? tabs : [],
      startScreen: startScreen,
      startTab: useTabs ? (overrideTab ?? tabs.first)?.id : nil
    )
    selectedTab = next.startTab ?? ""
    resetTokens = [:]
    connection = next
  }

  private var baseUrl: String {
    serverUrl.hasSuffix("/") ? String(serverUrl.dropLast()) : serverUrl
  }

  private func fetchJSON<T: Decodable>(_ path: String, as type: T.Type) async -> T? {
    guard let url = URL(string: "\(baseUrl)\(path)") else { return nil }
    do {
      let (data, response) = try await URLSession.shared.data(for: serverRequest(url))
      guard (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
      return try JSONDecoder().decode(T.self, from: data)
    } catch {
      return nil
    }
  }

  private func fetchHomeScreen() async -> String? {
    let home = await fetchJSON("/brand", as: BrandResponse.self)?.homeScreen?
      .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    return home.isEmpty ? nil : home
  }

  /// `GET /navigation`; an older server (404), an error or no items = no bottom bar.
  private func fetchNavigation() async -> [NavigationItem] {
    await fetchJSON("/navigation", as: NavigationResponse.self)?.items ?? []
  }

  /// `GET /screens`; nil keeps the current list (defaults to demoScreenIds).
  private func fetchScreensList() async -> [String]? {
    await fetchJSON("/screens", as: [String].self)
  }

  private func normalizeServerUrl(_ raw: String) -> String {
    var trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
    if trimmed.isEmpty { return defaultServerUrl }
    if !trimmed.contains("://") { trimmed = "http://\(trimmed)" }
    while trimmed.hasSuffix("/") { trimmed.removeLast() }
    return trimmed
  }
}

private struct ServerSettingsSheet: View {
  @Environment(\.dismiss) private var dismiss
  @State private var urlText: String
  @AppStorage(savedPasswordKey) private var password = ""
  @AppStorage("composecast.showControls") private var showControls = true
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
        Section("Server password") {
          SecureField("Only for a locked server", text: $password)
            .submitLabel(.go)
            .onSubmit { onConnect(urlText) }
        }
        Section {
          Button("Connect") { onConnect(urlText) }
            .frame(maxWidth: .infinity)
        }
        Section {
          Toggle("Show preview controls", isOn: $showControls)
        } footer: {
          Text("Off: only the server's screens. Turn it on again in the iOS Settings app.")
        }
        Section {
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
