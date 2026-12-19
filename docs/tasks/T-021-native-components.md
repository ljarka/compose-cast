# T-021 — Text input & native components: RC `TextInputLayout` first, `CustomComponent` for map/video

Status: done · Roadmap: Etap 10 / S7 · Depends on: T-012, T-017 · Module: protocol, sdk-server, sdk-android, server-admin, preview-renderer

## Goal

A server-defined **search/text field** that drives a data-source parameter, using RC's own text
input (alpha25). Native views (map, video, web view) through `CustomComponent` remain the extension
point for what RC cannot draw — demo-only until a real integration needs one (ADR 0040).

## Why (rewritten 2026-12-07 after the alpha24/25 gap audit)

- **RC alpha25 has native text input** — the old premise ("no text-input operation; needs a native
  view through `Custom`", verified alpha23) is **superseded**. `TextInputLayout(text: RcText,
  keyboardType, imeAction, singleLine, commitOnEveryKeystroke, maxLength, filter, hint,
  autoCorrect, capitalization, contentType, content)` + `EditableText(…)`; `LAYOUT_TEXT_INPUT = 60`,
  registered from API level 7 in `PROFILE_ANDROIDX_EXPERIMENTAL` — our profile 513 / level 8
  permits it. The View player **auto-installs `AndroidTextInputSupport`**: an `EditText` overlay
  styled from the bound text component, edits written back into the document string (every binding
  updates), dismissed on IME action / focus loss / outside touch. All verified in the published
  alpha25 sources — [gap audit](../remote-compose.md#alpha24alpha25-gap-audit--beyond-the-alpha23-catalog-verified-2026-12-07).
- `Custom(config, properties)` is now **`CustomComponent(config, modifier, properties:
  List<RcCustomProperty>, content)`** (`@ExperimentalRemoteCreationApi`);
  `player.setCustomSupport(AndroidCustomContext)` unchanged. Rule 1 holds: both paths are RC's own.
- RC JSON also parses `textinput` / `editabletext` (custom components, T-049 whitelist review).

## Compatibility gate (design item — applies to every task emitting post-alpha23 ops)

- The player **throws** `RuntimeException("Unknown operation encountered …")` on opcodes outside
  its map (`RemoteComposeBuffer` parse loop); the "unknown ops are skipped" comments refer to
  *building* the map, not parsing. An **alpha23 player fails on op 60** — and on every other new op
  (rcDoc 121, 3D 110–120, property bundle 95/96, clip-path 109, …). Verified alpha25 sources.
- Version negotiation (ADR 0021) **cannot detect this**: `DOCUMENT_API_LEVEL = 8` in alpha23 and
  alpha25 alike. `X-Composecast-Player-Version` carries the built-with RC version by default since
  **T-072** (the signal exists); the **policy** — server parses it, gates new-op components per
  client version or answers 426 — is this spike's ADR amending 0021.
- The published **preview-renderer image (v0.9.1) plays with the alpha23 player** — re-publish it
  with alpha25 before text-input screens can render in the admin phone preview.

## Spike questions (answer from sources + PoC, record in `docs/remote-compose.md`)

**A. RC text input (first):**
1. **Submit path** — how does the typed text reach our action routing? Candidates: declare the
   editable string as a named string in `Global {}` (behavior 18) and read
   `player.getNamedString(name)` when a submit `hostAction` fires; `HostNamedActionOperation.valueId`
   (behavior 5); `TextInputSession.getText()`. Does anything notify the host on IME action (no
   dispatch found in `AndroidTextInputSupport` sources)?
2. **Robolectric** — does the `EditText` overlay inflate/paint under Robolectric (goldens!)? Hint
   styling? Capture the closed state (field + hint); the editing state if possible.
3. **Emulator** — IME types, capitalization/filters, `commitOnEveryKeystroke` vs `COMMIT_ON_DONE`,
   focus loss, outside touch, single vs multiline; **live data updates while editing** (`applyUpdate`
   replaces `TextData` by id — can it clobber the typed text? behaviors 20–21, ADR 0029).
4. **Old-player degradation** — confirm the throw on an alpha23 player; pick the capability gate
   (above) and verify an old client gets the agreed behavior, not a crash.

**B. `CustomComponent` (only when a use case appears):**
5. `AndroidCustomContext` lifecycle: create/measure/position/destroy; properties + touch; write-back
   into a document variable; Robolectric placeholder; emulator. (Original spike questions 1–3.)

## Design (after the spike)

- Model: `textField { name, placeholder, keyboard: text|number|email|…, imeAction: search|go|done,
  singleLine, maxLength, submitAction }` → `TextInputLayout` with a named editable string;
  `search { … }` = textField + submit (button, or IME action if a host notification exists).
- Submitted values travel as action params (`navigate:search?q=…`): the SDK reads the named string
  and appends it (exact mechanism per spike A1); the server binds `{{params.q}}` to the data source.
- Renderer: new `render/TextInput.kt` (rule R1); admin palette entry + property form; component
  image cut from the phone preview (T-057 flow).
- Capability gate implemented **before** emission; preview-renderer image re-published.
- Map/video/webView: `CustomComponent` factories in `sdk-android` behind a registry
  (`ComposeCastNativeComponents`), unknown type → fallback child (`content`).
- New ADR: text input via RC + native components via `CustomComponent` (relation to ADR 0001/0021).

## Acceptance criteria

- Spike answers recorded in `docs/remote-compose.md`; go/no-go ADR (text input expected go; native
  views deferred until a use case).
- A search screen: typing + submit navigates to `/screens/search?q=…` results (data-source param),
  verified on the emulator; goldens (closed field + hint) recorded and looked at.
- An alpha23-player client gets the agreed graceful behavior (gate / 426), not a crash.
- Admin phone preview renders the search screen (new preview-renderer image).

## Docs to update

ADR, `docs/remote-compose.md`, `sdk-android/AGENTS.md`, `protocol/AGENTS.md`,
`docs/feature-checklist.md` (Etap 10), `docs/history.md`, specs if a choice changed.

## Result (2026-12-19)

Done via RC alpha25 `TextInputLayout` (op 60) + `X-Composecast-Player-Version` capability gate
([ADR 0056](../decisions/0056-text-input-and-rc-version-gate.md), `docs/remote-compose.md`
behavior 38). `Component.TextField` allocates named `input:<name>` strings in `global { }`;
`{{inputs.<name>}}` works in sibling texts and action params/payloads/args (resolved on device via
`player.getNamedString`). Alpha23 and legacy `"1.0"` clients receive HTTP `426` on `TextField`
screens. `CustomComponent` native views (map/video/webview) are deferred until a real integration
needs one (ADR 0040).

## Out of scope

Arbitrary app-provided native widgets (later: plugin API); form validation/submit (T-034 builds on
this); iOS (ADR 0022).
