package io.github.imkamaran.appguard.hook

import android.app.Application
import android.util.Log
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

internal object HookLog {
    private const val TAG = "AppGuard"
    private val rateLimit = ConcurrentHashMap<String, Long>()

    @Volatile
    private var xposed: XposedInterface? = null

    fun init(api: XposedInterface) {
        xposed = api
    }

    fun i(msg: String) {
        val api = xposed
        if (api != null) api.log(Log.INFO, TAG, msg) else Log.i(TAG, msg)
    }

    fun w(msg: String, t: Throwable? = null) {
        val api = xposed
        if (api != null) api.log(Log.WARN, TAG, msg, t) else Log.w(TAG, msg, t)
    }

    /** Logs [key] at most once a minute so a failing hook on a hot path cannot flood the log. */
    fun limited(key: String, msg: String, t: Throwable?) {
        val now = System.currentTimeMillis()
        val last = rateLimit[key]
        if (last == null || now - last > 60_000) {
            rateLimit[key] = now
            w(msg, t)
        }
    }
}

/** Replaces legacy `android.app.AndroidAppHelper.currentApplication()` for libxposed modules. */
internal object AppContext {
    private val currentAppMethod: Method? by lazy {
        runCatching {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication")
        }.getOrNull()
    }

    fun currentApplication(): Application? =
        runCatching { currentAppMethod?.invoke(null) as? Application }.getOrNull()
}

/**
 * Prevents AppGuard's own code from re-entering hooks on the same thread, e.g. when building a
 * result calls another hooked API.
 */
internal object Reentry {
    private val active = ThreadLocal<BooleanArray>()

    fun enter(): Boolean {
        var flag = active.get()
        if (flag == null) {
            flag = BooleanArray(1)
            active.set(flag)
        }
        if (flag[0]) return false
        flag[0] = true
        return true
    }

    fun exit() {
        active.get()?.set(0, false)
    }
}

/**
 * Per-invocation wrapper over [XposedInterface.Chain] preserving the before/after contract used
 * by AppGuard's hooks.
 */
internal class MethodCall(private val chain: XposedInterface.Chain) {
    val method: Executable get() = chain.executable
    val thisObject: Any? get() = chain.thisObject
    val args: List<Any?> get() = replacedArgs?.asList() ?: chain.args

    /** Non-null once a before-phase changed an argument; the original then runs with these. */
    var replacedArgs: Array<Any?>? = null
        private set

    fun setArg(index: Int, value: Any?) {
        val a = replacedArgs ?: chain.args.toTypedArray().also { replacedArgs = it }
        a[index] = value
    }

    private var _result: Any? = null
    private var _resultSet: Boolean = false
    private var _throwable: Throwable? = null
    private var _hasThrowable: Boolean = false
    private var extras: HashMap<String, Any?>? = null

    var result: Any?
        get() = _result
        set(value) {
            _result = value
            _resultSet = true
            _throwable = null
            _hasThrowable = false
        }

    val hasResult: Boolean get() = _resultSet
    val hasThrowable: Boolean get() = _hasThrowable
    val throwable: Throwable? get() = _throwable

    fun captureReturn(value: Any?) {
        _result = value
        _throwable = null
        _hasThrowable = false
    }

    fun captureThrowable(t: Throwable) {
        _result = null
        _throwable = t
        _hasThrowable = true
    }

    /**
     * Makes the hooked method throw [t] to its caller (a documented exception such as
     * CameraAccessException). Only takes effect in hooks with [GuardedHook.propagatesExceptions].
     */
    fun throwToCaller(t: Throwable) {
        _result = null
        _resultSet = false
        _throwable = t
        _hasThrowable = true
    }

    fun setObjectExtra(key: String, value: Any?) {
        val map = extras ?: HashMap<String, Any?>(2).also { extras = it }
        map[key] = value
    }

    fun getObjectExtra(key: String): Any? = extras?.get(key)
}

/**
 * Base for every AppGuard hook:
 * - catches everything thrown by hook logic, so a hook bug degrades to the original behavior
 *   instead of a crash (while still propagating original app exceptions);
 * - skips work when this process currently has no effective policy;
 * - with a [family], only the outermost call of a delegation chain (public overload calling a
 *   hidden overload) runs the policy, so one app call yields one decision and one audit event.
 */
internal abstract class GuardedHook(
    protected val runtime: HookRuntime,
    private val feature: Feature,
    private val family: ThreadLocal<IntArray>? = null,
) : XposedInterface.Hooker {

    final override fun intercept(chain: XposedInterface.Chain): Any? {
        if (family == null) {
            val call = MethodCall(chain)
            if (!accepts(call)) return chain.proceed()
            return run(chain, call)
        }
        val depth = family.get() ?: IntArray(1).also { family.set(it) }
        depth[0]++
        val outer = depth[0] == 1
        try {
            if (!outer) return chain.proceed()
            val call = MethodCall(chain)
            if (!accepts(call)) return chain.proceed()
            return run(chain, call)
        } finally {
            depth[0] = (depth[0] - 1).coerceAtLeast(0)
        }
    }

    private fun run(chain: XposedInterface.Chain, call: MethodCall): Any? {
        guarded(call) { policy -> before(call, policy) }
        if (call.hasThrowable) throw call.throwable!!
        if (call.hasResult) return call.result
        return proceedAndAfter(chain, call)
    }

    private fun proceedAndAfter(chain: XposedInterface.Chain, call: MethodCall): Any? {
        try {
            val replaced = call.replacedArgs
            call.captureReturn(if (replaced != null) chain.proceed(replaced) else chain.proceed())
        } catch (t: Throwable) {
            call.captureThrowable(t)
        }
        if (hasAfter) guarded(call) { policy -> after(call, policy) }
        if (call.hasThrowable) throw call.throwable!!
        return call.result
    }

    /** Hooks without an after-phase skip the second policy lookup entirely. */
    protected open val hasAfter: Boolean get() = false

    /**
     * True for hooks that deliberately throw to the caller ([MethodCall.throwToCaller]). They are
     * installed in PASSTHROUGH mode, because the framework's PROTECTIVE mode would swallow the
     * exception; hook bugs are still caught by [guarded].
     */
    open val propagatesExceptions: Boolean get() = false

    /** Cheap argument pre-filter for hot methods; runs before any policy lookup. */
    protected open fun accepts(call: MethodCall): Boolean = true

    private inline fun guarded(call: MethodCall, block: (EffectivePolicy) -> Unit) {
        if (!Reentry.enter()) return
        try {
            val policy = runtime.policy() ?: return
            block(policy)
        } catch (t: Throwable) {
            runtime.onHookError(feature, describe(call), t)
        } finally {
            Reentry.exit()
        }
    }

    protected open fun before(call: MethodCall, policy: EffectivePolicy) {}

    protected open fun after(call: MethodCall, policy: EffectivePolicy) {}

    protected fun describe(call: MethodCall): String {
        val m = call.method
        return m.declaringClass.simpleName + "." + m.name
    }
}

/** Hooks a single executable using libxposed API 102 with a deterministic hook ID. */
internal fun hookMethod(
    xposed: XposedInterface,
    executable: Executable,
    id: String,
    hooker: XposedInterface.Hooker,
): XposedInterface.HookHandle =
    xposed.hook(executable)
        .setId(id)
        .setExceptionMode(
            if ((hooker as? GuardedHook)?.propagatesExceptions == true) XposedInterface.ExceptionMode.PASSTHROUGH
            else XposedInterface.ExceptionMode.PROTECTIVE,
        )
        .intercept(hooker)

/** Hooks every declared overload of [name]; returns how many were hooked. */
internal fun hookAllDeclared(
    xposed: XposedInterface,
    cls: Class<*>,
    name: String,
    hook: XposedInterface.Hooker,
    idPrefix: String = "${cls.simpleName}.$name",
): Int {
    var n = 0
    for (m: Method in cls.declaredMethods) {
        if (m.name != name || Modifier.isAbstract(m.modifiers) || m.isBridge) continue
        hookMethod(xposed, m, "$idPrefix#$n", hook)
        n++
    }
    return n
}

/** [hookAllDeclared] for a class that may not exist on this platform version or in this app. */
internal fun hookAllDeclaredIfPresent(
    xposed: XposedInterface,
    className: String,
    loader: ClassLoader?,
    name: String,
    hook: XposedInterface.Hooker,
): Int {
    val cls = runCatching { Class.forName(className, false, loader) }.getOrNull() ?: return 0
    return hookAllDeclared(xposed, cls, name, hook)
}
