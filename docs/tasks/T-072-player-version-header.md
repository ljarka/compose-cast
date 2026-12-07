# T-072 — Player version header carries the built-with Remote Compose version

Status: in progress · Roadmap: quality (prerequisite for T-021's compatibility gate) · Depends on: T-058 · Module: sdk-android, protocol, docs

## Goal

`X-Composecast-Player-Version` tells the truth: the SDK sends the Remote Compose release it was
built with (e.g. `1.0.0-alpha25`), not the meaningless placeholder `"1.0"`. No server behavior
change — the compatibility **policy** (gating post-alpha23 operations per client version) stays in
T-021's spike + ADR amending 0021.

## Why

Gap audit (2026-12-07): `DOCUMENT_API_LEVEL = 8` in alpha23 and alpha25 alike, so API-level
negotiation cannot tell an old player from a new one, and players **throw** on unknown opcodes
(text input 60, rcDoc 121, 3D 110–120, …). The gate needs a real client signal; the header exists
but carries a placeholder and the server ignores it. Making it truthful now is behavior-neutral
(the server still ignores it), removes a misleading public default, and gives logs/debugging the
client's player version. Owner approved doing this piece ahead of T-068 (2026-12-07).

## Design

- `sdk-android` exposes the catalog's RC version as `BuildConfig.RC_VERSION` (generated constant;
  same source as `sdk-server`'s `rc-version.properties`; AGP 9 ignores legacy java-resource
  srcDirs, and a constant survives R8 inlining in consumer apps).
- `internal object RcPlayerVersion` aliases it; `ComposeCastConfig.playerVersion` default =
  `RcPlayerVersion.VALUE`; still overridable.
  KDoc: what it is, that the server negotiates on the RC API level today, gating comes with T-021.
- `protocol` `Headers.PLAYER_VERSION` KDoc updated (comment only).
- Tests: default config sends the built-with version (and it parses as `1.0.0-alphaNN`).
- Guide + `sdk-android/AGENTS.md` updated; T-021's gate section notes the signal now exists.

## Acceptance criteria

- `ComposeCastConfig().playerVersion` == the catalog's RC version; header sent on REST and WS.
- Existing explicit `playerVersion` overrides keep working (tests unchanged).
- `./scripts/verify.sh` green (consumer sample builds against the new default).

## Out of scope

Server-side parsing/gating/426 policy, `minPlayerVersion` in `UpgradeRequired`, fallback
rendering — T-021 (ADR amending 0021). Preview-renderer image upgrade — T-021.
