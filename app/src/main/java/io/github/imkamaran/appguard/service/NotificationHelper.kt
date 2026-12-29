package io.github.imkamaran.appguard.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.imkamaran.appguard.R
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.AuditEvent
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.NotificationThrottle
import io.github.imkamaran.appguard.ui.MainActivity

object NotificationHelper {
    const val CHANNEL_ID = "access_blocked"
    const val CHANNEL_NEW_APPS = "new_apps"
    const val CHANNEL_ALERTS = "access_alerts"
    private val throttle = NotificationThrottle()
    private val alertThrottle = NotificationThrottle(windowMs = 60 * 60_000L)

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Access blocked", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Alerts when a policy blocks an app's privacy access"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_NEW_APPS, "New apps", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "A newly installed app can be configured, or a template was applied to it"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Unusual access", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "An app accessed watched data more often than your alert threshold"
            },
        )
    }

    /** Opens the policy editor of [packageName]. */
    private fun openPolicy(context: Context, packageName: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            packageName.hashCode(),
            Intent(context, MainActivity::class.java)
                // SINGLE_TOP: a running AppGuard receives the package in onNewIntent instead of being recreated.
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_PACKAGE, packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun notifyRestricted(context: Context, events: List<AuditEvent>) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val now = System.currentTimeMillis()
        for (e in events) {
            if (e.action != AuditAction.RESTRICTED) continue
            if (!throttle.allow(e.packageName, e.category, now)) continue
            val id = (e.packageName + "|" + e.category.name).hashCode()
            val n = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("${e.category.label} access blocked")
                .setContentText(e.packageName)
                .setSubText(e.api)
                .setContentIntent(openPolicy(context, e.packageName))
                .setAutoCancel(true)
                .setGroup("access_blocked")
                .build()
            post(nm, id, n)
        }
    }

    fun notifyNewApp(context: Context, packageName: String, label: String, appliedTemplate: String?) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val n = NotificationCompat.Builder(context, CHANNEL_NEW_APPS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (appliedTemplate != null) "$label is protected" else "New app: $label")
            .setContentText(
                if (appliedTemplate != null) "Applied \"$appliedTemplate\". Approve the scope request if the framework asks."
                else "Tap to choose what $label can see.",
            )
            .setContentIntent(openPolicy(context, packageName))
            .setAutoCancel(true)
            .setGroup("new_apps")
            .build()
        post(nm, ("new|$packageName").hashCode(), n)
    }

    /** At most one alert per (app, category) per hour. */
    fun notifyThreshold(context: Context, packageName: String, category: Category, count: Int, threshold: Int) {
        if (!alertThrottle.allow(packageName, category, System.currentTimeMillis())) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Frequent ${category.label.lowercase()} access")
            .setContentText("$packageName: $count accesses in the last hour (alert at $threshold)")
            .setContentIntent(openPolicy(context, packageName))
            .setAutoCancel(true)
            .setGroup("access_alerts")
            .build()
        post(nm, ("alert|$packageName|${category.name}").hashCode(), n)
    }

    private fun post(nm: NotificationManager, id: Int, n: android.app.Notification) {
        try {
            nm.notify(id, n)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS not granted.
        }
    }
}
