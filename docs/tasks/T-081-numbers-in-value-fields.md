# T-081 — Accept what the AI naturally writes: numbers in `value`, brand colors in custom `args`

Status: waiting for the owner · Roadmap: quality (from T-080's error analysis, 2026-12-17) · Module: protocol, server-admin

## Why

10 of the 11 refused phone-chat turns on the owner's server (2026-12-13…16) were the prompt and the
protocol disagreeing, not model mistakes ([ADR 0050](../decisions/0050-ai-lessons-approved-by-people.md)):

| Refused | Times | Cause |
|---|---|---|
| `gauge`/`progress` `"value": 82` | 4 | `value` is a `String` (for `{{bindings}}`); the prompt says "Numbers are JSON numbers" |
| `chart` `"values": [120, …]` | 3 | same class; fixed 2026-12-14 (`NumberListStringSerializer`) |
| `{{brand.primaryColor}}` in custom `args` | 3 | `args` allow only `{{params.*}}`; the prompt allows `{{brand.*}}` "in colors" |
| `switch` with `action` | 1 | a model mistake (lessons cover it) |

`rating.value` (prompt: "number or binding") and `kpi.value` look the same; not tested.

## To decide (owner)

1. A number-or-string serializer for `value` of `gauge`, `progress`, `rating`, `kpi`
   (`NumberStringSerializer`, which `model3d.rotation` uses since T-105: decode a JSON number, encode the
   canonical string), and
2. either `{{brand.*}}` in custom `args` (resolved like screen colors) or a prompt rule against it.

Then: protocol tests, `ScreenAi.kt` prompt, `docs/screen-json-format.md`, compat screenshots unchanged.
