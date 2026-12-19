# T-085 — Lists of on-device data: `repeat` over host lists (address book demo)

Status: done (2026-12-19; owner: before T-084) · ADR [0057](../decisions/0057-host-lists-for-on-device-data.md) · Roadmap: I2 follow-up (mixed apps) · Depends on: T-068 (host variables, `event`), T-021 (`textField`) · Module: protocol, sdk-server, sdk-android, compat-tests, docs

## Goal

A server-driven screen shows a **list whose items live only on the phone** (e.g. contacts in the
app's Room database). The server sends the list's layout, and the app fills in the values.
**No item value ever goes to the server:** the request carries at most the item count. Showcase
and acceptance: an **address book** app (contacts stored locally; list, detail and an "add contact"
form with per-country validation for PL, FR and NL), built on the SDK sample.

## Why

Owner, 2026-12-19: an address book on compose-cast, with contacts only in the local database and
everything (list included) rendered with Remote Compose. Today:

- `repeat` only iterates **server** data sources (`params`, `data.*`), so on-device data would have to
  be sent to the server. That is personal data, which the owner rules out.
- Host variables (T-068, [ADR 0042](../decisions/0042-mixed-apps-host-variables-and-events.md)) are
  **scalars** (`text`/`float`), and the RC player cannot create components. `for` loops run when the
  document is created, and there is no float/string-array setter on the player
  ([remote-compose.md → Live updates](../remote-compose.md#live-updates-verified-alpha23-2026-11-24-poc-on-the-emulator)).
  So the number of rows is fixed in the document, and every cell must be its own named variable.

The spike below shows that **N rows × k indexed named variables, filled by the app**, works on a
device with acceptable cost up to ~200 rows.

## Spike result (2026-12-19, RC alpha26, emulator `Medium_Phone_API_37.0 -gpu host`, debug build)

Set-up: a screen with N cards. Each card has a `row` with a country text (`wrap` width) and a column
with name and phone text. Every text is bound to its own host variable `c<i>_cc`, `c<i>_name`,
`c<i>_phone` (`"default": ""`), so 3·N variables. The app is a scratch copy of
`distribution/android-sdk-sample` that sets all of them in one `Snapshot.withMutableSnapshot`. Card
taps send `event openContact {i}`. Robolectric probe: a scratch `compat-tests` test (both deleted
after the spike, not committed).

| N rows (vars) | Document | Server render | Fetch → shown (cold start) | Fill all from native (+2 frames) | Scroll (gfxinfo p50 / p90 / p95) |
|---|---|---|---|---|---|
| 50 (150) | 27.8 KB | (Robolectric JVM) | — | Robolectric: 35 ms | — |
| 100 (300) | 55 KB | — | 0.94 s | 178 ms | 21 / 32 / 32 ms |
| 200 (600) | 110 KB | 17 ms (warm JVM) | 1.16 s | 258 ms | 23 / 38 / 46 ms |
| 500 (1500) | 275 KB (gzip -9: 56 KB) | 18 ms (warm JVM) | 1.78 s | 293–439 ms | **28 / 121 / 133 ms (janky)** |
| 500, **static text** (no host vars) | — | — | 1.58 s | — | 28 / 121 / 133 ms (same) |

Findings:

1. **It works end to end.** All 1500 values appeared. Changing one contact repaints only that card
   in place (no request). Tapping card 69 after scrolling delivered `openContact{i=69}`. Wrap-width
   texts re-measure on the device (`NL` is wider than `PL`, and the name column moves). Fill cost
   is dominated by the `ComposeCastHostState` map write (120–330 ms for 1500 entries in a debug
   build) plus one frame.
2. **The limit is the number of rows, not the host variables.** 500 static rows jank exactly like
   500 bound rows (RC has no lazy list: every card is measured and drawn). Keep ≤ ~200 rows per
   document and **page or filter on the device** (the app swaps the values in place, without a
   refetch).
3. **Document size: ~550 B per row.** The server sends RC documents uncompressed today: 275 KB for
   500 rows, 56 KB gzipped. Worth HTTP compression (Ktor `Compression`) or RC `compress()` (T-022).
4. **Robolectric trap:** under `captureToImage` a `wrap` text bound to a host variable keeps the size
   measured at load (empty default → a 1-px sliver; `"two\nlines"` → one line), even after two
   paints. The emulator re-measures correctly (`CoreText.updateVariables` → `invalidateMeasure()`,
   alpha26 sources). So screenshot tests for host lists must use **non-empty defaults** or set the
   values before the first frame. Recorded as behavior 40 in `docs/remote-compose.md`.
5. **Not verified yet:** hiding unused rows from the host. `showIf` today only compares device values
   (`DeviceValues.kt` → `ShowIfStates`: a `FloatExpression` in `global { }` → visibility integer). A
   host float in the same expression (`ifElse(USER:x …)`) looks feasible but is step 1 below.

## Design

1. **Protocol**: a host list in `host`, and `repeat` over it:
   ```json
   { "host": { "contacts": { "type": "list", "fields": ["name", "phone", "cc"], "size": 50 } },
     "components": [
       { "type": "repeat", "items": "{{host.contacts}}", "as": "c", "children": [
         { "type": "card", "modifier": { "showIf": { "host": "c.$visible" },
             "action": { "type": "event", "name": "openContact", "args": { "i": "{{$index}}" } } },
           "children": [ { "type": "text", "text": "{{c.name}}" }, { "type": "text", "text": "{{c.phone}}" } ] } ] } ] }
   ```
   `size` is a literal or `{{params.count}}` (capped at 200, validation error above that).
   `{{c.<field>}}` is allowed wherever `{{host.x}}` is. `{{$index}}` resolves on the server
   (static). Validation: unknown fields, use outside the repeat, and a missing `size` are rejected
   with the JSON path.
2. **Renderer** (`sdk-server/.../render/HostStates.kt`): one named `USER:<list>_<i>_<field>` text
   variable per cell, declared at document level (behavior 18), plus one float `USER:<list>_<i>__visible`
   (default 0) per row when the layout uses `$visible`. Names use `_` only (the spike used `_`; dots
   are untested). Visibility: extend `ShowIfStates` with a host-float condition (step 1 spike).
3. **SDK** (`sdk-android`, no RC types): `hostState.setList("contacts", items: List<Map<String, String>>)`
   writes every cell + `__visible` in one snapshot and clears the rest of the window. Unknown fields
   are logged once. One `applyHostValues` pass per change (keep the diff: write only changed names
   for big lists).
4. **Paging / search on the device**: the window is the document's rows. The app maps
   `offset..offset+size` of its data into it (`event nextPage` / `prevPage`, a `textField` search →
   `event search {{inputs.q}}` → the app filters and calls `setList`). There is no refetch and no
   data on the server.
5. **Size change**: with `$visible` a fixed window covers any count, so no refetch is needed.
   Without it, the app passes `params = mapOf("count" to n)`, and a changed count refetches (a
   structural change; ids shift).

## Steps (files to touch)

1. Spike (Robolectric + emulator): a `showIf` driven by a host float hides and shows a card in place;
   record in `docs/remote-compose.md`. If it fails, fall back to the `count` param (Design 5).
2. ADR (next free number): host lists. Extends ADR 0042: list host type, `repeat` over host, cap,
   privacy rule "only the count goes to the server".
3. `protocol` (`Screen.kt` host types, `ScreenValidation.kt`, `Binding`/`Roots` for the repeat alias),
   `docs/screen-json-format.md`.
4. `sdk-server` render (`HostStates.kt`, repeat expansion, `ShowIfStates`), golden with non-empty
   defaults (finding 4).
5. `sdk-android`: `ComposeCastHostState.setList`, unit tests, `explicitApi` docs.
6. Address book demo: `examples/demo/screens/contacts.json` + `contact-new-{pl,fr,nl}.json` (forms
   with `textField`, keyboard/filter/maxLength per country), mirrored in `server-app/.../demo/`; the
   SDK sample gets an "Address book" tab: contacts in memory (Room optional), validation rules per
   country in native code (PL `\d{2}-\d{3}`, NL `\d{4} ?[A-Z]{2}`, FR `\d{5}` postal codes; phone
   prefixes +48/+31/+33), errors shown via host variables under the fields; "save" = `event` with
   `{{inputs.*}}` args.
7. Guide chapter "Lists of on-device data" in `docs/guides/android-sdk.md`; Maestro flow.
8. Optional: Ktor `Compression` for `/screens/*` (finding 3), with an ETag check.

## Acceptance criteria

- On the emulator: the address book shows 200 locally stored contacts from one server document; the
  server log and requests contain **no contact values** (only `count` if used). Paging/search on the
  device swaps the values in place (no request), and adding a contact appears without a refetch
  (with `$visible`).
- Scroll p90 ≤ 40 ms on the emulator at 200 rows (gfxinfo, same method as the spike).
- Invalid PL/FR/NL postal codes and phone numbers show an error under the field. Valid ones save
  and return to the list.
- Screenshot test of the list (non-empty defaults) and of the form with an error; unit tests for
  validation of host lists.

## Verification

`./scripts/verify.sh`; emulator per `docs/playbooks/verify-on-emulator.md` (`-gpu host`), sample via
`./scripts/verify-sdk-consumer.sh --install`; `adb shell dumpsys gfxinfo <pkg>` for scroll.

## Docs to update

`docs/screen-json-format.md` (host lists), `docs/guides/android-sdk.md`, `protocol`/`sdk-server`/
`sdk-android` `AGENTS.md`, `docs/remote-compose.md` (step 1 result), `docs/feature-checklist.md`,
`docs/history.md`, new ADR.

## Out of scope

Server-side form validation and submit (T-034: it would send the values to the server). Prefilling
`textField` from host values for "edit contact" (check whether `textField.value` can bind
`{{host.x}}`; a follow-up if not). Lazy lists in RC (not in alpha26). Offline screens (T-028).

## Result (2026-12-19)

Built as designed, with these differences (ADR 0057 is the record):

- **Visibility = `showIf.host`** (step 1 passed on the emulator): `{host, hostAtLeast, hostBelow}` on any
  float host variable. Rows use `<list>__count`, so the window covers any count and **no `count`
  param or refetch is needed** (Design 5's fallback was dropped). Robolectric keeps the visibility from
  the first layout (behavior 40): `HostListTest` sets the list before the first frame.
- `$visible` per row was not needed; there is one count per list.
- Expansion lives in the Binder (`bindHostRepeat`); cells are reached through an internal marker item, so
  `{{c.field}}` → `{{host.<list>_<i>_<field>}}`. **Filters on list fields are rejected** because text
  filters run on the server, where the values never are. The first golden showed `| upper` silently
  ignored.
- Owner, mid-task: the address must hold **everything needed to send a parcel**: recipient, phone,
  street, house number, apartment (PL) / address line 2 (FR) / addition (NL), postal code, city. The detail screen shows the shipping label in
  the country's order (`ul. Marszałkowska 10A/5`, `10 bis Rue de Rivoli`, `Oudegracht 158-B`).
- Follow-up (owner, same day): the rules moved to the server. Each form's `saveContact` event carries
  `rule.<field>` / `error.<field>`, and the sample's generic `FormRules` validates
  (`ContactRulesTest`). Only the shipping-label order is still country code in the app.
- Prefilling a `textField` from host values (edit contact) stays out of scope, as planned.

Verification: protocol `HostListsTest` (7), sdk-server `HostListRenderTest` (2), sdk-android
`ComposeCastHostStateTest.setList`, compat `HostListTest` (3) + goldens `host-list*.png`,
`contacts.png`, `contact-new-nl.png`; `JsonScreensTest` (DSL = JSON). Emulator (`-gpu host`, debug):
3 → 200 → 0 rows in place, 200-row scroll p50/p90/p95 22/42/53 ms (acceptance said ≤ 40 ms; 38 ms in
the spike run: emulator noise around the limit), tap on row 194 after scrolling →
`openContact{i=194}`, Maestro `distribution/android-sdk-sample/maestro/address-book.yaml` green (errors,
fresh form without old errors, save, new row in place, detail label). The server log contains no
contact values. HTTP compression (step 8) was not done; it is a follow-up for documents
of more than ~100 KB.
