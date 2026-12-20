import Foundation

// Native app chrome from the server (T-086, ADR 0061): a toolbar per screen
// (`X-Composecast-Screen-Chrome` header) and one bottom navigation per app (`GET /navigation`).
// Neither is part of the Remote Compose document; this app draws them with SwiftUI.

/// An action from outside the document (a toolbar button). Wire JSON of `io.composecast.protocol.Action`.
struct ChromeAction: Decodable, Equatable {
  let type: String
  var screen: String?
  var params: [String: String]?
  var url: String?
  var event: String?
  var payload: String?
  var name: String?
  var args: [String: String]?
}

struct ToolbarAction: Decodable, Equatable {
  let icon: String
  let label: String
  let action: ChromeAction
}

/// A screen's top app bar; its title is the screen's title.
struct ScreenToolbar: Decodable, Equatable {
  /// `auto` (back arrow when there is a screen to go back to), `close` (an X), `none`.
  var navigation: String = "auto"
  var actions: [ToolbarAction] = []
  var hidden: Bool = false

  init() {}

  init(from decoder: Decoder) throws {
    let c = try decoder.container(keyedBy: CodingKeys.self)
    navigation = try c.decodeIfPresent(String.self, forKey: .navigation) ?? "auto"
    // A newer server may send actions this app cannot read: skip them instead of failing.
    actions = (try? c.decodeIfPresent([LenientToolbarAction].self, forKey: .actions))?
      .compactMap(\.value) ?? []
    hidden = try c.decodeIfPresent(Bool.self, forKey: .hidden) ?? false
  }

  private enum CodingKeys: String, CodingKey { case navigation, actions, hidden }
}

private struct LenientToolbarAction: Decodable {
  let value: ToolbarAction?
  init(from decoder: Decoder) throws { value = try? ToolbarAction(from: decoder) }
}

/// What the app draws around one screen. Header absent or unreadable = `.default`.
struct ScreenChrome: Decodable, Equatable {
  var toolbar = ScreenToolbar()
  var bottomBar = true

  static let `default` = ScreenChrome()

  init() {}

  init(from decoder: Decoder) throws {
    let c = try decoder.container(keyedBy: CodingKeys.self)
    toolbar = try c.decodeIfPresent(ScreenToolbar.self, forKey: .toolbar) ?? ScreenToolbar()
    bottomBar = try c.decodeIfPresent(Bool.self, forKey: .bottomBar) ?? true
  }

  private enum CodingKeys: String, CodingKey { case toolbar, bottomBar }

  /// The header value: JSON, UTF-8, URL-encoded (Java `URLEncoder`: spaces as `+`).
  static func fromHeader(_ value: String?) -> ScreenChrome {
    guard let value, let json = decodeHeaderValue(value), let data = json.data(using: .utf8),
      let chrome = try? JSONDecoder().decode(ScreenChrome.self, from: data)
    else { return .default }
    return chrome
  }
}

/// One destination of the bottom navigation bar.
struct NavigationItem: Decodable, Identifiable, Equatable {
  let id: String
  let label: String
  let icon: String
  let screen: String
  var params: [String: String]?

  /// The tab's root as a screen path (`id?k=v`), the form this app keeps in its back stacks.
  var rootPath: String { makeScreenPath(screen, params: params ?? [:]) }
}

struct NavigationResponse: Decodable {
  var items: [NavigationItem]?
}

/// Header values of `X-Composecast-Screen-Title` / `-Chrome`: `URLEncoder.encode(…, UTF-8)`.
func decodeHeaderValue(_ value: String) -> String? {
  value.replacingOccurrences(of: "+", with: " ").removingPercentEncoding
}

/// `screen` with `params` as a URL query, like the `navigate:` action names in documents.
func makeScreenPath(_ screen: String, params: [String: String]) -> String {
  let enc = { (s: String) in s.addingPercentEncoding(withAllowedCharacters: queryAllowed) ?? s }
  guard !params.isEmpty else { return enc(screen) }
  let query = params.sorted { $0.key < $1.key }.map { "\(enc($0.key))=\(enc($0.value))" }
  return "\(enc(screen))?\(query.joined(separator: "&"))"
}

private let queryAllowed: CharacterSet = {
  var set = CharacterSet.alphanumerics
  set.insert(charactersIn: "-._~")
  return set
}()

/// The screen id of a path (`contacts?x=1` → `contacts`), for a title when the server sends none.
func screenId(of path: String) -> String {
  let id = path.split(separator: "?", maxSplits: 1).first.map(String.init) ?? path
  return id.removingPercentEncoding ?? id
}

/// SF Symbols for the server's icon catalog (`ChromeIcons.NAMES`). An unknown name has no icon:
/// the label is shown instead.
enum ChromeIcons {
  static func symbol(_ name: String) -> String? { symbols[name] }

  private static let symbols: [String: String] = [
    "account_box": "person.crop.square",
    "account_circle": "person.crop.circle",
    "add": "plus",
    "add_circle": "plus.circle.fill",
    "arrow_back": "arrow.left",
    "arrow_forward": "arrow.right",
    "build": "wrench.and.screwdriver",
    "call": "phone.fill",
    "check": "checkmark",
    "check_circle": "checkmark.circle.fill",
    "close": "xmark",
    "date_range": "calendar",
    "delete": "trash",
    "done": "checkmark",
    "edit": "pencil",
    "email": "envelope.fill",
    "exit_to_app": "rectangle.portrait.and.arrow.right",
    "face": "face.smiling",
    "favorite": "heart.fill",
    "favorite_border": "heart",
    "home": "house.fill",
    "info": "info.circle",
    "list": "list.bullet",
    "location_on": "mappin.and.ellipse",
    "lock": "lock.fill",
    "mail_outline": "envelope",
    "menu": "line.3.horizontal",
    "more_vert": "ellipsis",
    "notifications": "bell.fill",
    "person": "person.fill",
    "phone": "phone",
    "place": "mappin",
    "play_arrow": "play.fill",
    "refresh": "arrow.clockwise",
    "search": "magnifyingglass",
    "send": "paperplane.fill",
    "settings": "gearshape.fill",
    "share": "square.and.arrow.up",
    "shopping_cart": "cart.fill",
    "star": "star.fill",
    "thumb_up": "hand.thumbsup.fill",
    "warning": "exclamationmark.triangle.fill",
  ]

  /// Every catalog name this app maps (kept equal to `ChromeIcons.NAMES` in `protocol`).
  static var names: [String] { symbols.keys.sorted() }
}
