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

private let demoScreenIds = [
  "main", "dashboard", "custom", "interactive", "collections",
  "layouts", "components", "adaptive", "onboarding", "actions",
  "data", "live",
]

struct PreviewRootView: View {
  @Environment(\.openURL) private var openURL
  @State private var screenPath: String =
    ProcessInfo.processInfo.environment["COMPOSECAST_SCREEN"] ?? "main"
  @State private var serverUrl: String =
    ProcessInfo.processInfo.environment["COMPOSECAST_URL"] ?? "http://127.0.0.1:8080"
  @State private var documentData: Data?
  @State private var errorMessage: String?
  @State private var lastEvent: String?
  @State private var history: [String] = []

  var body: some View {
    NavigationStack {
      Group {
        if let data = documentData {
          RemoteComposePlayerView(
            data: data,
            configuration: .init(theme: .light),
            onEvent: handleEvent,
            onError: { err in
              errorMessage = "Player error: \(err)"
            }
          )
          .id("\(screenPath)-\(data.count)")
        } else if let errorMessage {
          VStack(spacing: 12) {
            Text(errorMessage).foregroundStyle(.red).multilineTextAlignment(.center).padding()
            Button("Retry") { Task { await load(screenPath) } }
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
                screenPath = prev
                Task { await load(prev) }
              }
            }
          }
        }
        ToolbarItem(placement: .navigationBarTrailing) {
          Menu("Screens") {
            ForEach(demoScreenIds, id: \.self) { id in
              Button(id) {
                history.append(screenPath)
                screenPath = id
                Task { await load(id) }
              }
            }
          }
        }
        if let lastEvent {
          ToolbarItem(placement: .bottomBar) {
            Text(lastEvent).font(.caption).lineLimit(1)
          }
        }
      }
    }
    .task {
      await load(screenPath)
    }
  }

  private func load(_ path: String) async {
    errorMessage = nil
    guard let url = URL(string: "\(serverUrl)/screens/\(path)") else {
      errorMessage = "Invalid URL for \(path)"
      return
    }
    do {
      let (data, response) = try await URLSession.shared.data(from: url)
      if let http = response as? HTTPURLResponse, http.statusCode != 200 {
        errorMessage = "HTTP \(http.statusCode) for \(path)"
        return
      }
      documentData = data
    } catch {
      errorMessage = "Could not reach \(serverUrl): \(error.localizedDescription)"
    }
  }

  private func handleEvent(_ event: RemoteComposePlayerEvent) {
    switch event {
    case .namedAction(let name, _):
      lastEvent = "Action: \(name)"
      if name.hasPrefix("navigate:") {
        let target = String(name.dropFirst("navigate:".count))
        history.append(screenPath)
        screenPath = target
        Task { await load(target) }
      } else if name == "back", let prev = history.popLast() {
        screenPath = prev
        Task { await load(prev) }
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
