package io.github.imkamaran.appguard

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.service.XposedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

data class ModuleServiceState(
    /** libxposed API version reported by the framework, or 0 when the service is not bound. */
    val hookApiVersion: Int = 0,
    val frameworkName: String = "",
    val frameworkVersion: String = "",
    val frameworkVersionCode: Long = 0L,
    val supportsRemotePrefs: Boolean = false,
    /** PROP_CAP_SYSTEM: the framework can hook system_server (AppGuard never does). */
    val canHookSystem: Boolean = false,
    /** PROP_RT_API_PROTECTION: the framework blocks reflective access to its API. */
    val apiProtection: Boolean = false,
    /** Packages in AppGuard's scope, as the framework reports them; empty until refreshed. */
    val scope: Set<String> = emptySet(),
) {
    val isActive: Boolean get() = hookApiVersion > 0
}

/** One running process the framework injected AppGuard into (service API 102). */
data class HookedProcess(val processName: String, val pid: Int, val uid: Int, val state: String, val loadedVersionCode: Long)

/**
 * Tracks the libxposed [XposedService] connection from the framework (API 102+).
 *
 * Unlike legacy Xposed, libxposed frameworks do not inject a module into its own app process;
 * activation state, framework metadata, scope management and RemotePreferences are all obtained
 * through the bound service delivered by `XposedServiceHelper`.
 */
object ModuleStatus {
    private const val TAG = "AppGuard"

    @Volatile
    private var service: XposedService? = null

    private val _state = MutableStateFlow(ModuleServiceState())
    val state: StateFlow<ModuleServiceState> = _state.asStateFlow()

    val hookApiVersion: Int get() = _state.value.hookApiVersion
    val isActive: Boolean get() = _state.value.isActive
    val supportsRemotePrefs: Boolean get() = _state.value.supportsRemotePrefs

    fun onServiceBind(bound: XposedService) {
        val next = try {
            val api = bound.apiVersion.coerceAtLeast(1)
            val props = bound.frameworkProperties
            ModuleServiceState(
                hookApiVersion = api,
                frameworkName = bound.frameworkName,
                frameworkVersion = bound.frameworkVersion,
                frameworkVersionCode = runCatching { bound.frameworkVersionCode }.getOrDefault(0L),
                supportsRemotePrefs = (props and XposedService.PROP_CAP_REMOTE) != 0L,
                canHookSystem = (props and XposedService.PROP_CAP_SYSTEM) != 0L,
                apiProtection = (props and XposedService.PROP_RT_API_PROTECTION) != 0L,
                scope = runCatching { bound.scope.toSet() }.getOrDefault(emptySet()),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "failed to read XposedService metadata", t)
            service = null
            _state.value = ModuleServiceState()
            return
        }
        service = bound
        _state.value = next
    }

    fun onServiceDied(died: XposedService) {
        if (service === died) {
            service = null
            _state.value = ModuleServiceState()
        }
    }

    /**
     * Returns the framework-backed writable [SharedPreferences] for [group], or null when the
     * service is unavailable or lacks [XposedService.PROP_CAP_REMOTE].
     */
    fun getRemotePreferences(group: String): SharedPreferences? {
        val s = service ?: return null
        if (!_state.value.supportsRemotePrefs) return null
        return try {
            s.getRemotePreferences(group)
        } catch (t: Throwable) {
            Log.w(TAG, "getRemotePreferences($group) failed", t)
            null
        }
    }

    /** Re-reads the scope from the framework (it changes when the user edits it in the manager). */
    suspend fun refreshScope(): Set<String> = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext emptySet()
        val scope = runCatching { s.scope.toSet() }.getOrElse {
            Log.w(TAG, "getScope failed", it)
            return@withContext _state.value.scope
        }
        _state.update { it.copy(scope = scope) }
        scope
    }

    fun isInScope(packageName: String): Boolean = packageName in _state.value.scope

    /**
     * Asks the framework to add [packages] to AppGuard's scope. The framework asks the user to
     * confirm (usually with a notification) and reports the outcome asynchronously.
     *
     * @return null on approval, otherwise a user-facing reason.
     */
    suspend fun requestScope(packages: List<String>): String? {
        val s = service ?: return "Module not active."
        if (packages.isEmpty()) return null
        val result = suspendCancellableCoroutine { cont ->
            try {
                s.requestScope(packages, object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(approved: List<String>) {
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onScopeRequestFailed(message: String) {
                        if (cont.isActive) cont.resume(message.ifBlank { "The framework refused the request." })
                    }
                })
            } catch (t: Throwable) {
                if (cont.isActive) cont.resume(t.message ?: t.toString())
            }
        }
        refreshScope()
        return result
    }

    /** Fire-and-forget variant for background callers (new-app auto-apply). */
    fun requestScopeAsync(packages: List<String>, onResult: (String?) -> Unit = {}) {
        val s = service ?: return onResult("Module not active.")
        try {
            s.requestScope(packages, object : XposedService.OnScopeEventListener {
                override fun onScopeRequestApproved(approved: List<String>) = onResult(null)
                override fun onScopeRequestFailed(message: String) = onResult(message)
            })
        } catch (t: Throwable) {
            onResult(t.message ?: t.toString())
        }
    }

    suspend fun removeScope(packages: List<String>): String? = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext "Module not active."
        val error = runCatching { s.removeScope(packages) }.exceptionOrNull()
        refreshScope()
        error?.let { it.message ?: it.toString() }
    }

    /** Processes currently running AppGuard's hooks; empty when unsupported (service API < 102). */
    suspend fun runningTargets(): List<HookedProcess> = withContext(Dispatchers.IO) {
        val s = service ?: return@withContext emptyList()
        runCatching {
            s.runningTargets.map { HookedProcess(it.processName, it.pid, it.uid, it.state.name, it.loadedVersionCode) }
        }.getOrElse {
            Log.w(TAG, "getRunningTargets failed", it)
            emptyList()
        }
    }
}
