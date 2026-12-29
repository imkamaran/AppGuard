package io.github.imkamaran.appguard.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.util.Log
import io.github.imkamaran.appguard.AppGuardApp
import io.github.imkamaran.appguard.ModuleStatus
import io.github.imkamaran.appguard.policy.NewAppAction
import io.github.imkamaran.appguard.policy.PolicySchema
import io.github.imkamaran.appguard.policy.ProtectedPackages
import io.github.imkamaran.appguard.policy.Templates
import java.util.concurrent.Executors

/**
 * Detects newly installed user apps and applies [io.github.imkamaran.appguard.policy.GlobalSettings.newAppAction].
 *
 * Since Android 8 a manifest receiver no longer gets PACKAGE_ADDED, so new apps are found by their
 * first-install time: every user app installed since the previous check (at AppGuard start, from a
 * receiver registered while AppGuard runs, and from a periodic job). A reinstall gets a new
 * install time and counts as new; updates keep theirs. The first check only records the time, so
 * apps installed before the feature was used are never treated as new.
 */
object NewAppMonitor {
    private const val TAG = "AppGuard"
    private const val JOB_ID = 0x41470001
    private const val PERIOD_MS = 15 * 60_000L
    private const val PREFS = "new_apps"
    private const val KEY_LAST_CHECK = "last_check"
    private const val SERVICE_WAIT_MS = 8_000L

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "AppGuard-newapps") }

    fun schedule(context: Context, enabled: Boolean) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) {
            js.cancel(JOB_ID)
            return
        }
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, NewAppJobService::class.java))
            .setPeriodic(PERIOD_MS)
            .setPersisted(true)
            .build()
        js.schedule(job)
    }

    /** Registers a live receiver so installs are handled immediately while AppGuard runs. */
    fun registerLiveReceiver(app: AppGuardApp) {
        val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply { addDataScheme("package") }
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                checkAsync(app)
            }
        }, filter, Context.RECEIVER_NOT_EXPORTED) // PACKAGE_ADDED is sent by the system, which reaches non-exported receivers
    }

    fun checkAsync(app: AppGuardApp, done: () -> Unit = {}) {
        worker.execute {
            try {
                check(app)
            } catch (t: Throwable) {
                Log.w(TAG, "new-app check failed", t)
            } finally {
                done()
            }
        }
    }

    /** @return the packages that were handled as new */
    fun check(app: AppGuardApp): List<String> {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(KEY_LAST_CHECK, 0L)
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
        if (last == 0L) return emptyList()

        val config = app.policies.state.value
        // (last, now]: an app installed while this check runs is left to the next one.
        val added = userPackages(app.packageManager)
            .filter { it.firstInstallTime in (last + 1)..now && it.packageName !in config.policies }
            .map { it.packageName }
        if (added.isEmpty()) return emptyList()
        when (config.global.newAppAction) {
            NewAppAction.OFF -> return emptyList()
            NewAppAction.NOTIFY -> for (pkg in added) NotificationHelper.notifyNewApp(app, pkg, label(app.packageManager, pkg), null)
            NewAppAction.APPLY_TEMPLATE -> {
                val template = Templates.byId(config.templates, config.global.newAppTemplateId)
                    ?: Templates.byId(emptyList(), "builtin.antitrack")!!
                app.policies.bulkApplyTemplate(added, template)
                awaitService()
                ModuleStatus.requestScopeAsync(added) { error -> if (error != null) Log.w(TAG, "scope request for $added: $error") }
                for (pkg in added) NotificationHelper.notifyNewApp(app, pkg, label(app.packageManager, pkg), template.name)
            }
        }
        return added
    }

    /** In a fresh process (job start) the framework delivers its service shortly after start-up. */
    private fun awaitService() {
        val deadline = System.currentTimeMillis() + SERVICE_WAIT_MS
        while (!ModuleStatus.isActive && System.currentTimeMillis() < deadline) Thread.sleep(250)
    }

    private fun userPackages(pm: PackageManager): List<PackageInfo> = pm.getInstalledPackages(0).filter {
        val flags = it.applicationInfo?.flags ?: 0
        flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0 &&
            it.packageName != PolicySchema.MODULE_PACKAGE && !ProtectedPackages.isProtected(it.packageName)
    }

    private fun label(pm: PackageManager, pkg: String): String =
        runCatching { pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString() }.getOrDefault(pkg)
}

class NewAppJobService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as? AppGuardApp ?: return false
        NewAppMonitor.checkAsync(app) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}
