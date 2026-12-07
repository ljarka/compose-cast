# 0042 — Mixed apps: host variables and typed app events

- Status: Accepted (2026-12-07, T-068; spike verified the same day)
- Date: 2026-12-07
- Relates to: [0035](0035-android-sdk-public-api.md) (public SDK), [0021](0021-version-negotiation.md)
  (compatibility), [0015](0015-screen-model-is-the-product.md) (model is the product)

## Context

Developers embed compose-cast screens in apps that own state (logged-in user, cart, settings).
Two directions were missing (T-068):

- **Native → document**: no way to change a value on the shown screen without a network round trip.
- **Document → native**: host actions arrive as names; the RC action **value** was dropped
  (`ComposeCastScreen` registered `addActionCallback { name, _ -> }`), so an event could not carry
  document state (selected tab, typed text).

RC alpha25 provides both primitives, verified by the T-068 spike (behavior 26 in
`docs/remote-compose.md`): `player.setUserLocalString/Int/Float/Color` update the played document
**in place** (named `USER:` variables declared at document level), and
`HostNamedActionOperation.runAction` delivers a typed value (INT / STRING / FLOAT / FLOAT_ARRAY)
via `valueId`. Traps: setters prepend `USER:` themselves, getters take the full name, missing names
throw `NoSuchElementException`.

## Decision

1. **Screen model (`protocol`)**: optional `host` block — `name → { type: float|text, default }`
   (int deferred: alpha25's DSL has no int→float text cast; color deferred). Validation: identifier
   names, type-checked defaults, unknown `{{host.x}}` binding = error with the JSON path. Bindings
   allowed where `{{values.x}}` is allowed today (text, number lists). The admin forms get the
   block from the model descriptors (ADR 0028).
2. **Renderer (`sdk-server/.../render/`)**: one named RC variable per host variable in `global { }`
   (behavior 18), default value; text binds through the existing dynamic-text path
   (`createTextFromFloat` for numbers, named `RcText` for text). Documents without `host` stay
   byte-identical.
3. **SDK (`sdk-android`)**: public `ComposeCastHostState` (no RC types): `set(name, Int|Float|String)`,
   Compose-state backed; `ComposeCastScreen`/`View`/`Flow` accept `hostState` (default null). Values
   set before load apply after `setDocument`; later sets apply in place (no refetch; scroll, state
   and animations stay). Unknown names logged once, never crash. The bridge hides the `USER:`
   prefix asymmetry and guards lookups (behavior 26).
4. **Typed app events**: `Action.Event(name, args: Map<String, String>)`, wire
   `event:<enc name>[?k=v&…]` (same grammar as `navigate`/`track`); `ActionCodec` decodes; old apps
   ignore unknown types (decode → null) so this is backward compatible. An event may carry a
   **value binding** (`{{host.x}}` / `{{values.x}}`): the renderer emits
   `hostAction(name, value: RcFloat|RcInteger|RcText)`; the SDK delivers it through an **additive**
   callback `onActionValue: ((Action, Any?) -> Unit)? = null` on `ComposeCastScreen`/`View`/`Flow`
   (value = Kotlin Int/Long/Float/String/FloatArray); `onAction` keeps its signature and semantics.
5. **Guide + sample**: "Mixed apps" chapter in `docs/guides/android-sdk.md` and a native bottom bar
   + server home showing the native cart count in the T-061 sample; demo screen `host` in both
   demo forms (byte-identical), Maestro flow step.

## Consequences

- Protocol and SDK changes are **additive** (optional fields, new action type, defaulted callback):
  installed apps and old servers keep working; a breaking change would still need a version bump
  (ADR 0035).
- The SDK owns the RC traps (prefix asymmetry, throwing getters, document-level declaration); app
  code never sees RC types (ADR 0002).
- Live screens and host sets coexist: data updates replace server-owned values by id; host-owned
  `USER:` variables are untouched by `applyUpdate` (spike: state survives).

## How to verify it still holds

- `compat-tests`: host screen golden + in-place update test (no HTTP refetch on host set).
- Emulator Maestro: native control changes the shown server text; server button delivers
  `Action.Event` with args and value to `onActionValue`.
- `./scripts/verify.sh` green; `docs/screen-json-format.md` documents `host` and `event`.
