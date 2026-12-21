# T-096 — `donut`: a ring of shares that follows on-device values

Status: done · Roadmap: components (owner request) ·
Depends on: T-047, T-017 · Module: protocol, sdk-server, server-admin

## Goal

A ring split into colored arcs sized by their share, whose arcs and total follow sliders and
steppers on the phone. Owner, 2026-12-21, about the XTB "Edytuj plan" screen: "czy wykres na górze
nie powinien się zmieniać jak zmieniamy procent udziałów danego planu?" The screen drew the ring as
a static canvas, so it never moved; `gauge` shows one value only.

## Design

- `Component.Donut` (`"donut"`): `segments` (1..12 `{value, color}`), `total`, `showTotal`, `unit`,
  `label`, `caption`, `labelColor`, `trackColor`, `frameColor`, `size` (160), `thickness` (12).
  Format: [screen-json-format.md](../screen-json-format.md#dashboard-components-t-047-adr-0029).
- `render/Donut.kt`: segments bound to `{{values.x}}`/`{{host.x}}` are on-device floats; the sum,
  each start angle and sweep are RC expressions (each flushed on its own: expression length limit).
  Only static values → constants. Arc share = `value / max(sum, total)` (or `/ sum`); a gap of
  1.2 strokes (plus the round caps) between neighbors, converted to degrees on the device; a
  zero-value segment draws nothing. The total is `createTextFromFloat` + unit.
- Look after the owner's reference (2026-12-21): `frameColor` draws thin rings outside and inside
  the arcs (0.55 stroke wide, 0.8 stroke of air). Stroke widths are dp (× density on the device).
- Admin: palette entry (Dashboard) and its size in the editor.

## Done when

- `DonutTest`: a slider moves the arcs (pixel checks before/after) and `donut-allocation.png`
  records the framed allocation look; validation and binding of `segments[i].value` like `gauge`.
