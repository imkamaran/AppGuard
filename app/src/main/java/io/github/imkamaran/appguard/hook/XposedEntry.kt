package io.github.imkamaran.appguard.hook

import io.github.imkamaran.appguard.policy.PolicySchema
import io.github.imkamaran.appguard.policy.ProtectedPackages
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.util.concurrent.atomic.AtomicBoolean

/**
 * libxposed API 102 entry point (`META-INF/xposed/java_init.list`). Runs in every process the
 * framework injects the module into, i.e. the apps the user put in AppGuard's scope.
 *
 * Nothing is hooked unless the process's own package has an enabled, valid policy at start-up, so
 * scoped apps without a policy keep their original behavior at zero runtime cost.
 */
class XposedEntry : XposedModule() {

    private var processName: String = ""
    private val started = AtomicBoolean()

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        HookLog.init(this)
        processName = param.processName
        // AppGuard never hooks system_server or its own companion app process.
        if (param.isSystemServer || param.processName == PolicySchema.MODULE_PACKAGE) {
            detach()
        }
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        try {
            dispatch(param)
        } catch (t: Throwable) {
            HookLog.w("initialization failed in ${param.packageName}; app left unmodified", t)
        }
    }

    private fun dispatch(param: XposedModuleInterface.PackageReadyParam) {
        val pkg = param.packageName
        if (pkg == PolicySchema.MODULE_PACKAGE) {
            detach()
            return
        }
        // Other packages loaded into a host process (e.g. a WebView provider) never get policies.
        if (!param.isFirstPackage) return
        if (ProtectedPackages.isProtected(pkg)) {
            detach()
            return
        }
        if (!started.compareAndSet(false, true)) return

        val source = RemotePolicySource.open(this, pkg)
        if (source == null) {
            detach()
            return
        }
        val resolution = source.current()
        if (resolution == null) {
            source.lastProblem?.let { HookLog.w("no policy applied to $pkg: $it") }
            detach()
            return
        }
        val runtime = HookRuntime(this, pkg, source, AuditClient(pkg), param.classLoader)
        val guard = CrashGuard(param.applicationInfo.dataDir, resolution.effective.revision)
        if (guard.isTripped()) {
            HookLog.w("policy for $pkg suspended by crash guard; app left unmodified")
            runtime.reportCrashGuardTripped()
            detach()
            return
        }
        guard.arm()
        runtime.reportCrashGuardArmed()
        HookLog.i("applying policy to $pkg (process ${processName.ifEmpty { pkg }})")
        runtime.installAll(resolution)
        // Stop receiving lifecycle callbacks for subsequent secondary packages in this process.
        detach()
    }
}
