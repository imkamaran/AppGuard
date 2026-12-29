package io.github.imkamaran.appguard

import android.app.Application
import android.os.UserManager
import io.github.imkamaran.appguard.apps.InstalledAppsRepository
import io.github.imkamaran.appguard.audit.AuditRepository
import io.github.imkamaran.appguard.config.PolicyRepository
import io.github.imkamaran.appguard.policy.NewAppAction
import io.github.imkamaran.appguard.service.NewAppMonitor
import io.github.imkamaran.appguard.service.NotificationHelper
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

class AppGuardApp : Application() {
    // Lazy: AuditProvider and Direct Boot XposedProvider can run before onCreate() finishes
    // or before credential-protected storage is unlocked.
    val policies: PolicyRepository by lazy { PolicyRepository(this) }
    val audit: AuditRepository by lazy { AuditRepository(this) }
    val apps: InstalledAppsRepository by lazy { InstalledAppsRepository(this) }

    private fun isUserUnlocked(): Boolean =
        getSystemService(UserManager::class.java)?.isUserUnlocked ?: true

    override fun onCreate() {
        super.onCreate()
        // Register once in Application so multiple UI components can observe ModuleStatus.state.
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                ModuleStatus.onServiceBind(service)
                if (isUserUnlocked()) policies.republish()
            }

            override fun onServiceDied(service: XposedService) {
                ModuleStatus.onServiceDied(service)
            }
        })
        if (isUserUnlocked()) {
            NotificationHelper.createChannel(this)
            policies.republish()
            // Keeps the installed-app baseline current, so turning the feature on later never
            // treats existing apps as new.
            NewAppMonitor.registerLiveReceiver(this)
            NewAppMonitor.checkAsync(this)
            NewAppMonitor.schedule(this, policies.state.value.global.newAppAction != NewAppAction.OFF)
        }
    }
}
