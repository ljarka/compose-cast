# 0057 — Host lists: server-driven lists of on-device data

- Status: Accepted (2026-12-19, T-085; spike and emulator verification the same day)
- Date: 2026-12-19
- Relates to: [0042](0042-mixed-apps-host-variables-and-events.md) (host variables, extended here),
  [0008](0008-server-side-data-sources.md) (server data sources), [0056](0056-text-input-and-rc-version-gate.md)
  (text input used by the address book forms), [0002](0002-confine-restricted-remote-compose-api.md)

## Context

Owner, 2026-12-19: an address book whose contacts stay **only in the phone's database**, with the
list itself rendered by Remote Compose and the per-country add forms (PL, FR, NL) served by the
server. A `repeat` iterates only server data, so showing on-device items would have meant sending
personal data to the server. The RC player can call the app (host actions) but cannot pull a list
from it. It has no list or string-array setter, and no lazy list: the number of rows is fixed when
the document is created. The T-085 spike (emulator, alpha26) showed that N rows bound to indexed
`USER:` named variables, filled by the app, work end to end. Cost grows with rows, not variables:
200 rows scroll at p90 ≈ 40 ms, while 500 rows jank (static text too).

## Decision

1. **Model (`protocol`)**: a host variable of `"type": "list"` with `fields` (text) and `size`
   (rows in the document, 1..200 = `HostLists.MAX_SIZE`). Shown with `repeat` over
   `"items": "host.<list>"`. The alias reads `{{<alias>.<field>}}`, and `{{$index}}` is the row
   number. `HostLists` (shared with the SDK) names the cells `<list>_<i>_<field>` and the count
   `<list>__count`, and `expand()` turns a list into these scalars for validation and rendering.
2. **Privacy rule**: item values exist only on the device. Validation rejects what would need them
   on the server: filters on a list field, a list field in an action (use `{{$index}}`), and
   `{{host.<list>}}` outside a repeat. `limit` is also not allowed, because `size` is the window.
3. **Visibility from the app**: `modifier.showIf` gains `host` (a float host variable) with
   `hostAtLeast` / `hostBelow`, compiled into the existing `global { }` `FloatExpression` visibility
   (`ShowIfStates`). The Binder expands a host-list repeat into `size` rows, each shown while
   `count > i`, and the repeat's `empty` shown while `count < 1`. This is the same mechanism a
   screen can use directly on any float host variable.
4. **SDK (`sdk-android`)**: `ComposeCastHostState.setList(name, items)` writes every cell and the
   count in one snapshot. Paging and search happen in the app (it fills the window with another
   slice), with no refetch and no data sent to the server.
5. **Forms stay on the device too**: field values reach the app through `Action.Event` args bound to
   `{{inputs.*}}`; the app validates and answers with host variables (`err_<field>`). Server-side
   validation (T-034) remains for data that may go to a server.

## Consequences

- One document holds at most 200 rows; bigger data sets need paging or search in the app. A lazy
  list would need a future RC release.
- A host-list screen is a bound screen (rendered per request), like any `repeat`. Its document is
  ~550 B per row (no HTTP compression yet).
- Robolectric does not re-lay out after a host value changes (remote-compose.md behavior 40): tests
  set the list before the first frame, and in-place updates are checked on the emulator (Maestro
  `distribution/android-sdk-sample/maestro/address-book.yaml`).
- Additive: old apps ignore lists they don't fill (rows stay hidden), and documents without lists
  are byte-identical.

## How to verify it still holds

- `./gradlew :protocol:test --tests '*HostListsTest*' :sdk-server:test --tests '*HostListRenderTest*'`
- `./gradlew :compat-tests:verifyRoborazziDebug` (`HostListTest`, `contacts`, `contact-new-nl`)
- Emulator: `maestro test distribution/android-sdk-sample/maestro/address-book.yaml`; the server
  log shows no contact values.
