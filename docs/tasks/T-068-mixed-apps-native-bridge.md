# T-068 — Mixed apps: a two-way bridge between native code and server-driven screens

Status: done (2026-12-07) · Roadmap: I2 · Depends on: T-059 (`ComposeCastView`/`ComposeCastFlow`), T-061 (SDK guide + sample) · Module: protocol, sdk-server, sdk-android, docs

## Goal

An Android developer builds a **mixed app**: native screens and compose-cast screens side by side,
and native code and a server-driven screen talk to each other in both directions **without
refetching the document**. Documented as one chapter of `docs/guides/android-sdk.md` with a runnable
sample, so it is the first thing a developer finds ([ADR 0040](../decisions/0040-developers-first-and-remote-compose-showcase.md):
developers first).

## Why

Developers rarely hand over a whole app to server-driven UI; they embed a home, promo or info screen
in an app that has its own state (logged-in user, cart, settings). Today:

| Direction | What exists | Gap |
|---|---|---|
| Native app hosts a server screen | `ComposeCastView` (one screen), `ComposeCastFlow` + `ComposeCastNavigator` (back stack) anywhere in a Compose tree | — (only docs) |
| Document → native | Host actions: `Action.Navigate` (interceptable), `OpenUrl`, `Track`, `Custom(payload)`, `onAction` returns `true` = handled | **The action's value is dropped**: `ComposeCastScreen.show()` registers `addActionCallback { name, _ -> … }`; RC's `CoreDocument.ActionCallback.onAction(name, value: Object?)` carries a payload (`HostNamedActionOperation` `valueId`, `docs/remote-compose.md` → Behaviors). No typed, named app event with arguments |
| Native → document | Query params (`params` → server re-render), `reloadKey` | **No way to change a value on the shown screen** (cart count, user name, a toggle the app owns) without a network round trip |
| Native view inside a document | none | RC `Custom` + `RemoteComposePlayer.setCustomSupport(AndroidCustomContext)` → **T-021** (out of scope here, linked from the guide) |

The RC player already supports the missing direction (verified in the alpha25 sources,
`4b0d353e601^`, 2026-12-06): `RemoteComposePlayer.setUserLocalString/Int/Float/Color/Bitmap(name, value)`
and `getStateUpdater()` (`StateUpdater.setUserLocalInt/Float/Color/Bitmap`, `setNamedLong`) override
**named** variables in the `USER:` domain; documents declare them with `remoteNamedInteger/Float/Text/Color`
(creation side). All are `@RestrictTo(LIBRARY_GROUP)` → confined to `sdk-server/.../render/` and
`sdk-android` (rule 2, ADR 0002).

**Known trap** (`docs/remote-compose.md` → Behaviors #18): named variables written **inside a layout
container** lose their name (`Variable USER:x not found`); the renderer must emit them at document
level. Verify every claim below in the sources before building on it (rule 3) and record new facts.

## Design (proposal — confirm with a spike first, then an ADR)

1. **Host variables in the screen model** (`protocol`): a screen declares
   `"host": { "cartCount": { "type": "int", "default": 0 }, "userName": { "type": "text", "default": "" } }`;
   components bind with `{{host.cartCount}}` in text, and in `visibility`/conditions where the model
   already supports variables. Validation: unknown `host.x` → error with the JSON path. The admin
   panel's forms get the `host` block for free from the model descriptors (ADR 0028).
2. **Renderer** (`sdk-server/.../render/`): one named RC variable per host variable at document
   level (trap #18), default value, bound text via RC text expressions. Golden screenshot with defaults.
3. **SDK, native → document** (`sdk-android`): a small state object, no RC types in the public API:
   ```kotlin
   val host = rememberComposeCastHostState()           // or ComposeCastHostState()
   host["cartCount"] = 3                               // Int / Float / String / Color(Int)
   ComposeCastView(client, "home", hostState = host)   // also on ComposeCastFlow / ComposeCastScreen
   ```
   Values set before the document loads are applied after `setDocument`; changes apply in place
   (no refetch, scroll and state kept). Unknown names are logged once, never crash.
4. **SDK, document → native**: deliver the action value. Extend the action protocol with a typed
   app event, e.g. `Action.Event(name, args: Map<String, String>)` (wire: `event:<name>?k=v`, codec in
   `protocol`), and pass RC's `value` through so an event can carry a value from the document's state
   (e.g. the selected tab). Older apps ignore unknown actions already (logged), so this is compatible;
   check the version negotiation (ADR 0021) for a capability flag.
5. **Guide + sample:** chapter "Mixed apps" in `docs/guides/android-sdk.md` and in the T-061 sample
   app: a native bottom bar + a server-driven home that shows the native cart count (native → doc)
   and asks the app to open the native cart (`Action.Event("openCart")`, doc → native); a native
   screen pushed from a `ComposeCastFlow` and back. Diagram of the three directions.
6. **Showcase:** a demo screen `host` in `examples/demo` + `demo/` (both forms, byte-identical), the
   `app-template` shell sets a sample host value so it is visible on the emulator.

## Steps (files to touch)

1. Spike: a hand-written document with a named int at root + `setUserLocalInt` on the emulator;
   record the result (works / traps) in `docs/remote-compose.md`.
   **Spike notes (2026-12-07, alpha25 published sources):** `HostNamedActionOperation.runAction`
   (98–112) resolves `valueId` by `mType`: INT → `getInteger`, STRING → `getFromId`, FLOAT →
   `getFloat`, FLOAT_ARRAY → `getFloats`, then `context.runNamedAction(textId, value)`. So a
   document→native event can carry a typed RC value (incl. a named/edited string) — the
   `Action.Event` design can reference a value id, not only string args.
   **Spike PASSED (2026-12-07, Robolectric, scratch project outside the repo):** named `USER:`
   variables declared in `global { }` + `setUserLocalString/Int` update the played document **in
   place** (bound text repaints, no second `setDocument`; pixel-diff proof); getters take the full
   `USER:`-prefixed name while setters prepend it themselves; missing names throw
   `NoSuchElementException` (behavior 26). Emulator recovered (crash-consent dialog was the blocker;
   crashpad db cleaned) for the later device PoC.
2. ADR (next free number): host variables + app events (protocol shape, compatibility).
3. `protocol` (`ScreenDefinition`, validation, `Action` + `ActionCodec`), `sdk-server` render, goldens.
4. `sdk-android`: host state, value pass-through, `explicitApi()` docs, unit tests, R8 rules if needed.
5. Guide chapter, sample, demo screen, Maestro flow step.

## Acceptance criteria

- On the emulator: changing the host value in native code updates the text on the shown server
  screen in place (no HTTP request — check the server log) and survives rotation.
- Tapping a server button delivers `Action.Event("openCart", args)` to `onAction` with its arguments;
  an RC state value reaches native code through an event.
- `docs/guides/android-sdk.md` → "Mixed apps" lets a developer do both directions from scratch; the
  sample app builds in `verify.sh` (T-061's check).
- Screenshot tests for the demo screen; `docs/screen-json-format.md` documents `host` and `event`.

## Out of scope

Native Android views rendered **inside** a document (RC `Custom`, T-021) — the guide links to it.
Two-way data binding to the server (forms, T-034).
