package local.portal.muse

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/**
 * Android 9 lets one app record at a time, so holding the microphone would silence video calls.
 * This tells when to let go: a call rings or runs, the camera is in use, or a calling app is in front.
 */
class MicRules(context: Context) : CameraManager.AvailabilityCallback() {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val busy = HashSet<String>()
    private var front = ""
    private var seen = System.currentTimeMillis() - 60 * 60_000L

    init { cameras.registerAvailabilityCallback(this, Handler(Looper.getMainLooper())) }
    override fun onCameraAvailable(id: String) { synchronized(busy) { busy.remove(id) } }
    override fun onCameraUnavailable(id: String) { synchronized(busy) { busy.add(id) } }
    fun close() = cameras.unregisterAvailabilityCallback(this)

    /** Why the microphone must be free now, or null. [own] is true while our own conversation runs. */
    @Synchronized
    fun block(): String? {
        val now = System.currentTimeMillis()
        usage.queryEvents(seen - 1_000L, now)?.let { events ->
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) front = e.packageName
            }
        }
        seen = now
        return when {
            audio.mode != AudioManager.MODE_NORMAL -> "Paused during a call"
            synchronized(busy) { busy.isNotEmpty() } -> "Paused while the camera is in use"
            front in CALLING -> "Paused while a calling app is open"
            else -> null
        }
    }

    private companion object {
        val CALLING = setOf("com.facebook.aloha.app.messenger", "com.facebook.aloha.app.whatsapp",
            "com.facebook.alohaapps.launcher", "com.facebook.alohaapps.contacts", "com.facebook.orca", "com.whatsapp")
    }
}
