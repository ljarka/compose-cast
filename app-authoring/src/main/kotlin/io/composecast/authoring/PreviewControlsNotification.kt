package io.composecast.authoring

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.os.Build
import io.composecast.shell.ComposeCastActivity
import io.composecast.shell.PreviewControls

/**
 * Sticky (ongoing, silent) notification carrying the Preview app's own controls (`Refresh`,
 * `Create with AI`, `Settings`) while `compose-cast Preview` is in the foreground (ADR 0064).
 * Its channel is `IMPORTANCE_HIGH` so the shade sorts it to the top instead of burying it among
 * low-priority notifications (owner, 2026-12-20). Android 14+ lets the user swipe away even ongoing
 * notifications, so a swipe (the delete intent → [Reposter]) posts it again while Preview is still
 * in the foreground. Lives in `app-authoring` (only included when
 * `app.preview=true`, alongside `POST_NOTIFICATIONS`), so branded apps never include notification
 * posting code or permissions.
 */
internal object PreviewControlsNotification {
    // A deleted channel re-created with the same id is restored with its old settings (Android
    // keeps them), so moving from IMPORTANCE_LOW needs a new id; the old ids are deleted.
    private const val CHANNEL_ID = "composecast_preview_controls_high"
    private val LEGACY_CHANNEL_IDS = listOf("composecast_preview_controls")
    private const val NOTIFICATION_ID = 1001

    private const val REQ_OPEN = 100
    private const val REQ_REFRESH = 101
    private const val REQ_EXTENSION = 102
    private const val REQ_SETTINGS = 103
    private const val REQ_DISMISSED = 104

    /** Arguments of the last [show], cleared by [cancel]: what [Reposter] re-posts after a swipe. */
    @Volatile
    private var lastShown: Shown? = null

    private data class Shown(val subtitle: String, val extensionIcon: Int, val extensionLabel: String)

    fun hasPermission(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun show(context: Context, subtitle: String, extensionIcon: Int, extensionLabel: String): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!hasPermission(context)) return false
        ensureChannel(manager)
        lastShown = Shown(subtitle, extensionIcon, extensionLabel)
        val openIntent = Intent(context, ComposeCastActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_preview_notification)
            .setContentTitle(context.getString(io.composecast.shell.R.string.app_name))
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setDeleteIntent(
                PendingIntent.getBroadcast(
                    context,
                    REQ_DISMISSED,
                    Intent(context, Reposter::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                action(
                    context,
                    io.composecast.shell.R.drawable.ic_refresh,
                    "Refresh",
                    PreviewControls.CONTROL_REFRESH,
                    REQ_REFRESH,
                ),
            )
            .addAction(
                action(
                    context,
                    extensionIcon,
                    extensionLabel,
                    PreviewControls.CONTROL_EXTENSION,
                    REQ_EXTENSION,
                ),
            )
            .addAction(
                action(
                    context,
                    io.composecast.shell.R.drawable.ic_settings,
                    "Settings",
                    PreviewControls.CONTROL_SETTINGS,
                    REQ_SETTINGS,
                ),
            )
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        return true
    }

    fun cancel(context: Context) {
        lastShown = null
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(manager: NotificationManager) {
        LEGACY_CHANNEL_IDS.forEach { id ->
            if (manager.getNotificationChannel(id) != null) manager.deleteNotificationChannel(id)
        }
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Preview controls",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Refresh, AI screen editor and Settings for compose-cast Preview"
            setShowBadge(false)
            // High importance sorts the notification to the top of the shade; keep it silent.
            enableVibration(false)
            setSound(null, null as AudioAttributes?)
        }
        manager.createNotificationChannel(channel)
    }

    private fun action(
        context: Context,
        iconRes: Int,
        label: String,
        control: String,
        requestCode: Int,
    ): Notification.Action {
        val intent = Intent(context, ComposeCastActivity::class.java).apply {
            action = PreviewControls.ACTION_CONTROL
            putExtra(PreviewControls.EXTRA_ACTION, control)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(Icon.createWithResource(context, iconRes), label, pending).build()
    }

    /** Re-posts the notification when the user swipes it away while Preview is in the foreground. */
    class Reposter : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val shown = lastShown ?: return
            show(context, shown.subtitle, shown.extensionIcon, shown.extensionLabel)
        }
    }
}
