package io.github.imkamaran.appguard.hook

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.github.imkamaran.appguard.policy.AuditAction
import io.github.imkamaran.appguard.policy.Category
import io.github.imkamaran.appguard.policy.EffectivePolicy
import io.github.imkamaran.appguard.policy.Feature
import io.github.imkamaran.appguard.policy.Mode
import io.github.imkamaran.appguard.policy.Outcome
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Collections
import java.util.WeakHashMap

/**
 * Camera and microphone. Allow is audit only: opening a camera or starting a recording is logged
 * (whenever auditing is on for the app), nothing is changed. Restrict:
 *
 * - Camera2: no camera ids, and openCamera throws the documented CameraAccessException
 *   (CAMERA_DISABLED). Legacy Camera: no cameras, open() returns null and open(id) throws.
 * - AudioRecord: startRecording is not passed to the system, so the microphone never records;
 *   read() then returns silence at the real-time rate, like Android's microphone privacy toggle.
 * - MediaRecorder with an audio source (or the legacy camera video source): prepare() fails with
 *   the documented IOException.
 */
internal object MediaCaptureHooks {
    private val cameraDepth = ThreadLocal<IntArray>()
    private val recordDepth = ThreadLocal<IntArray>()

    /** AudioRecord instances whose recording AppGuard replaced; value = currently "recording". */
    private val silenced: MutableMap<AudioRecord, Boolean> = Collections.synchronizedMap(WeakHashMap())

    /** MediaRecorder instances configured with a restricted source; value = which. */
    private val blockedRecorders: MutableMap<MediaRecorder, Category> = Collections.synchronizedMap(WeakHashMap())

    private const val LEGACY_CAMERA = "android.hardware.Camera"
    private const val MAX_SILENCE_MS = 1_000L

    fun installCamera(rt: HookRuntime): String {
        val cm = CameraManager::class.java
        val counts = linkedMapOf(
            "getCameraIdList" to hookAllDeclared(rt.xposed, cm, "getCameraIdList", CameraIds(rt)),
            "openCamera" to hookAllDeclared(rt.xposed, cm, "openCamera", OpenCamera2(rt)),
            "Camera.getNumberOfCameras" to hookAllDeclaredIfPresent(rt.xposed, LEGACY_CAMERA, null, "getNumberOfCameras", LegacyCount(rt)),
            "Camera.open" to hookAllDeclaredIfPresent(rt.xposed, LEGACY_CAMERA, null, "open", LegacyOpen(rt)),
            "MediaRecorder.setVideoSource" to hookAllDeclared(rt.xposed, MediaRecorder::class.java, "setVideoSource", RecorderSource(rt, Category.MEDIA, video = true)),
        )
        installPrepare(rt)
        check(counts.getValue("openCamera") > 0) { "CameraManager.openCamera not found" }
        return "hooked: " + counts.entries.joinToString { "${it.key}=${it.value}" }
    }

    fun installMicrophone(rt: HookRuntime): String {
        val ar = AudioRecord::class.java
        val counts = linkedMapOf(
            "AudioRecord.startRecording" to hookAllDeclared(rt.xposed, ar, "startRecording", StartRecording(rt)),
            "AudioRecord.read" to hookAllDeclared(rt.xposed, ar, "read", SilentRead(rt)),
            "AudioRecord.getRecordingState" to hookAllDeclared(rt.xposed, ar, "getRecordingState", SilencedState(rt)),
            "AudioRecord.stop" to hookAllDeclared(rt.xposed, ar, "stop", SilencedStop(rt)),
            "MediaRecorder.setAudioSource" to hookAllDeclared(rt.xposed, MediaRecorder::class.java, "setAudioSource", RecorderSource(rt, Category.MEDIA, video = false)),
        )
        installPrepare(rt)
        check(counts.getValue("AudioRecord.startRecording") > 0) { "AudioRecord.startRecording not found" }
        return "hooked: " + counts.entries.joinToString { "${it.key}=${it.value}" }
    }

    @Volatile
    private var prepareHooked = false

    @Synchronized
    private fun installPrepare(rt: HookRuntime) {
        if (prepareHooked) return
        hookAllDeclared(rt.xposed, MediaRecorder::class.java, "prepare", Prepare(rt))
        prepareHooked = true
    }

    private class CameraIds(rt: HookRuntime) : GuardedHook(rt, Feature.CAMERA) {
        override fun before(call: MethodCall, policy: EffectivePolicy) {
            if (policy.camera != Mode.RESTRICT) return
            call.result = arrayOf<String>()
            runtime.record(policy, Category.MEDIA, "CameraManager.getCameraIdList", Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "reported no cameras")
        }
    }

    private class OpenCamera2(rt: HookRuntime) : GuardedHook(rt, Feature.CAMERA, cameraDepth) {
        override val propagatesExceptions: Boolean get() = true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val api = "CameraManager.openCamera"
            val id = call.args.firstOrNull() as? String
            if (policy.camera == Mode.RESTRICT) {
                call.throwToCaller(CameraAccessException(CameraAccessException.CAMERA_DISABLED, "The camera is disabled"))
                runtime.record(policy, Category.MEDIA, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "refused camera $id")
            } else {
                runtime.audit.record(runtime.observeLevel(policy), Category.MEDIA, api, policy.camera, AuditAction.OBSERVED, Outcome.SUCCEEDED, "opened camera $id")
            }
        }
    }

    private class LegacyCount(rt: HookRuntime) : GuardedHook(rt, Feature.CAMERA) {
        override fun before(call: MethodCall, policy: EffectivePolicy) {
            if (policy.camera != Mode.RESTRICT) return
            call.result = 0
            runtime.record(policy, Category.MEDIA, "Camera.getNumberOfCameras", Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "reported no cameras")
        }
    }

    private class LegacyOpen(rt: HookRuntime) : GuardedHook(rt, Feature.CAMERA, cameraDepth) {
        override val propagatesExceptions: Boolean get() = true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val api = "Camera.open"
            if (policy.camera != Mode.RESTRICT) {
                runtime.audit.record(runtime.observeLevel(policy), Category.MEDIA, api, policy.camera, AuditAction.OBSERVED, Outcome.SUCCEEDED, "opened legacy camera")
                return
            }
            // open() documents null for "no back-facing camera"; open(id) throws when it cannot connect.
            if (call.args.isEmpty()) call.result = null else call.throwToCaller(RuntimeException("Fail to connect to camera service"))
            runtime.record(policy, Category.MEDIA, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "refused legacy camera")
        }
    }

    private class StartRecording(rt: HookRuntime) : GuardedHook(rt, Feature.MICROPHONE, recordDepth) {
        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val api = "AudioRecord.startRecording"
            val record = call.thisObject as? AudioRecord ?: return
            if (policy.microphone != Mode.RESTRICT) {
                silenced.remove(record)
                runtime.audit.record(runtime.observeLevel(policy), Category.MEDIA, api, policy.microphone, AuditAction.OBSERVED, Outcome.SUCCEEDED, "started recording")
                return
            }
            silenced[record] = true
            call.result = null
            runtime.record(policy, Category.MEDIA, api, Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "recording replaced with silence")
        }
    }

    /** Silence for a replaced recording; paced like a real stream so read loops do not spin. */
    private class SilentRead(rt: HookRuntime) : GuardedHook(rt, Feature.MICROPHONE, recordDepth) {
        override fun accepts(call: MethodCall): Boolean = (call.thisObject as? AudioRecord)?.let { silenced.containsKey(it) } == true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val record = call.thisObject as AudioRecord
            val args = call.args
            val channels = record.channelCount.coerceAtLeast(1)
            val bytesPerSample = when (record.audioFormat) {
                AudioFormat.ENCODING_PCM_8BIT -> 1
                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                else -> 2
            }
            val (samples, size) = when (val buffer = args[0]) {
                is ByteArray -> {
                    val off = args[1] as Int
                    val n = (args[2] as Int).coerceIn(0, buffer.size - off)
                    buffer.fill(0, off, off + n)
                    n / bytesPerSample to n
                }
                is ShortArray -> {
                    val off = args[1] as Int
                    val n = (args[2] as Int).coerceIn(0, buffer.size - off)
                    buffer.fill(0, off, off + n)
                    n to n
                }
                is FloatArray -> {
                    val off = args[1] as Int
                    val n = (args[2] as Int).coerceIn(0, buffer.size - off)
                    buffer.fill(0f, off, off + n)
                    n to n
                }
                is ByteBuffer -> {
                    val n = (args[1] as Int).coerceIn(0, buffer.capacity() - buffer.position())
                    for (i in 0 until n) buffer.put(buffer.position() + i, 0)
                    n / bytesPerSample to n
                }
                else -> return
            }
            // Overloads with a trailing readMode: array buffers with 4 args, ByteBuffer with 3.
            val hasReadMode = args.size == (if (args[0] is ByteBuffer) 3 else 4)
            val blocking = !hasReadMode || args.last() == AudioRecord.READ_BLOCKING
            if (blocking && record.sampleRate > 0) {
                val ms = samples.toLong() / channels * 1000 / record.sampleRate
                if (ms > 0) Thread.sleep(ms.coerceAtMost(MAX_SILENCE_MS))
            }
            call.result = size
        }
    }

    private class SilencedState(rt: HookRuntime) : GuardedHook(rt, Feature.MICROPHONE, recordDepth) {
        override fun accepts(call: MethodCall): Boolean = (call.thisObject as? AudioRecord)?.let { silenced.containsKey(it) } == true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val recording = silenced[call.thisObject as AudioRecord] ?: return
            call.result = if (recording) AudioRecord.RECORDSTATE_RECORDING else AudioRecord.RECORDSTATE_STOPPED
        }
    }

    private class SilencedStop(rt: HookRuntime) : GuardedHook(rt, Feature.MICROPHONE, recordDepth) {
        override fun accepts(call: MethodCall): Boolean = (call.thisObject as? AudioRecord)?.let { silenced.containsKey(it) } == true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            silenced[call.thisObject as AudioRecord] = false
        }
    }

    private class RecorderSource(rt: HookRuntime, private val category: Category, private val video: Boolean) :
        GuardedHook(rt, if (video) Feature.CAMERA else Feature.MICROPHONE) {
        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val recorder = call.thisObject as? MediaRecorder ?: return
            if (video) {
                // Only the legacy camera source opens the camera itself; SURFACE sources come from Camera2.
                if (call.args.firstOrNull() == MediaRecorder.VideoSource.CAMERA && policy.camera == Mode.RESTRICT) blockedRecorders[recorder] = category
                return
            }
            val api = "MediaRecorder.setAudioSource"
            if (policy.microphone == Mode.RESTRICT) {
                blockedRecorders[recorder] = category
            } else {
                runtime.audit.record(runtime.observeLevel(policy), category, api, policy.microphone, AuditAction.OBSERVED, Outcome.SUCCEEDED, "audio source ${call.args.firstOrNull()}")
            }
        }
    }

    private class Prepare(rt: HookRuntime) : GuardedHook(rt, Feature.MICROPHONE) {
        override val propagatesExceptions: Boolean get() = true

        override fun accepts(call: MethodCall): Boolean = (call.thisObject as? MediaRecorder)?.let { blockedRecorders.containsKey(it) } == true

        override fun before(call: MethodCall, policy: EffectivePolicy) {
            val recorder = call.thisObject as MediaRecorder
            if (policy.microphone != Mode.RESTRICT && policy.camera != Mode.RESTRICT) {
                blockedRecorders.remove(recorder)
                return
            }
            call.throwToCaller(IOException("prepare failed."))
            runtime.record(policy, Category.MEDIA, "MediaRecorder.prepare", Mode.RESTRICT, AuditAction.RESTRICTED, Outcome.SUCCEEDED, "recording refused")
        }
    }
}
