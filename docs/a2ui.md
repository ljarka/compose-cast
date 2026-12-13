# A2UI — what we verified (for T-079)

Facts read from the **sources jars of `1.0.0-alpha03`** (2026-12-12, T-079 spike). Same rule as
[remote-compose.md](remote-compose.md): never guess, read the sources, record the version. Used only
in `app-authoring` ([ADR 0047](decisions/0047-a2ui-only-for-the-authoring-chat.md)).

## Artifacts (Google Maven, all `1.0.0-alpha03`)

| Artifact | Kind | Depends on |
|---|---|---|
| `androidx.a2ui:a2ui-model` | AAR | `core-ktx 1.19`, `core-i18n`, `collection`, `kotlinx-serialization-json 1.7.3` |
| `androidx.a2ui:a2ui-engine` | AAR | model, `kotlinx-coroutines-core 1.9` |
| `androidx.a2ui.compose:compose-runtime` | AAR | engine, **`compose.runtime 1.13.0-alpha03`** |
| `androidx.a2ui.compose:compose-ui` | AAR | runtime, **`compose.ui 1.13.0-alpha03`**, `lifecycle-runtime 2.10` |
| `androidx.compose.material3:material3-a2ui` | AAR (~570 KB) | compose-ui, **`material3 1.5.0-alpha28`**, foundation/animation `1.13.0-alpha03` |

- `minSdk 24` (comment in `A2uiCoreMessageProcessor.kt`), Kotlin stdlib 2.2.20 → fine with ours (26, 2.4.21).
- **Compose versions:** our BOM `2026.09.00` = Compose UI 1.12.1, Material3 1.4.0. Adding
  `material3-a2ui` makes Gradle resolve **Compose 1.13 alpha + Material3 1.5 alpha for the whole
  app** that includes it. Hence: only `app-preview` may depend on it (ADR 0047), and the Preview app
  must be re-checked (Maestro, RC screens) on the upgraded Compose.
- All artifacts are Android AARs → **not usable on the JVM server**. The server writes A2UI JSON with
  kotlinx-serialization itself (the format is small, see below).
- Protocol version: `A2uiProtocolConstants.PROTOCOL_VERSION = "v0.9"`. Basic catalog id
  `https://a2ui.org/specification/v0_9/catalogs/basic/catalog.json`; v1.0 is "planned"
  (`TODO(b/547900174)`) → expect a format change.

## Client API (how the app plays it)

1. Catalog: `materialA2uiBasicCatalogV1(...)` (material3-a2ui) or a custom `A2uiCatalog(...)` (compose-ui).
2. `val processor = A2uiMessageProcessor(catalogs = listOf(catalog))` (compose-runtime; snapshot-state
   backed), hold it in a `ViewModel`; run `processor.collectMessages()` in a coroutine.
3. Feed server JSON: `processor.processInput(A2uiMessageParser(), jsonString)` — parse errors become
   `A2uiClientErrorMessage`s on `outboundEvents`, never exceptions.
4. Render: `processor.activeSurfaces` (`StateFlow<List<A2uiSurfaceModel>>`) → `A2uiSurface(surfaceModel)`
   (material3-a2ui; loading/error/animated transitions, overridable).
5. User actions: `processor.outboundEvents` (`Flow<A2uiClientToServerMessage>`):
   `A2uiClientEventMessage(type = event name, surfaceId, componentId, timestamp, context)`.
   No JSON encoder for outbound messages is provided → the app maps them to our own request body.
   `A2uiActionInterceptor` can consume an action locally (e.g. "Publish" → our REST call).

## Wire format (server → client), one JSON object per message

Every message has `"version": "v0.9"` and exactly one of `createSurface`, `updateComponents`,
`updateDataModel`, `deleteSurface`. Components are a **flat list**; properties sit next to `id` and
`component`; children are referenced by id; the surface renders the component with id **`root`**.

```json
{"version":"v0.9","createSurface":{"surfaceId":"turn-7","catalogId":"https://a2ui.org/specification/v0_9/catalogs/basic/catalog.json"}}
{"version":"v0.9","updateComponents":{"surfaceId":"turn-7","components":[
  {"id":"root","component":"Row","children":["s1","s2"]},
  {"id":"s1","component":"Button","child":"s1t","action":{"event":{"name":"suggest","context":{"text":"Darker header"}}}},
  {"id":"s1t","component":"Text","text":"Darker header"},
  {"id":"s2","component":"Button","variant":"primary","child":"s2t","action":{"event":{"name":"publish"}}},
  {"id":"s2t","component":"Text","text":"Publish"}
]}}
```

`children` (a `ChildList`, read in `A2uiComponentScopeImpl.bindChildReferences`) is either a
**static array of component id strings** (as above; a non-string item throws) or a **template**
`{"path": "/items", "componentId": "item"}` that repeats `componentId` once per element of the
data-model list at `path` (each copy bound to `path/<index>`). Anything else throws.
We only need the static form.

- Button: `child` (component id, required), `variant` = `default` | `primary` | `borderless`,
  `action` (required) = `{"event":{"name", "context"?, "wantResponse"?, "responsePath"?}}` or
  `{"functionCall":{"call","args"}}`.
- Basic catalog components: Text, Image, Icon, Video, AudioPlayer, Row, Column, List, Card, Tabs,
  Modal, Divider, Button, TextField, CheckBox, ChoicePicker, Slider, DateTimeInput (+ functions:
  formatDate/Number/Currency/String, pluralize, regex, required, email, length, and/or/not, openUrl).
  Theme: `primaryColor`, `iconUrl`, `agentDisplayName`.

## Verified while building `app-authoring` (2026-12-12, alpha03)

- **compileSdk 37.1:** every A2UI AAR's metadata requires compiling against Android 37.1
  (`checkDebugAarMetadata` fails on 37.0). AGP 9.5: `compileSdkMinor = 1` (platform `android-37.1`).
- **`materialA2uiBasicCatalogV1(image, video, audioPlayer, functions, …)`:** the first four have no
  default; `MaterialA2uiBasicCatalogV1Defaults.image/video/audioPlayer { renderer }` and
  `A2uiBasicCatalogV1.Functions(context)` build them.
- **Own catalog:** `A2uiCatalog(catalogId, components, functions, themeSchema)` (compose-ui). An
  `A2uiCatalog`'s `components` and `functions` are public `List`s, so a catalog = basic catalog's
  lists + own `A2uiComponent`s (`name`, `description`, `properties`, `A2uiComponentScope.Content`;
  read a property with `properties[A2uiProperty.string("turn")]`). Catalogs are matched by **plain
  string equality** of `catalogId` (+ a few built-in aliases, `A2uiCoreSurfaceActor`): any id works.
- **A second `createSurface` with the same surface id throws** ("Surface '…' already exists"): a
  long-lived `A2uiMessageProcessor` feeds `createSurface` (and initial `updateDataModel`) once per
  surface id, and feeds only `updateComponents` on subsequent updates (`A2uiCoreSurfaceModel.updateComponents`
  validates each payload, clears per-component caches and updates the registry in place).
- **`updateDataModel`** (`A2uiJsonMessageParser.parseUpdateDataModel`):
  `{"version":"v0.9","updateDataModel":{"surfaceId":"…","path":"/","value":{…}}}`. `path` must start
  with `/` (defaults to `"/"`).
- **`ChoicePicker` and `TextField` two-way binding** (`A2uiBasicCatalogV1`): both call
  `properties.bindUpdater(ValueProperty)` and set `isEnabled = onValueChange != null` — `value` MUST
  be a data-model path object (`{"path": "/q_layout"}`) for the control to be interactive.
  `ChoicePicker` expects `options` (`[{"label","value"}]`), `value` (`List<String>` at path),
  `variant` (`mutuallyExclusive` | `multipleSelection`), `displayStyle` (`checkbox` | `chips`).
- **Action `context` path resolution** (`A2uiActionHandler` + `A2uiCoreDynamicEvaluator`): maps
  containing only `{"path": "/…"}` inside `action.event.context` are recursively resolved against the
  surface's data model before emitting `A2uiClientEventMessage`.
- The inbound queue is `Channel.UNLIMITED`: messages may be fed before `collectMessages()` runs.
- `A2uiClientEventMessage.type` is the action's `event.name`; `context` is the literal map from the
  server (`A2uiActionHandler`).
- On the emulator (T-079): Text, Column, Row, Card, Button (`default`, `borderless`, `primary`) render
  as Material 3 with the app's theme; a custom component sits in the flow like any other.

## What this means for T-079

The basic catalog has everything the controls need (Text, Row/Column, Card, Button). Since ADR 0048
the chat adds one own component, `ScreenPreview` (a turn's screen as a Remote Compose document), in
the catalog `urn:composecast:a2ui:chat:v1`. Go — with the Compose-alpha check above.
