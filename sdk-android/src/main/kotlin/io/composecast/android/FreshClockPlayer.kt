package io.composecast.android

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.player.view.RemoteComposePlayer
import io.composecast.protocol.MotionNames
import java.lang.reflect.Field

/**
 * The player of `sdk-android`: a [RemoteComposePlayer] with a smooth [TiltSensor] that also brings its clock
 * up to date on every touch down, so an animation started by a touch (the expressive button's press, a switch
 * toggled by a quick tap) plays instead of jumping to its end.
 *
 * RC 1.0.0-alpha25 player bug, still present for touches on alpha26 (docs/remote-compose.md behavior
 * 33c, verified in the sources and on the emulator, 2026-12-18 and 2026-12-19): `RemoteComposeView`
 * updates its animation time only in `onDraw`, from
 * `mFrameTimeNanos`, which only its Choreographer callback updates, and that runs only while
 * something animates. After an idle period a touch handler (`doc.touchDown(mARContext, …)`) and the
 * first draw after it use the last animated frame's time, seconds old, and the next frame the real
 * one, so an animation that started then is over at once. On touch down this sets both clocks to
 * now: `mFrameTimeNanos` (for the next draw) and the context's animation time (for the touch
 * actions), computed like `onDraw` does (`(now - mStart) * 1e-9`).
 *
 * `mFrameTimeNanos` and `mStart` are package-private (reached by name, kept by
 * `consumer-rules.pro`); if a future RC version renames them this logs once and does nothing.
 * Skipped under Robolectric, whose Choreographer frame times use another time base than
 * `System.nanoTime` (its paused looper already advances frames deterministically). Re-check on every
 * RC upgrade (docs/playbooks/upgrade-remote-compose.md).
 */
@SuppressLint("ViewConstructor")
internal class FreshClockPlayer(context: Context) : RemoteComposePlayer(context) {
    // Null while the superclass constructor runs, which may already report a visibility.
    private val tilt: TiltSensor? = TiltSensor(this) { mInner.remoteContext }
    private var shown = false

    /** Call after `setDocument`: it may use the accelerometer, and particles ask whether animations are on (T-108). */
    fun documentChanged() {
        syncMotion()
        tilt?.update(shown)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        if (isVisible && tilt != null) syncMotion()
        tilt?.update(isVisible)
    }

    private fun syncMotion() {
        setLocalFloat(MotionNames.MOTION, if (ValueAnimator.areAnimatorsEnabled()) 1f else 0f)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        shown = false
        tilt?.update(false)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && ENABLED) refreshClock()
        return super.dispatchTouchEvent(event)
    }

    private fun refreshClock() {
        val frameTime = FRAME_TIME ?: return
        val start = START ?: return
        runCatching {
            // RemoteClock.SYSTEM (the player's default) is System.nanoTime, the Choreographer base.
            val now = System.nanoTime()
            frameTime.setLong(mInner, now)
            val time = (now - start.getLong(mInner)) * NANOS_TO_SECONDS
            val remote = mInner.remoteContext
            remote.setAnimationTime(time)
            remote.loadFloat(RemoteContext.ID_ANIMATION_TIME, time)
        }.onFailure {
            if (!warned) {
                warned = true
                Log.w(TAG, "cannot refresh the RC frame clock", it)
            }
        }
    }

    private companion object {
        const val TAG = "ComposeCast"
        const val NANOS_TO_SECONDS = 1e-9f
        const val VIEW = "androidx.compose.remote.player.view.platform.RemoteComposeView"
        val ENABLED = Build.FINGERPRINT != "robolectric"
        var warned = false

        val FRAME_TIME: Field? = field("mFrameTimeNanos")
        val START: Field? = field("mStart")

        fun field(name: String): Field? = runCatching {
            Class.forName(VIEW).getDeclaredField(name).apply { isAccessible = true }
        }.onFailure { Log.w(TAG, "RC field $name not found; touch animations may jump", it) }.getOrNull()
    }
}
