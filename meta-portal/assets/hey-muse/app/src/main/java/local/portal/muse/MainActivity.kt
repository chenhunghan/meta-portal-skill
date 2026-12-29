package local.portal.muse

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import io.github.muserooms.muse.ble.AndroidBlePairingServer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update

/** Pairing, listening on or off, and a button to talk. */
class MainActivity : Activity() {
    private val scope = MainScope()
    private var fix: BleFix? = null
    private var pairing: AndroidBlePairingServer? = null
    private lateinit var status: TextView
    private lateinit var ear: TextView
    private lateinit var help: TextView
    private lateinit var listen: Switch
    private lateinit var talk: Button
    private lateinit var token: Button
    private lateinit var pair: Button

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        fun line(size: Float) = TextView(this).apply { textSize = size; setPadding(0, dp(6), 0, dp(6)) }
        fun button(label: String, act: () -> Unit) = Button(this).apply { text = label; textSize = 20f; minHeight = dp(64); setOnClickListener { act() } }
        status = line(24f); ear = line(20f); help = line(20f)
        listen = Switch(this).apply { text = "Listen for \"Hey Muse\""; textSize = 22f; minHeight = dp(64); isChecked = app.listen
            setOnCheckedChangeListener { _, on -> app.listen = on; if (on) askMic(); MuseService.start(this@MainActivity) } }
        val sensitive = Switch(this).apply { text = "Extra sensitive (may wake by mistake more often)"; textSize = 20f; minHeight = dp(64); isChecked = app.sensitive
            setOnCheckedChangeListener { _, on -> app.sensitive = on; MuseService.start(this@MainActivity, MuseService.REOPEN) } }
        talk = button("Talk to Muse") { if (askMic()) MuseService.start(this, MuseService.TALK) }
        val test = button("Microphone test") { if (askMic()) { app.micTest = true; MuseService.start(this) } }
        token = button("Enter the token") { askToken() }
        pair = button("Pair with the Muse app") { if (pairing == null) startPairing() else stopPairing("Pairing stopped") }
        setContentView(ScrollView(this).apply { addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(32), dp(72), dp(32), dp(32))
            addView(line(34f).apply { text = "Hey Muse" })
            listOf<View>(status, ear, listen, sensitive, talk, test, help, token, pair).forEach { addView(it, LinearLayout.LayoutParams(-1, -2)) }
        }) })
        askMic()
        if (app.paired) MuseService.start(this)
        scope.launch { app.ui.collect { draw(it) } }
    }

    override fun onResume() { super.onResume(); draw(app.ui.value) }
    override fun onDestroy() { stopPairing(null); scope.cancel(); super.onDestroy() }

    private fun draw(u: Ui) {
        val paired = app.paired
        status.text = if (paired) u.link else "Not paired yet"
        ear.text = "Microphone: ${u.ear}"
        listen.visibility = if (paired) View.VISIBLE else View.GONE
        talk.visibility = listen.visibility
        token.visibility = if (paired) View.GONE else View.VISIBLE
        token.text = if (app.hasToken) "Change the token" else "Enter the token"
        pair.visibility = if (paired) View.GONE else View.VISIBLE
        pair.isEnabled = app.hasToken
        pair.text = if (pairing == null) "Pair with the Muse app" else "Stop pairing"
        help.text = u.pairing ?: when {
            paired -> ""
            app.hasToken -> "Step 2: tap \"Pair\", then add the device in the Muse app on your phone."
            else -> "Step 1: create a token at gadgets.muse.ai and enter it here."
        }
    }

    private fun askMic(): Boolean {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return true
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        return false
    }

    private fun askToken() {
        val field = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; hint = "mgst_…" }
        AlertDialog.Builder(this).setTitle("SDK token").setView(field).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val ok = runCatching { app.store.saveSdkToken(field.text.toString().trim()) }.isSuccess
                app.ui.update { it.copy(pairing = if (ok) null else "That does not look like a token.") }
                draw(app.ui.value)
            }.show()
    }

    private fun say(text: String?) = app.ui.update { it.copy(pairing = text) }

    private fun startPairing() {
        if (BluetoothAdapter.getDefaultAdapter()?.isEnabled != true) return say("Turn on Bluetooth in the Portal's settings first.")
        say("Starting…")
        val f = BleFix(this).also { fix = it }
        f.open { ok -> runOnUiThread {
            if (!ok) { stopPairing("Bluetooth pairing is not available on this Portal."); return@runOnUiThread }
            val p = AndroidBlePairingServer(this, app.store, onStatusUpdate = { Log.i(TAG, "pairing: $it") },
                onPairedSuccess = { runOnUiThread { stopPairing("Paired."); MuseService.start(this); draw(app.ui.value) } },
                onClosed = { why -> Log.i(TAG, "pairing closed: $why"); runOnUiThread { if (pairing != null) stopPairing("Pairing closed. Try again.") } })
            pairing = p
            runCatching { p.start() }.onSuccess { say("Now add \"${it.bleName}\" in the Muse app: Settings, Devices. This stays open for 10 minutes.") }
                .onFailure { Log.w(TAG, "pairing failed", it); stopPairing("Pairing could not start.") }
        } }
    }

    private fun stopPairing(text: String?) {
        val p = pairing; pairing = null
        runCatching { p?.stop() }
        runCatching { fix?.close() }; fix = null
        say(text)
    }
}
