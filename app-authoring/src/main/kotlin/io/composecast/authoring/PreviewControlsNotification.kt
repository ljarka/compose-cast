package io.composecast.authoring

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import io.composecast.shell.ComposeCastActivity
import io.composecast.shell.PreviewControls

/**
 * Sticky (ongoing, silent) notification carrying the Preview app's own controls (`Refresh`,
 * `Create with AI`, `Settings`) while `compose-cast Preview` is in the foreground (ADR 0064).
 * Its channel is `IMPORTANCE_HIGH` so the shade sorts it to the top instead of burying it among
 * low-priority notifications (owner, 2026-12-20). Lives in `app-authoring` (only included when
 * `app.preview=true`, alongside `POST_NOTIFICATIONS`), so branded apps never include notification
 * posting code or permissions.
 */
internal object PreviewControlsNotification {
    private const val CHANNEL_ID = "composecast_preview_controls"
    private const val NOTIFICATION_ID = 1001

    private const val REQ_OPEN = 100
    private const val REQ_REFRESH = 101
    private const val REQ_EXTENSION = 102
    private const val REQ_SETTINGS = 103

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
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(manager: NotificationManager) {
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        // The importance is fixed at creation, so a channel made before the notification moved to
        // the top of the shade (IMPORTANCE_LOW) is replaced; deleting it also drops its
        // notifications, which show() re-posts right after.
        if (existing != null && existing.importance >= NotificationManager.IMPORTANCE_HIGH) return
        if (existing != null) manager.deleteNotificationChannel(CHANNEL_ID)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Preview controls",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Refresh, AI screen editor and Settings for compose-cast Preview"
            setShowBadge(false)
            // High importance sorts the notification to the top of the shade; keep it silent.
            enableVibration(false)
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
}
