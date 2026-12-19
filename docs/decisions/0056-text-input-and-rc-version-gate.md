# 0056 — Text input via RC `TextInputLayout` and player RC-version capability gate

- Status: Accepted (amends 0021)
- Date: 2026-12-19

## Context

T-021 adds server-defined text input (e.g. a search field driving a data-source parameter) and
evaluates native views via `CustomComponent`. Verified in the published RC `1.0.0-alpha25` sources
(`docs/remote-compose.md`, behavior 38):

- RC alpha25 includes native text input: `TextInputLayout` (`LAYOUT_TEXT_INPUT = 60`, API level 7+,
  `PROFILE_ANDROIDX_EXPERIMENTAL`) and the View player's auto-installed `AndroidTextInputSupport`
  (an `EditText` overlay styled from the bound `CoreText`, writing edits back into `RemoteComposeState`
  on every keystroke or on IME action / focus loss / outside touch).
- Touching outside the editor (e.g. tapping a Search/Submit button) triggers
  `AndroidTextInputSupport.onTouchDown` → `dismiss(true)` → `session.setText(...)` **before** the
  button's click runs, and does not consume the touch. Pressing the IME action key only dismisses
  and commits; it does not fire a host action.
- `RemoteComposePlayer.getNamedString(name)` reads the current value of any `remoteNamedText`
  declared in `global { }`, and `HostNamedActionOperation` (`STRING_TYPE`) passes a string variable's
  current value to host action callbacks.
- **Compatibility gate:** `RemoteComposeBuffer`'s parse loop throws `RuntimeException("Unknown
  operation encountered …")` on opcodes outside its map. Both alpha23 and alpha25 report
  `DOCUMENT_API_LEVEL = 8`, so API-level negotiation (ADR 0021) cannot protect alpha23 players from
  op 60 (`LAYOUT_TEXT_INPUT`) or future post-alpha23 ops. `X-Composecast-Player-Version` carries
  the built-with RC version since T-072 (pre-T-072 clients sent `"1.0"`).

## Decision

1. **Text input uses RC `TextInputLayout` (go).** Add `Component.TextField` (`@SerialName("textField")`)
   with `name`, `value`, `placeholder`, `keyboard`, `imeAction`, `multiLine`, `maxLength`, `filter`,
   `capitalization`, `autoCorrect`, `commitOnDone`, `modifier`.
2. **Named inputs & `{{inputs.<name>}}` submit path.** Each `TextField` allocates a named RC string
   `"input:<name>"` in `global { }` (`remoteNamedText`). Text components may bind `{{inputs.<name>}}`
   for live on-device mirroring; actions (`Navigate` params, `Track` params, `Custom` payload, `Event`
   args/value) may bind `{{inputs.<name>}}`. On Android, `ComposeCastScreen` resolves `{{inputs.<name>}}`
   via `player.getNamedString("input:<name>")` before delivering the decoded `Action` to the app.
3. **RC-version capability gate (amends ADR 0021).** `ScreenDefinition.requiredRcVersion()` returns
   the minimum RC version needed by the screen's components (`1.0.0-alpha25` when a `TextField` is
   present, `null` for alpha23-compatible screens). When a request carries `X-Composecast-Player-Version`
   and it is unparseable (e.g. pre-T-072 `"1.0"`) or older than `requiredRcVersion()`, the server
   throws `UnsupportedClientVersionException` → HTTP `426 Upgrade Required` instead of emitting a
   document that would crash the player. Requests without the header (e.g. `curl`, default
   `RenderContext()`) render unrestricted, matching ADR 0021's fallback for missing API level.
4. **Native views via `CustomComponent` (deferred).** No real integration needs a map, video, or
   web view yet (ADR 0040). Keep `CustomComponent` deferred until a concrete app integration asks
   for one.

## Consequences

- Installed alpha23 apps and pre-T-072 clients never crash on screens containing `TextField`: they
  receive `426 Upgrade Required` and show the upgrade prompt.
- Future post-alpha23 features (T-022: nested docs, 3D, etc.) extend `requiredRcVersion()` with
  their minimum RC version through the same gate.
- The admin phone preview (`preview-renderer`) must run on RC alpha25+ to render `TextField` screens.

## How to verify it still holds

- `RcVersionTest`, `TextInputTest` (`protocol`), `TextInputRenderTest` (`sdk-server`),
  `HostActionsTest` (`sdk-android`), `TextInputTest` + `effects`/`search` goldens (`compat-tests`),
  and `RoutingTest` (426 for `X-Composecast-Player-Version: 1.0.0-alpha23` / `1.0` on `search`).
