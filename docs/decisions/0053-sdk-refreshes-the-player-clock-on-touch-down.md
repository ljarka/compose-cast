# 0053 — sdk-android refreshes the RC player's clock on touch down

- Status: Accepted (works around an RC 1.0.0-alpha25 player bug, still needed on alpha26 — re-checked 2026-12-19; re-check on every RC upgrade)
- Date: 2026-12-18

## Context

Owner, 2026-12-18: the expressive button (`variant: expressive`) must morph its shape smoothly on
press, and the switch must slide also on a quick tap. Both are document-side animations
(`FloatExpression` + `anim()`), started by a touch. In the alpha25 player they jumped to their end
(docs/remote-compose.md behavior 33c, verified in the sources, frame by frame on the emulator and
with logcat): `RemoteComposeView` updates its animation time only in `onDraw`, from
`mFrameTimeNanos`, which only its Choreographer callback sets, and that runs only while something
animates. After an idle period the touch handler (`doc.touchDown(mARContext, …)`) and the first
draw use the last animated frame's time — seconds old (measured: 3.6–4.1 s) — so the animation's
start lies in the past and it is over at the next frame. The document cannot fix this: every RC
animation measures from the moment its input changed.

## Decision

1. `ComposeCastScreen` plays documents in `FreshClockPlayer`, an internal subclass of
   `RemoteComposePlayer`. On `ACTION_DOWN` it sets the inner view's `mFrameTimeNanos` to
   `System.nanoTime()` (the Choreographer base: next vsync measured 5 ms later) and the context's
   animation time to `(now - mStart) * 1e-9`, as `onDraw` computes it, before the player handles
   the touch.
2. The two package-private fields are reached by name; `consumer-rules.pro` keeps their names for
   minified apps. If a future RC version renames them, the player logs one warning and plays as
   before (touch animations jump), nothing breaks.
3. Skipped under Robolectric (`Build.FINGERPRINT == "robolectric"`): its Choreographer frame times
   use another base than `System.nanoTime`, and its paused looper already advances frames
   deterministically (with the fix on, every animation test there jumped).
4. Reported upstream as a candidate; removed when RC refreshes its clock on input itself.

## Consequences

- Press feedback and touch-started animations work on devices without a ripple waking the clock.
- One reflective dependency on RC internals in the SDK: checked in the RC upgrade playbook. Rule 2
  (RC player API only in sdk-android) holds; no RC type in a public signature.
- Robolectric cannot show the first frames of a touch-started animation; those are verified on the
  emulator (`ExpressiveButtonTest` checks the rest shape only; its press test was flaky there).

## How to verify it still holds

On an RC upgrade: read `RemoteComposeView.onDraw` / `mFrameCallback` / `onTouchEvent` in the new
sources — if the player refreshes its clock on input, delete `FreshClockPlayer` and the keep rule.
Otherwise check the two field names still exist (`grep -n "mFrameTimeNanos\|long mStart"`), then on
the emulator hold the expressive button on screen `components` while recording
(`adb shell screenrecord`) and look at the frames: the corners must round off over several frames,
and a quick `adb shell input tap` on the switch (screen `controls`) must slide it.

## Re-checked on alpha26 (2026-12-19)

alpha26 fixes the **draw** side: `RemoteComposeView` resets `mFrameTimeNanos` to 0 when nothing
animates, so the first draw after idle uses the current clock (`computeFrameMillis`). The **touch**
side is unchanged: `onTouchEvent` still loads `ID_TOUCH_EVENT_TIME` and runs `doc.touchDown` with the
context's animation time from the last draw, seconds old after idle. `FreshClockPlayer` stays; both
fields still exist. Emulator: a quick `adb shell input tap` on the `controls` switch after 4 s idle
slides over ~7 frames.
