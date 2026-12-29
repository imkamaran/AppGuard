package io.github.imkamaran.agprobe

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.Location
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.LocaleList
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.WebSettings
import com.google.android.gms.ads.identifier.AdvertisingIdClient
import com.google.android.gms.appset.AppSet
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.io.File
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Probes for the v0.6 privacy paths. Each writes `AGProbe: <key>=<value>` lines like the original
 * probes, so verification can compare target (policy) and control (no policy) runs.
 */
@SuppressLint("MissingPermission")
internal object V6Probes {
    private val main = Handler(Looper.getMainLooper())

    private inline fun guard(block: () -> String): String = try {
        block()
    } catch (t: Throwable) {
        "error:${t.javaClass.simpleName}:${t.message}"
    }

    private fun bg(block: () -> Unit) = Thread(block).start()

    fun fused(a: Activity, report: (String, String?) -> Unit) {
        val client = LocationServices.getFusedLocationProviderClient(a)
        client.lastLocation
            .addOnSuccessListener { report("fused.last", ProbeActivity.fmt(it)) }
            .addOnFailureListener { report("fused.last", "failed:${it.javaClass.simpleName}:${it.message}") }
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { report("fused.current", ProbeActivity.fmt(it)) }
            .addOnFailureListener { report("fused.current", "failed:${it.javaClass.simpleName}:${it.message}") }
        var n = 0
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                for (l in result.locations) {
                    n++
                    report("fused.update.$n", ProbeActivity.fmt(l) + " extras=${l.extras?.keySet()}")
                }
                if (n >= 3) {
                    client.removeLocationUpdates(this)
                    report("fused.updates", "removed after $n")
                }
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L).build()
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            .addOnSuccessListener { report("fused.updates", "registered") }
            .addOnFailureListener { report("fused.updates", "failed:${it.javaClass.simpleName}:${it.message}") }
        main.postDelayed({ if (n < 3) { client.removeLocationUpdates(callback); report("fused.updates", "timeout after $n") } }, 15_000)
    }

    fun adId(a: Activity, report: (String, String?) -> Unit) = bg {
        report("adid", guard {
            val info = AdvertisingIdClient.getAdvertisingIdInfo(a)
            "id=${info.id} limit=${info.isLimitAdTrackingEnabled}"
        })
    }

    fun appSet(a: Activity, report: (String, String?) -> Unit) {
        AppSet.getClient(a).appSetIdInfo
            .addOnSuccessListener { report("appset", "id=${it.id} scope=${it.scope}") }
            .addOnFailureListener { report("appset", "failed:${it.javaClass.simpleName}:${it.message}") }
    }

    fun locale(a: Activity, report: (String, String?) -> Unit) {
        report(
            "locale",
            "default=${Locale.getDefault().toLanguageTag()} list=${LocaleList.getDefault().toLanguageTags()} " +
                "tz=${TimeZone.getDefault().id} zone=${ZoneId.systemDefault()} " +
                "resources=${a.resources.configuration.locales.toLanguageTags()}",
        )
    }

    fun apps(a: Activity, report: (String, String?) -> Unit) {
        val pm = a.packageManager
        report("apps.installed", guard {
            val all = pm.getInstalledApplications(0)
            val user = all.filter { it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0 }
            "total=${all.size} user=${user.size} users=${user.map { it.packageName }.sorted().joinToString(",")}"
        })
        report("apps.packages", guard { "count=${pm.getInstalledPackages(0).size}" })
        report("apps.launcher", guard {
            val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            "count=${launchable.size} pkgs=${launchable.map { it.activityInfo.packageName }.distinct().sorted().joinToString(",")}"
        })
        val other = if (a.packageName.endsWith(".control")) a.packageName.removeSuffix(".control") else a.packageName + ".control"
        report("apps.lookup", guard { "info=${pm.getPackageInfo(other, 0).packageName}" })
        report("apps.lookup_module", guard { "info=${pm.getApplicationInfo("io.github.imkamaran.appguard", 0).packageName}" })
        report("apps.launch_intent", guard { "${pm.getLaunchIntentForPackage(other)?.component}" })
        report("apps.lookup_system", guard { "info=${pm.getPackageInfo("com.android.settings", 0).packageName}" })
    }

    fun camera(a: Activity, report: (String, String?) -> Unit) {
        val cm = a.getSystemService(CameraManager::class.java)
        val list = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        report("camera.ids", list.joinToString(",").ifEmpty { "none" })
        @Suppress("DEPRECATION")
        report("camera.legacy_count", guard { android.hardware.Camera.getNumberOfCameras().toString() })
        // With no listed camera, still try the id the device really has: an app may have cached it.
        val id = list.firstOrNull() ?: "1"
        report("camera.open", guard {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) { report("camera.opened", camera.id); camera.close() }
                override fun onDisconnected(camera: CameraDevice) = camera.close()
                override fun onError(camera: CameraDevice, error: Int) { report("camera.error", "$error"); camera.close() }
            }, main)
            "requested"
        })
    }

    fun mic(a: Activity, report: (String, String?) -> Unit) = bg {
        report("mic.audiorecord", guard {
            val rate = 16_000
            val size = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(3200)
            val rec = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2)
            try {
                rec.startRecording()
                val buf = ShortArray(size)
                val t0 = System.nanoTime()
                var total = 0
                var peak = 0
                while (System.nanoTime() - t0 < 1_000_000_000L) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) break
                    total += n
                    for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
                }
                "state=${rec.recordingState} samples=$total peak=$peak ms=${(System.nanoTime() - t0) / 1_000_000}"
            } finally {
                rec.stop()
                rec.release()
            }
        })
        report("mic.mediarecorder", guard {
            val out = File(a.cacheDir, "probe.3gp")
            @Suppress("DEPRECATION")
            val r = MediaRecorder()
            try {
                r.setAudioSource(MediaRecorder.AudioSource.MIC)
                r.setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
                r.setOutputFile(out.path)
                r.prepare()
                "prepared"
            } finally {
                r.release()
                out.delete()
            }
        })
    }

    fun media(a: Activity, report: (String, String?) -> Unit) {
        fun count(key: String, uri: Uri) = report("media.$key", guard {
            a.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null).use { c -> "rows=${c?.count} cols=${c?.columnCount}" }
        })
        count("images", MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        count("video", MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        count("audio", MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        count("files", MediaStore.Files.getContentUri("external"))
        report("media.images_client", guard {
            a.contentResolver.acquireContentProviderClient(MediaStore.AUTHORITY)!!.use { client ->
                client.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, null, null, null).use { c -> "rows=${c?.count} cols=${c?.columnCount}" }
            }
        })
    }

    @Suppress("DEPRECATION")
    fun geocoder(a: Activity, report: (String, String?) -> Unit) = bg {
        report("geocoder.present", Geocoder.isPresent().toString())
        // Googleplex: far from every simulated preset, so Simulate redirects it.
        report("geocoder.reverse", guard {
            val r = Geocoder(a, Locale.US).getFromLocation(37.4220, -122.0841, 1)
            "count=${r?.size} first=${r?.firstOrNull()?.let { "${it.locality},${it.countryCode}" }}"
        })
        report("geocoder.forward", guard {
            val r = Geocoder(a, Locale.US).getFromLocationName("Eiffel Tower", 1)
            "count=${r?.size}"
        })
    }

    fun androidIdAlt(a: Activity, report: (String, String?) -> Unit) {
        val cr = a.contentResolver
        report("android_id.query", guard {
            cr.query(Settings.Secure.CONTENT_URI, arrayOf("name", "value"), "name=?", arrayOf(Settings.Secure.ANDROID_ID), null).use { c ->
                if (c != null && c.moveToFirst()) c.getString(1) else "no row"
            }
        })
        report("android_id.call", guard {
            cr.call(Settings.Secure.CONTENT_URI, "GET_secure", Settings.Secure.ANDROID_ID, null)?.getString("value") ?: "null"
        })
        report("android_id.for_user", guard {
            val m = Settings.Secure::class.java.getMethod("getStringForUser", ContentResolver::class.java, String::class.java, Int::class.javaPrimitiveType)
            m.invoke(null, cr, Settings.Secure.ANDROID_ID, 0) as String? ?: "null"
        })
        report("android_id.client", guard {
            cr.acquireContentProviderClient("settings")!!.use { client ->
                client.call("GET_secure", Settings.Secure.ANDROID_ID, Bundle())?.getString("value") ?: "null"
            }
        })
    }

    fun buildFull(a: Activity, report: (String, String?) -> Unit) {
        report("build.full", "fp=${Build.FINGERPRINT} id=${Build.ID} display=${Build.DISPLAY} hw=${Build.HARDWARE} board=${Build.BOARD} " +
            "type=${Build.TYPE} tags=${Build.TAGS} incr=${Build.VERSION.INCREMENTAL} soc=${if (Build.VERSION.SDK_INT >= 31) Build.SOC_MANUFACTURER + "/" + Build.SOC_MODEL else "-"}")
        report("build.props", guard {
            val get = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            listOf("ro.product.model", "ro.product.vendor.model", "ro.build.fingerprint", "ro.hardware", "persist.sys.timezone")
                .joinToString(" ") { "$it=${get.invoke(null, it)}" }
        })
        report("build.http_agent", System.getProperty("http.agent"))
        report("build.webview_ua", guard { WebSettings.getDefaultUserAgent(a) })
    }

    fun contactsClient(a: Activity, report: (String, String?) -> Unit) {
        report("contacts.client", guard {
            a.contentResolver.acquireContentProviderClient(ContactsContract.AUTHORITY)!!.use { client ->
                client.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts._ID), null, null, null).use { c ->
                    "rows=${c?.count} cols=${c?.columnCount}"
                }
            }
        })
    }

    @Suppress("unused")
    private fun Location.short() = "$latitude,$longitude"
}
