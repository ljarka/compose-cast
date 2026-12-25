# Architecture Decision Records

One decision per file: why the code is the way it is. Read the ADRs that touch the area you are
changing **before** changing it; if you change a decision, write a new ADR that supersedes the old
one (never silently contradict an accepted ADR).

| ADR | Title | Status |
|---|---|---|
| [0001](0001-remote-compose-wire-format.md) | Remote Compose is the Android wire format and renderer | Accepted |
| [0002](0002-confine-restricted-remote-compose-api.md) | Confine the restricted Remote Compose API | Accepted |
| [0003](0003-embed-images-server-side.md) | Embed images in documents on the server | Accepted |
| [0004](0004-units-dp-and-sp.md) | Units: DP density behavior + sp font expressions | Accepted |
| [0005](0005-player-view-wrapper.md) | Wrap `remote-player-view` instead of `remote-player-compose` | Accepted |
| [0006](0006-screenshot-tests-as-goldens.md) | Screenshot tests are the golden compatibility tests | Accepted |
| [0007](0007-ios-strategy-spike.md) | iOS: decide by spike between RC player and DivKit | Superseded by 0022 |
| [0008](0008-server-side-data-sources.md) | External APIs are bound on the server (data sources) | Accepted |
| [0009](0009-documentation-for-agents.md) | Documentation structure for AI agents | Accepted |
| [0010](0010-executable-rules-verify-tasks.md) | Executable rules, one verify command, playbooks, task queue | Accepted |
| [0011](0011-admin-storage-format.md) | Admin panel: JSON files on disk as storage format | Superseded by 0016 |
| [0012](0012-admin-ui-technology.md) | Admin panel: Freemarker + HTMX web UI | Accepted |
| [0013](0013-admin-preview.md) | Admin panel: draft preview via in-memory screen + QR code | Accepted |
| [0014](0014-admin-change-history.md) | Admin panel: append-only JSON snapshot log for change history | Superseded by 0016 (rollback semantics kept) |
| [0015](0015-screen-model-is-the-product.md) | The serializable screen model (`ScreenDefinition`) is the product | Accepted |
| [0016](0016-admin-storage-sqlite.md) | Admin panel storage: SQLite, accounts, two deployment modes | Accepted |
| [0017](0017-apps-in-own-repositories.md) | Apps live in their own repositories, built without framework code changes | Accepted (distribution: 0018; milestone dropped by 0038) |
| [0018](0018-distribution-like-immich.md) | Distribution like Immich: release assets + GHCR image + Maven Central SDK | Accepted; Maven Central part superseded by 0019 |
| [0019](0019-self-hosted-maven-reposilite.md) | Android artifacts on a self-hosted Maven repository (Reposilite on the VPS) | Accepted |
| [0020](0020-component-tree-and-modifiers.md) | Component tree (column/row/box) and a fixed box-model modifier | Accepted |
| [0021](0021-version-negotiation.md) | Client–server version negotiation (compatibility policy) | Accepted |
| [0022](0022-android-only.md) | Android only: iOS is out of scope | Accepted (amended by 0040, 0041: experimental iOS sample in `examples/ios-preview/`) |
| [0023](0023-module-structure.md) | Small modules, each with its own AGENTS.md; dependency direction | Accepted |
| [0024](0024-generic-preview-app.md) | Preview in a generic "compose-cast Preview" app | Accepted (amends 0013) |
| [0025](0025-owner-app-built-by-github-actions.md) | The owner's app is built by GitHub Actions in its exported repository | Accepted; deferred by 0040 |
| [0026](0026-preview-connect-page.md) | The Preview app connects through the server's `/connect` page | Accepted |
| [0027](0027-draft-preview-ids.md) | Draft previews: one unguessable screen id per preview | Accepted (amends 0013) |
| [0028](0028-visual-editor-htmx-server-state.md) | Visual editor: HTMX, editor state on the server, forms from the model's descriptors | Accepted |
| [0029](0029-live-screens-websocket-data-updates.md) | Live screens: WebSocket + RC data-update documents (opt-in per screen) | Accepted |
| [0030](0030-live-draft-previews.md) | Live draft previews: one preview per editor and screen, updated on every save | Accepted (amends 0027, 0013) |
| [0031](0031-app-bundle-format.md) | App bundle format (templates now, export/import later) | Accepted |
| [0032](0032-phone-preview-rendered-by-robolectric.md) | Phone preview in the panel: the real player under Robolectric, optional amd64 service | Accepted |
| [0033](0033-custom-components-raw-rc-json.md) | Custom components: raw RC JSON bodies, versioned by RC release (amends 0015) | Accepted (amended by 0034) |
| [0034](0034-component-designer.md) | Component designer: draw components on an artboard, compiled to RC JSON (amends 0033, 0012/0028) | Accepted |
| [0035](0035-android-sdk-public-api.md) | Three-tier Android mobile architecture: public SDK, shell, zero-code apps (amends 0017, 0018) | Accepted |
| [0036](0036-ai-screen-authoring.md) | AI screen authoring preserves server-owned configuration | Accepted |
| [0037](0037-json-code-editor-codemirror.md) | JSON code editor: CodeMirror 5 from the CDN over the existing textarea | Accepted (amended by 0046: vendored) |
| [0038](0038-weather-app-not-a-milestone.md) | The weather app is no longer a milestone (amends 0017) | Accepted |
| [0039](0039-no-screen-kts-scripting.md) | No `.screen.kts` scripting: the `server-scripting` module is removed | Accepted |
| [0040](0040-developers-first-and-remote-compose-showcase.md) | Developers first, and a showcase of Remote Compose (mission change) | Accepted (order of purposes and success criteria amended by 0076) |
| [0041](0041-experimental-ios-preview-via-rc-players.md) | Experimental iOS preview app via `yschimke/rc-players` (amends 0022) | Accepted |
| [0042](0042-mixed-apps-host-variables-and-events.md) | Mixed apps: host variables and typed app events | Accepted |
| [0043](0043-admin-granat-visual-language.md) | Admin visual language: „granat + piasek" (ink & signal); supersedes the teal-accent note | Accepted |
| [0044](0044-admin-compact-create-bar.md) | Admin Screens: compact create bar replaces the two action-cards (amends 0043) | Accepted |
| [0045](0045-no-logo-in-admin-settings.md) | No logo in the admin's App Settings: developers own their app's icon (amends 0016) | Accepted |
| [0046](0046-vendored-admin-assets.md) | Admin assets vendored: HTMX and CodeMirror served by the panel, no CDN (amends 0012, 0037) | Accepted |
| [0047](0047-a2ui-only-for-the-authoring-chat.md) | A2UI only for the authoring chat in the Preview app; screens stay Remote Compose | Accepted (scope widened by 0048) |
| [0048](0048-agent-turns-as-a2ui-surfaces.md) | Agent turns as A2UI surfaces with a compose-cast chat catalog (`ScreenPreview` plays each turn's RC document) | Accepted |
| [0049](0049-client-side-image-loading-with-coil.md) | Client-side image loading with Coil and `USER:image:` named bitmaps (amends 0003) | Accepted |
| [0050](0050-ai-lessons-approved-by-people.md) | The screen AI keeps lessons from its fixed mistakes, approved by people | Accepted |
| [0051](0051-ai-creates-empty-navigate-targets.md) | The screen AI knows the app's screens and may create empty ones as navigate targets (extends 0036) | Accepted |
| [0052](0052-inspiration-images-in-the-phone-chat.md) | Inspiration images in the phone chat, kept with their message; only the newest goes to the model | Accepted |
| [0053](0053-sdk-refreshes-the-player-clock-on-touch-down.md) | sdk-android refreshes the RC player's clock on touch down (RC alpha25 bug workaround) | Accepted |
| [0054](0054-device-dynamic-values.md) | On-device dynamic values (`{{device.*}}`, themed colors, `showIf`) | Accepted |
| [0055](0055-gestures-haptics-and-effects.md) | Gestures, haptics as host actions, and paint-only effects | Accepted |
| [0056](0056-text-input-and-rc-version-gate.md) | Text input via RC `TextInputLayout` and player RC-version capability gate (amends 0021) | Accepted |
| [0057](0057-host-lists-for-on-device-data.md) | Host lists: server-driven lists of on-device data (extends 0042) | Accepted |
| [0058](0058-app-template-is-a-plain-android-app.md) | The app template is a plain Android app with the SDK (amends 0017/0018) | Accepted |
| [0059](0059-phone-preview-on-by-default.md) | The admin's phone preview is on by default (amends 0032) | Accepted |
| [0060](0060-mcp-tools-for-agents.md) | MCP tools for agents: `server-mcp`, personal agent tokens, stateless HTTP | Accepted |
| [0061](0061-native-app-chrome-toolbar-and-bottom-navigation.md) | Native app chrome from the server: toolbar per screen, one bottom navigation (refines 0035 R13; shell controls amended by 0064) | Accepted |
| [0062](0062-several-apps-per-server.md) | Several apps on one server under `/{slug}`, roles per app (supersedes mission principle 4) | Accepted |
| [0063](0063-mcp-builds-whole-apps.md) | MCP agents build whole apps: create_app (server admin), brand, home screen, components, media | Accepted |
| [0064](0064-preview-controls-in-sticky-notification.md) | Toolbar controlled entirely by the admin panel; Preview controls in a sticky notification (amends 0061) | Accepted |
| [0065](0065-live-links-and-updates.md) | Live links (`/{alias}` → app, changeable) and the `/updates` channel | Accepted |
| [0066](0066-public-play-page.md) | `/play`: an app in the browser on the community Wasm player (a preview, not a client) | Accepted |
| [0067](0067-app-events-to-a-webhook.md) | `event` actions go to a webhook per app, which may answer with the next action | Accepted |
| [0068](0068-play-password.md) | One optional password for `/play` (amends 0066) | Superseded by 0069 |
| [0069](0069-server-password.md) | One optional password for the whole server (supersedes 0068) | Accepted |
| [0070](0070-3d-models-from-glb-files.md) | 3D models from `.glb` files, read on the server | Accepted |
| [0071](0071-carousel-that-rests-on-pages.md) | `carousel`: pages swiped with a finger that come to rest on a page | Accepted |
| [0072](0072-tilt-follows-the-phone.md) | `modifier.tilt`: components that follow the tilt of the phone; one graphics layer at a time | Accepted |
| [0073](0073-sounds-and-particles-answer-a-gesture.md) | `modifier.sound` and `modifier.particles`: a sound or confetti after a tap | Accepted |
| [0074](0074-include-a-screen-in-other-screens.md) | `include`: one screen as a part of others, put together on the server | Accepted |
| [0075](0075-plural-forms-picked-on-the-device.md) | `plurals`: word forms for a number, picked by the player | Accepted |
| [0076](0076-showcase-of-remote-compose-first.md) | The showcase of Remote Compose comes first | Accepted (amends 0040) |

## Template

```markdown
# NNNN — Title

- Status: Proposed | Accepted | Superseded by NNNN
- Date: YYYY-MM-DD

## Context
What forces the decision; facts verified (with versions).

## Decision
What we do.

## Consequences
What gets easier/harder; rules agents must follow.

## How to verify it still holds
Command, test or check that proves the decision is still implemented / still necessary.
```
