# Playbook — upgrade Remote Compose

RC is alpha; semantics change between versions (alpha20 → alpha23 changed density scaling and
would have doubled sizes). Read first: [docs/remote-compose.md](../remote-compose.md),
[ADR 0003](../decisions/0003-embed-images-server-side.md), [ADR 0004](../decisions/0004-units-dp-and-sp.md).
Upgrade RC **alone**, never together with other dependencies.

1. **Latest version and what changed**: `./scripts/check-rc-release.sh` (also runs weekly in CI:
   a failed "Remote Compose release watch" run = new release). Read the
   [release notes](https://developer.android.com/jetpack/androidx/releases/compose-remote) for
   every version between ours and the new one; note API/behavior changes to re-check in step 3.
2. **Bump** `remote-compose` in `gradle/libs.versions.toml`; `./scripts/verify.sh --quick`.
3. **Re-check every known behavior in the new sources** (download as in docs/remote-compose.md, in a
   scratch dir):
   ```bash
   grep -rn 'ENABLE_IMAGE_URLS =' remote-core                          # ADR 0003
   grep -rn 'CHECK_DATA_SIZE =' remote-player-core                     # ADR 0003
   grep -rn -A2 'addBitmapUrl(@NonNull String url) {' remote-creation-core   # still 1x1?
   grep -rn -A6 'class HeightRcFloatModifier' remote-creation-core     # written() still needed?
   grep -rln 'getDensityBehavior' remote-core                          # ADR 0004 table
   grep -n 'DOCUMENT_API_LEVEL =' remote-core/androidx/compose/remote/core/CoreDocument.java
   grep -n -A12 'getMaxScrollPosition(' remote-core/androidx/compose/remote/core/operations/layout/modifiers/ScrollModifierOperation.java  # behavior 31
   grep -n -B2 -A4 'currentMaxWidth -=' remote-core/androidx/compose/remote/core/operations/layout/managers/RowLayout.java  # behavior 21 (wrap-height carousel)
   grep -c RestrictTo remote-creation-core/androidx/compose/remote/creation/dsl/RcDocCreator.kt
   ```
   For every file in the density list, read how DP mode treats constants vs expressions.
   Custom components (T-049, ADR 0033) lean on the RC JSON parser's internals:
   ```bash
   grep -n 'void parseComponent(' remote-creation-core/androidx/compose/remote/creation/json/RemoteComposeJsonParser.java  # RcJsonBridge
   grep -n "case '" remote-creation-core/androidx/compose/remote/creation/json/PathParser.java    # path commands (docs)
   ```
   `TiltSensor.kt` and `nestedLayerProblems` work around behavior 43: check whether `RemoteComposeView.setExternalFloat`
   redraws and `AndroidPaintContext.startGraphicsLayer` keeps a stack of layers now.
   `Reactions.kt` works around behavior 44: check whether `PlaySound` is an action now and whether `ImpulseOperation` asks
   for frames by itself.
   Internals are reached by name (`sdk-server/.../render/RcInternals.kt`, since alpha25):
   ```bash
   grep -n 'value class RcColor' remote-creation-core/androidx/compose/remote/creation/dsl/RcTypes.kt
   grep -n 'fun Modifier.graphicsLayer(' remote-creation-core/androidx/compose/remote/creation/dsl/Modifier.kt   # file class RcModifiers
   grep -n 'fun Modifier.toRecordingModifier' remote-creation-core/androidx/compose/remote/creation/dsl/RcScope.kt   # file class RcScopes
   ```
   If a public replacement appeared, use it and drop the lookup.
   The player's frame clock is refreshed on touch down by name (`sdk-android/.../FreshClockPlayer.kt`,
   ADR 0053, 2026-12-18): check `mFrameTimeNanos` and `mStart` still exist in
   `remote-player-view/.../platform/RemoteComposeView.java` and the bug is still there (ADR 0053
   "How to verify").
   Then `./gradlew :sdk-server:test :server-app:test`: `JsonScreensTest` fails on any demo component
   that broke (`brokenComponents()`). Fix the body, set its `rcVersion` (resources + `examples/`) to
   the new release. Stored components of users are re-validated at server start: broken ones are
   logged and skipped, never fatal.
4. **Screenshots** — `./gradlew :compat-tests:verifyRoborazziDebug`. On a diff, open
   `compat-tests/build/outputs/roborazzi/*_compare.png` and decide: did RC content change, or only the
   Material3 frame? Fix the renderer; re-record only for intended changes.
5. **Device** — [verify-on-emulator.md](verify-on-emulator.md). **Ripple** (remote-compose.md
   behavior 27, misplaced on alpha25): hold a press on a tile low on a screen (owner's `inpost`) and
   record it (`adb shell screenrecord`); the circle must start under the finger. Also check
   `grep -n -A8 'boolean onTouchDown' …/modifiers/RippleModifierOperation.java` and whether
   `ClickModifierOperation` still starts its ripple in `onClick` (b/585818680: two ripples).
6. **Docs** — ADR 0004 table (new column), `docs/screen-json-format.md` → Custom components (whitelist, RC JSON rules), `docs/remote-compose.md` (current version, re-verified
   facts), `docs/history.md`, version in root `AGENTS.md`, README status line and the README's Remote Compose badge.
7. `./scripts/verify.sh`.
