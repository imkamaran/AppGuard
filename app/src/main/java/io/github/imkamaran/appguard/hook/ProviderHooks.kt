package io.github.imkamaran.appguard.hook

import android.content.ContentProviderClient
import android.content.ContentResolver
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.ContactSources
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.MediaSources
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import io.github.imkamaran.appguard.policy.Redact

/**
 * Content provider reads, through both ContentResolver and ContentProviderClient (apps that call
 * acquireContentProviderClient().query() never reach ContentResolver.query):
 *
 * - contacts, call log and calendar ([Feature.CONTACTS]) and MediaStore collections
 *   ([Feature.MEDIA_STORE]): a restricted query is answered with an empty cursor that has the
 *   columns the app asked for, so code that looks up column indexes keeps working. When the app
 *   passes no projection the real query runs, only its column names are kept and the cursor is
 *   closed before the app can read a row.
 * - android_id from the settings provider ([Feature.ANDROID_ID]): `query(content://settings/secure...)`
 *   and `call("GET_secure", "android_id")` return the synthetic ID, like Settings.Secure.getString.
 *
 * One hook per method serves all three features; each feature's install reports separately.
 */
internal object ProviderHooks {
    private val queryDepth = ThreadLocal<IntArray>()
    private val callDepth = ThreadLocal<IntArray>()
    private val CONTACT_AUTHORITIES: Set<String> = ContactSources.authoritiesOf(ContactSources.ALL.map { it.id }.toSet())
    private const val SETTINGS = "settings"
    private const val GET_SECURE = "GET_secure"
    private const val KEY_EMPTY_AFTER = "appguard.provider.empty"
    private val SETTINGS_COLUMNS = arrayOf("_id", Settings.NameValueTable.NAME, Settings.NameValueTable.VALUE)

    @Volatile
    private var summary: String? = null

    fun installContacts(rt: HookRuntime): String = ensureInstalled(rt) + "; contacts authorities: ${CONTACT_AUTHORITIES.sorted().joinToString()}"

    fun installMediaStore(rt: HookRuntime): String = ensureInstalled(rt) + "; MediaStore collections: images, video, audio, file, downloads"

    @Synchronized
    fun ensureInstalled(rt: HookRuntime): String {
        summary?.let { return it }
        val q = Query(rt)
        val c = Call(rt)
        val counts = linkedMapOf(
            "ContentResolver.query" to hookAllDeclared(rt.xposed, ContentResolver::class.java, "query", q),
            "ContentProviderClient.query" to hookAllDeclared(rt.xposed, ContentProviderClient::class.java, "query", q),
            "ContentResolver.call" to hookAllDeclared(rt.xposed, ContentResolver::class.java, "call", c),
            "ContentProviderClient.call" to hookAllDeclared(rt.xposed, ContentProviderClient::class.java, "call", c),
        )
        check(counts.getValue("ContentResolver.query") > 0) { "ContentResolver.query not found" }
        return ("overloads hooked: " + counts.entries.joinToString { "${it.key}=${it.value}" }).also { summary = it }
    }

    private fun clientName(call: MethodCall) = if (call.thisObject is ContentProviderClient) "ContentProviderClient" else "ContentResolver"

    private class Query(rt: HookRuntime) : GuardedHook(rt, Feature.CONTACTS, queryDepth) {
        override val hasAfter: Boolean get() = true

        override fun accepts(call: MethodCall): Boolean {
            val authority = (call.args.getOrNull(0) as? Uri)?.authority ?: return false
            return authority in CONTACT_AUTHORITIES || authority == MediaSources.AUTHORITY || authority == SETTINGS
        }

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val uri = call.args[0] as Uri
            val authority = uri.authority ?: return
            when {
                authority in CONTACT_AUTHORITIES -> {
                    val api = "${clientName(call)}.query($authority)"
                    if (policy.contacts == Mode.RESTRICT && authority in policy.restrictedContactAuthorities) {
                        restrictEmpty(call, policy, Category.CONTACTS, api)
                    } else {
                        runtime.record(policy, Category.CONTACTS, api, policy.contacts, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                    }
                }
                authority == MediaSources.AUTHORITY -> {
                    val collection = uri.pathSegments.getOrNull(1) ?: return
                    val api = "${clientName(call)}.query(media/$collection)"
                    if (policy.mediaStore == Mode.RESTRICT && collection in policy.restrictedMediaCollections) {
                        restrictEmpty(call, policy, Category.MEDIA, api)
                    } else {
                        runtime.record(policy, Category.MEDIA, api, policy.mediaStore, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                    }
                }
                authority == SETTINGS -> settings(call, policy, uri)
            }
        }

        private fun restrictEmpty(call: MethodCall, policy: EffectivePolicy, category: Category, api: String) {
            val projection = projectionOf(call)
            if (projection != null) {
                call.result = MatrixCursor(projection)
                runtime.record(policy, category, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "returned no rows")
            } else {
                call.setObjectExtra(KEY_EMPTY_AFTER, category to api)
            }
        }

        /** android_id read straight from the settings provider instead of Settings.Secure.getString. */
        private fun settings(call: MethodCall, policy: EffectivePolicy, uri: Uri) {
            val segments = uri.pathSegments
            if (segments.getOrNull(0) != "secure") return
            val (selection, selectionArgs) = selectionOf(call)
            val asksAndroidId = segments.getOrNull(1) == Settings.Secure.ANDROID_ID ||
                selectionArgs?.contains(Settings.Secure.ANDROID_ID) == true ||
                selection?.contains(Settings.Secure.ANDROID_ID) == true
            if (!asksAndroidId) return
            val api = "${clientName(call)}.query(settings/secure, android_id)"
            val value = policy.syntheticAndroidId
            if (policy.androidId != Mode.SIMULATE || value == null) {
                runtime.record(policy, Category.IDENTIFIERS, api, policy.androidId, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                return
            }
            val columns = projectionOf(call) ?: SETTINGS_COLUMNS
            call.result = MatrixCursor(columns, 1).apply {
                addRow(
                    columns.map { col ->
                        when (col) {
                            Settings.NameValueTable.NAME -> Settings.Secure.ANDROID_ID
                            Settings.NameValueTable.VALUE -> value
                            "_id" -> 1
                            else -> null
                        }
                    },
                )
            }
            runtime.record(policy, Category.IDENTIFIERS, api, Mode.SIMULATE, AuditAction.SIMULATED, Outcome.SUCCEEDED, Redact.value(value, policy.redact))
        }

        @Suppress("UNCHECKED_CAST")
        override fun after(call: MethodCall, policy: EffectivePolicy) {
            val (category, api) = call.getObjectExtra(KEY_EMPTY_AFTER) as? Pair<Category, String> ?: return
            val cursor = call.result as? Cursor ?: return
            val columns = cursor.columnNames
            cursor.close()
            call.result = MatrixCursor(columns)
            runtime.record(policy, category, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "returned no rows")
        }

        @Suppress("UNCHECKED_CAST")
        private fun projectionOf(call: MethodCall): Array<String>? = call.args.getOrNull(1) as? Array<String>

        /** (selection, selectionArgs) from either the SQL-style or the Bundle-style overload. */
        @Suppress("UNCHECKED_CAST")
        private fun selectionOf(call: MethodCall): Pair<String?, Array<String>?> {
            val third = call.args.getOrNull(2)
            if (third is Bundle) {
                return third.getString(ContentResolver.QUERY_ARG_SQL_SELECTION) to
                    third.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS)
            }
            return third as? String to call.args.getOrNull(3) as? Array<String>
        }
    }

    /** `call("GET_secure", "android_id", ...)`: the provider method Settings.Secure itself uses. */
    private class Call(rt: HookRuntime) : GuardedHook(rt, Feature.ANDROID_ID, callDepth) {
        override fun accepts(call: MethodCall): Boolean {
            val i = call.args.indexOf(GET_SECURE)
            return i >= 0 && call.args.getOrNull(i + 1) == Settings.Secure.ANDROID_ID
        }

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            // ContentResolver.call(Uri|String authority, ...) names the provider; a client is already bound to one.
            val target = call.args.getOrNull(0)
            val authority = (target as? Uri)?.authority ?: (target as? String)?.takeIf { it != GET_SECURE }
            if (authority != null && authority != SETTINGS) return
            val api = "${clientName(call)}.call(GET_secure, android_id)"
            val value = policy.syntheticAndroidId
            if (policy.androidId != Mode.SIMULATE || value == null) {
                runtime.record(policy, Category.IDENTIFIERS, api, policy.androidId, AuditAction.OBSERVED, Outcome.SUCCEEDED, "passed through")
                return
            }
            call.result = Bundle().apply { putString(Settings.NameValueTable.VALUE, value) }
            runtime.record(policy, Category.IDENTIFIERS, api, Mode.SIMULATE, AuditAction.SIMULATED, Outcome.SUCCEEDED, Redact.value(value, policy.redact))
        }
    }
}
