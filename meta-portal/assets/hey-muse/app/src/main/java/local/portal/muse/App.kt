package local.portal.muse

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.muserooms.muse.protocol.AndroidKeystoreSealer
import io.github.muserooms.muse.protocol.GadgetStateStore
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

const val TAG = "HeyMuse"

/** What the Muse screen and the card show. */
data class Ui(
    val link: String = "Not connected",
    val connected: Boolean = false,
    val ear: String = "Off",
    val pairing: String? = null,
    val talk: Talk? = null,
    val problem: String? = null,
)
data class Talk(val phase: String, val you: String = "", val muse: String = "")

class App : Application() {
    val ui = MutableStateFlow(Ui())
    val store by lazy { GadgetStateStore(File(noBackupFilesDir, "muse"), sealer = AndroidKeystoreSealer()) }
    private val prefs by lazy { getSharedPreferences("muse", Context.MODE_PRIVATE) }
    var listen: Boolean
        get() = prefs.getBoolean("listen", false)
        set(on) { prefs.edit().putBoolean("listen", on).apply() }
    /** The Portal's microphone mode (MediaRecorder.AudioSource) that hears "Hey Muse" best. */
    var source: Int
        get() = prefs.getInt("source", 6)
        set(v) { prefs.edit().putInt("source", v).apply() }
    var sensitive: Boolean
        get() = prefs.getBoolean("sensitive", true)
        set(on) { prefs.edit().putBoolean("sensitive", on).apply() }
    /** When Muse last said live voice is not enabled for this account. Asked again after a day. */
    var liveRefused: Long
        get() = prefs.getLong("liveRefused", 0)
        set(v) { prefs.edit().putLong("liveRefused", v).apply() }
    /** The Portal's own chat in Muse, so that voice notes do not fill the main one. */
    val chat: String get() = prefs.getString("chatId", null)
        ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("chatId", it).apply() }
    @Volatile var micTest = false
    val paired get() = runCatching { store.loadPairing() != null }.getOrDefault(false)
    val hasToken get() = runCatching { store.loadSdkToken() != null }.getOrDefault(false)
}
val Context.app get() = applicationContext as App

class Boot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (c.app.paired) MuseService.start(c)
    }
}

/** For the scripts on the computer: the token, listening on or off, a test. Never logs the token. */
class Setup : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        i.getStringExtra("token")?.trim()?.let { token ->
            resultData = if (!GadgetStateStore.isValidSdkToken(token)) "That does not look like a token (mgst_ and 43 more characters)"
            else runCatching { c.app.store.saveSdkToken(token); "Token saved" }.getOrElse { "Could not save: ${it.javaClass.simpleName}" }
        }
        if (i.hasExtra("listen")) { c.app.listen = i.getBooleanExtra("listen", false); MuseService.start(c); resultData = "listen=${c.app.listen}" }
        if (i.hasExtra("source")) c.app.source = i.getIntExtra("source", 6)
        if (i.hasExtra("sensitive")) c.app.sensitive = i.getBooleanExtra("sensitive", false)
        if (i.hasExtra("source") || i.hasExtra("sensitive")) { MuseService.start(c, MuseService.REOPEN); resultData = "source=${c.app.source} sensitive=${c.app.sensitive}" }
        if (i.hasExtra("talk")) { MuseService.start(c, MuseService.TALK); resultData = "talk" }
        if (i.hasExtra("asktest")) { MuseService.start(c, MuseService.ASK); resultData = "asking" }
        if (i.hasExtra("mictest")) { c.app.micTest = true; MuseService.start(c); resultData = "The test starts on the Portal" }
        if (i.hasExtra("status")) resultData = "token=${c.app.hasToken} paired=${c.app.paired} listen=${c.app.listen} link=${c.app.ui.value.link} ear=${c.app.ui.value.ear}"
        if (i.hasExtra("scan")) { Thread { runCatching { SelfTest.scan(c) }.onFailure { Log.w(TAG, "scan: $it") } }.start(); resultData = "scanning" }
        if (i.hasExtra("selftest")) {
            val r = goAsync()
            Thread { r.resultData = SelfTest.run(c); r.finish() }.start()
        }
    }
}
