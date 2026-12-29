package local.portal.muse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import io.github.muserooms.muse.audio.AndroidMic24kCapture
import io.github.muserooms.muse.audio.AndroidPcm24kTrack
import io.github.muserooms.muse.protocol.*
import io.github.muserooms.muse.wakeword.PreRollFrameBuffer
import io.github.muserooms.muse.wakeword.WakeSensitivity
import io.github.muserooms.muse.wakeword.WakeWordDetector
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TimeZone
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** Stays connected to Muse, listens for "Hey Muse" on the device, and runs the conversation. */
class MuseService : Service() {
    companion object {
        fun start(c: Context, action: String? = null) {
            c.startForegroundService(Intent(c, MuseService::class.java).setAction(action))
        }
        const val TALK = "talk"
        const val STOP = "stop"
        const val REOPEN = "reopen"
        /** For testing: asks what is in ask.pcm instead of listening. */
        const val ASK = "ask"
        private const val DAY = 24 * 60 * 60_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var rules: MicRules
    private lateinit var card: Card
    private var gadget: GadgetService? = null
    @Volatile private var connection: ServiceConnection? = null
    @Volatile private var tapped = false
    @Volatile private var reopen = false
    /** False once a voice note is complete, while Muse thinks and answers. */
    @Volatile private var hearing = true
    /** How long to wait for a question. Shorter when it may not have been "Hey Muse". */
    @Volatile private var patience = 6_000L
    private val chime by lazy { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }
    @Volatile private var call: RealtimeCall? = null
    @Volatile private var talking: Job? = null
    private val audio by lazy { getSystemService(AudioManager::class.java) }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("muse", "Hey Muse", NotificationManager.IMPORTANCE_MIN))
        startForeground(1, Notification.Builder(this, "muse").setSmallIcon(R.drawable.icon).setContentTitle("Hey Muse")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), 0)).build())
        rules = MicRules(this)
        card = Card(this) { hangUp("stopped") }
        scope.launch(Dispatchers.Main) {
            var shown = false
            app.ui.collect {
                card.show(it.talk)
                if (shown != (it.talk != null)) {
                    shown = !shown
                    // The home page dims the whole screen when idle, this card included. See its HomeActivity.
                    sendBroadcast(Intent("local.portal.home.TALKING").setPackage("local.portal.home").putExtra("on", shown))
                }
            }
        }
        scope.launch { ear() }
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            TALK -> tapped = true
            STOP -> hangUp("stopped")
            REOPEN -> reopen = true
            ASK -> if (talking?.isActive != true) talking = scope.launch {
                app.ui.update { it.copy(talk = Talk("Thinking")) }
                try { ask(java.io.File(getExternalFilesDir(null), "ask.pcm").readBytes()) } catch (e: IOException) { Log.w(TAG, "ask: $e") }
                finally { app.ui.update { it.copy(talk = null) } }
            }
        }
        connect()
        return START_STICKY
    }

    override fun onDestroy() {
        gadget?.stop(); scope.cancel(); rules.close(); card.show(null)
        super.onDestroy()
    }

    // --- The connection ---

    private fun connect() {
        gadget?.let { it.retryNow(); return }
        val device = DeviceDescription(nodeId = "", displayName = "Portal", version = "0.1", modelId = "portal",
            modelName = "Portal", guide = "A smart display in the home. It can change its own volume and play, pause or skip " +
                "what is playing on it (portal.volume, portal.media). Other apps on it cannot be opened from here.")
        val service = GadgetService(app.store, device, commands = { commands() }, onEvent = ::onLink,
            policy = ServicePolicy(isNetworkAvailable = {
                getSystemService(ConnectivityManager::class.java).activeNetworkInfo?.isConnected == true
            }))
        gadget = service
        scope.launch {
            while (isActive) {
                try { service.run(); break } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    Log.w(TAG, "Link stopped: ${e.javaClass.simpleName}"); delay(10_000)
                }
            }
        }
    }

    private fun onLink(e: ServiceEvent) {
        when (e) {
            is ServiceEvent.Registered -> { connection = e.connection; link("Connected to ${e.museName ?: "Muse"}", true) }
            is ServiceEvent.Disconnected -> { connection = null; link(if (e.outcome == LinkOutcome.UNPAIRED) "Not paired" else "Reconnecting", false) }
            is ServiceEvent.Unpaired -> { connection = null; link("Not paired", false) }
            is ServiceEvent.TokenRefused -> { connection = null; link("Muse refused the pairing", false) }
            is ServiceEvent.Connecting -> link("Connecting", false)
            is ServiceEvent.Waiting -> if (connection == null) link(when (e.reason) {
                WaitReason.UNPAIRED -> "Not paired"
                WaitReason.OFFLINE -> "No network"
                else -> "Reconnecting"
            }, false)
            else -> Unit
        }
    }
    private fun link(text: String, on: Boolean) { Log.i(TAG, "link: ${if (on) "connected" else text}"); app.ui.update { it.copy(link = text, connected = on) } }

    private fun commands() = listOf(
        Command("portal.volume", "Set the Portal's volume, 0 to 100.",
            required = mapOf("percent" to Parameter(JsonType.INTEGER, "0 to 100"))) { a ->
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val p = a.getInt("percent").coerceIn(0, 100)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (max * p + 50) / 100, 0)
            JSONObject().put("percent", p)
        },
        Command("portal.media", "Control what is playing on the Portal.",
            required = mapOf("action" to Parameter(JsonType.STRING, "play, pause, next or previous"))) { a ->
            val key = when (a.getString("action")) {
                "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                else -> throw CommandFailure("invalid_params", "action must be play, pause, next or previous")
            }
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            JSONObject().put("done", true)
        },
    )

    // --- The microphone ---

    private var lastEar = ""
    private fun ear(text: String) {
        if (text == lastEar) return
        lastEar = text
        Log.i(TAG, "ear: $text")
        app.ui.update { it.copy(ear = text) }
    }

    private suspend fun ear() {
        while (scope.isActive) {
            if (app.micTest) {
                try { if (rules.block() == null) micTest() } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "mictest: $e") }
                app.micTest = false; app.ui.update { it.copy(talk = null) }
            }
            val wanted = tapped || (app.listen && app.paired)
            val block = if (wanted) rules.block() else null
            if (!wanted || block != null) {
                if (tapped && block != null) { tapped = false; problem(block) }
                ear(block ?: if (app.paired) "Off" else "Off until paired")
                delay(500)
                continue
            }
            try { record() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w(TAG, "microphone: ${e.javaClass.simpleName}: ${e.message}")
                ear("Microphone not available"); hangUp("microphone"); tapped = false; delay(3_000)
            }
        }
    }

    @Volatile private var muted = false
    private var unmuteTries = 0

    /**
     * The Portal gives an app only silence unless one of its pages is on the screen (Meta's ProcessPolicy in audioserver).
     * Says so, and looks again now and then.
     */
    private suspend fun unmute() {
        muted = true
        unmuteTries++
        ear("Off: the Portal lets this app hear only while its page is open")
        delay(2_000L)
    }

    /** Holds the microphone until listening is off or something else needs it. */
    private suspend fun record() {
        reopen = false
        val mic = AndroidMic24kCapture(deviceRate = 48000, audioSource = app.source) // The Portal's microphones run at 48 kHz.
        var detector: Ear? = null
        val buffer = PreRollFrameBuffer()
        val ready = Channel<Unit>(Channel.CONFLATED)
        try {
            val wake = Ear(app.sensitive).also { detector = it }
            val shorts = ShortArray(VoiceCall.FRAME_SAMPLES)
            var frames = 0L
            var zeros = 0L
            var peak = 0f
            var deafUntil = 0L
            var wasTalking = false
            while (scope.isActive) {
                val pcm = mic.nextFrame()
                if (frames++ % 8 == 0L) { // About three times a second.
                    val block = rules.block()
                    if (block != null) { if (talking?.isActive == true) hangUp("call"); ear(block); return }
                    if ((reopen || app.micTest) && talking?.isActive != true) return
                    if (!app.listen && !tapped && talking?.isActive != true) return
                }
                val now = SystemClock.elapsedRealtime()
                // Android sometimes mutes an app started in the background: exact zeros, never a quiet room.
                if (pcm.all { it == 0.toByte() }) zeros++ else {
                    zeros = 0
                    if (muted) { Log.i(TAG, "microphone has sound again after $unmuteTries tries"); muted = false }
                    unmuteTries = 0
                }
                if (zeros == 50L) { unmute(); return }
                if (talking?.isActive == true) {
                    wasTalking = true
                    if (hearing) { buffer.pushFrame(pcm, now); ready.trySend(Unit) }
                    continue
                }
                if (wasTalking) { wasTalking = false; buffer.reset(); wake.reset(); deafUntil = now + 1_200 }
                buffer.pushFrame(pcm, now)
                if (!muted) ear(if (app.listen) "Listening for \"Hey Muse\"" else "Off")
                val n = pcm.size / 2
                ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts, 0, n)
                val heard = app.listen && now > deafUntil && wake.feed(shorts, n)
                val score = wake.score
                if (score >= 0.12f) Log.i(TAG, "wake score ${"%.2f".format(score)}, level ${VoiceCall.pcmRms(pcm)}${if (heard) ", taken" else ""}")
                peak = maxOf(peak, score)
                if (frames == 100L || frames % 1500 == 0L) { Log.i(TAG, "mic level ${VoiceCall.pcmRms(pcm)}, best wake score ${"%.2f".format(peak)}"); peak = 0f }
                if (heard || tapped) {
                    Log.i(TAG, if (heard) "heard Hey Muse, ${if (wake.sure) "sure" else "unsure"}" else "tapped")
                    patience = if (heard && !wake.sure) 3_000L else 6_000L
                    if (heard) runCatching { chime.startTone(ToneGenerator.TONE_PROP_BEEP, 90) }
                    tapped = false
                    hearing = true
                    buffer.startCapture(includePreRoll = heard)
                    talking = scope.launch { talk(buffer, ready) }
                }
            }
        } finally {
            mic.close(); detector?.close()
        }
    }

    /** Tries several corrections on the same live speech. Keeps only scores and levels, no sound. */
    private suspend fun micTest() {
        ear("Microphone test")
        val mic = AndroidMic24kCapture(deviceRate = 48000, audioSource = app.source)
        val tries = Tune.ALL.map { it to WakeWordDetector(WakeSensitivity.DEFAULT) }
        val high = Tune.ALL.map { WakeWordDetector(WakeSensitivity.HIGH) }
        try {
            val shorts = ShortArray(VoiceCall.FRAME_SAMPLES)
            val hits = IntArray(tries.size); val highHits = IntArray(tries.size)
            val best = FloatArray(tries.size)
            val end = SystemClock.elapsedRealtime() + 40_000
            var frames = 0
            var slow = 0L
            while (SystemClock.elapsedRealtime() < end) {
                val pcm = mic.nextFrame()
                val at = SystemClock.elapsedRealtimeNanos()
                val c = pcm.size / 2
                ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts, 0, c)
                for ((n, t) in tries.withIndex()) {
                    val tuned = t.first.apply(shorts, c)
                    if (t.second.feed(tuned, c)) hits[n]++
                    if (high[n].feed(tuned, c)) highHits[n]++
                    best[n] = maxOf(best[n], t.second.takePeakScore())
                }
                slow = maxOf(slow, (SystemClock.elapsedRealtimeNanos() - at) / 1_000_000)
                if (frames++ % 10 == 0) app.ui.update { it.copy(talk = Talk("Microphone test",
                    "Say \"Hey Muse\" every 3 seconds, as you normally would",
                    "Heard: ${hits.maxOrNull()}   (${(end - SystemClock.elapsedRealtime()) / 1000 + 1} s)")) }
            }
            Log.i(TAG, "mictest last mic level ${VoiceCall.pcmRms(mic.nextFrame())}")
            for ((n, t) in tries.withIndex()) Log.i(TAG, "mictest ${t.first.name}: hits ${hits[n]}, with high sensitivity ${highHits[n]}, best ${"%.2f".format(best[n])}")
            Log.i(TAG, "mictest slowest frame $slow ms of 40")
        } finally { mic.close(); tries.forEach { it.second.close() }; high.forEach { it.close() } }
    }

    // --- Voice notes, for accounts without live voice ---

    /** Records until the speaker pauses, asks Muse, and shows and speaks the answer. */
    private suspend fun note(source: VoicePcmSource, preRoll: Int) {
        talk { it.copy(phase = "Listening") }
        val sound = java.io.ByteArrayOutputStream()
        val pause = Pause(patience)
        while (true) {
            val pcm = source.nextFrame() ?: return
            sound.write(pcm)
            if (sound.size() <= preRoll + 9_600) continue // The wake word itself, and the beep.
            val end = pause.add(VoiceCall.pcmRms(pcm), pcm.size / 48L)
            if (pause.waited / 1_000 != (pause.waited - pcm.size / 48L) / 1_000) Log.i(TAG, "note: $pause")
            if (end == Pause.End.NOTHING) { hearing = false; Log.i(TAG, "note: nothing said, $pause"); return }
            if (end != null) { Log.i(TAG, "note: ended by $end"); break }
        }
        hearing = false
        Log.i(TAG, "note: ${sound.size() / 48} ms, speech ${pause.spoken} ms")
        ask(sound.toByteArray())
    }

    private suspend fun ask(pcm: ByteArray) {
        val session = connection?.session ?: throw IOException("not connected")
        talk { it.copy(phase = "Thinking") }
        val at = SystemClock.elapsedRealtime()
        val answer = session.sendAndWait(ChatMessage.Voice(wav(pcm), voice = true, device = "mcu-wearable"), app.chat, 120_000) { e ->
            if (e is ChatReply && e.text.isNotBlank()) talk { it.copy(phase = "Answering", muse = plain(e.text)) }
        }
        Log.i(TAG, "note: sent ${answer.sent}, problem ${answer.problem}, answer ${answer.reply?.length} characters after ${SystemClock.elapsedRealtime() - at} ms")
        val text = plain(answer.reply.orEmpty())
        if (text.isBlank()) { problem(if (answer.problem == ChatProblem.TIMEOUT) "Muse is still working. Look in the Muse app." else "Muse gave no answer"); delay(4_000); return }
        talk { it.copy(phase = "Muse", muse = text) }
        val began = SystemClock.elapsedRealtime()
        for (r in answer.replies) if (r.text.isNotBlank()) speak(session, r.messageId)
        // Time to read it, also when it could not be spoken.
        delay((5_000L + text.length * 60L - (SystemClock.elapsedRealtime() - began)).coerceIn(3_000L, 40_000L))
    }

    private fun plain(s: String) = s.replace(Regex("[*_`#]+"), "").trim()

    /** Speaks while the sound is still arriving: a long answer takes many seconds to arrive. */
    private suspend fun speak(session: LinkSession, id: String) = coroutineScope {
        val asked = SystemClock.elapsedRealtime()
        fun after() = "${SystemClock.elapsedRealtime() - asked} ms"
        val pieces = Channel<ByteArray>(Channel.UNLIMITED)
        val news = Channel<Unit>(Channel.CONFLATED)
        val download = launch {
            var bytes = 0
            try {
                for (left in 2 downTo 0) try { // Now and then Muse refuses at first (HTTP 500).
                    session.streamTts(id) { bytes += it.size; pieces.send(it); news.send(Unit) }
                    break
                } catch (e: IOException) {
                    if (left == 0 || bytes > 0) throw e
                    Log.w(TAG, "spoken answer: ${e.message}, asking again")
                    delay(700)
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { Log.w(TAG, "spoken answer: ${e.message}")
            } finally { pieces.close(); news.close() }
            Log.i(TAG, "spoken answer: $bytes bytes in ${after()}")
        }
        val watch = launch { // Without this, a connection that hangs would keep the card open.
            while (true) {
                val more = withTimeoutOrNull(15_000) { news.receiveCatching().isSuccess }
                if (more == false) break
                if (more == null) { Log.w(TAG, "spoken answer: too slow"); download.cancel(); break }
            }
        }
        val player = Mp3Player { Log.i(TAG, "spoken answer: speaking after ${after()}") }
        try {
            withContext(Dispatchers.IO) { player.play(pieces) }
            Log.i(TAG, "spoken answer: finished after ${after()}, gaps ${player.gaps}")
        } catch (e: CancellationException) { Log.i(TAG, "spoken answer: stopped after ${after()}"); throw e
        } catch (e: Exception) { Log.w(TAG, "spoken answer: $e")
        } finally { download.cancel(); watch.cancel() }
    }


    // --- The conversation ---

    private fun hangUp(why: String) { call?.requestHangup(why) ?: talking?.cancel() }
    private fun talk(change: (Talk) -> Talk) = app.ui.update { u -> u.copy(talk = u.talk?.let(change)) }
    private fun problem(text: String) {
        app.ui.update { it.copy(talk = Talk(text)) }
        scope.launch { delay(4_000); if (talking?.isActive != true) app.ui.update { it.copy(talk = null) } }
    }

    @Suppress("DEPRECATION")
    private suspend fun talk(buffer: PreRollFrameBuffer, ready: Channel<Unit>) {
        val screen = getSystemService(PowerManager::class.java).newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "muse:talk")
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build()
        val stop = CompletableDeferred<Unit>()
        var track: AndroidPcm24kTrack? = null
        var line: Job? = null
        var failure: String? = null
        app.ui.update { it.copy(talk = Talk("Connecting"), problem = null) }
        screen.acquire(11 * 60_000L)
        audio.requestAudioFocus(focus)
        try {
            val to = withTimeoutOrNull(8_000) { while (connection == null) delay(200); connection }
            if (to == null) { failure = "Muse is not connected"; return }
            val source = object : VoicePcmSource {
                override val realtime = true
                override fun backlogBytes() = buffer.backlogBytes()
                override suspend fun nextFrame(): ByteArray? {
                    while (currentCoroutineContext().isActive) {
                        buffer.pollTriggeredFrame()?.let { return it }
                        withTimeoutOrNull(80) { ready.receive() }
                    }
                    return null
                }
            }
            if (System.currentTimeMillis() - app.liveRefused < DAY) { note(source, buffer.preRollBytesAtTrigger); return }
            val speaker = AndroidPcm24kTrack().also { track = it }
            val session = LinkSession(to.noiseHost, to.vmId, to.vm.vmAuthToken, DeviceDescription(to.pairing.nodeId, "Portal", "0.1"),
                registerDevice = false, appId = "hatch-web", ownerGuard = { app.store.pairingMatchesOwner(to.pairing.pairingId) })
            line = scope.launch { session.run(stop) }
            session.waitTransportReady(20_000L)
            val silence = CallSilenceTimer(onCountdown = {})
            val conversation = VoiceCall(session, deviceId = to.pairing.nodeId, silenceTimer = silence, screen = true, halfDuplex = true,
                overallTimeoutSec = 600.0, timezone = TimeZone.getDefault().id.takeIf { it.matches(Regex("[A-Za-z0-9_+/-]{1,63}")) }) { e ->
                when (e) {
                    is VoiceCallEvent.Ready -> { Log.i(TAG, "conversation open"); talk { it.copy(phase = "Listening") } }
                    is VoiceCallEvent.WorkingChanged -> talk { it.copy(phase = if (e.working) "Thinking" else "Listening") }
                    is VoiceCallEvent.UserTranscript -> { silence.speech(); talk { it.copy(you = e.text, muse = "", phase = "Thinking") } }
                    is VoiceCallEvent.ResponseStarted -> talk { it.copy(muse = "", phase = "Speaking") }
                    is VoiceCallEvent.TranscriptDelta -> talk { it.copy(muse = it.muse + e.text) }
                    is VoiceCallEvent.TranscriptDone -> { silence.reply(e.text); talk { it.copy(muse = e.text) } }
                    is VoiceCallEvent.ResponseDone -> talk { it.copy(phase = "Listening") }
                    else -> Unit
                }
            }
            call = conversation
            try {
                Log.i(TAG, "conversation ended: ${conversation.run(source, speaker, realtimeInput = true)}")
            } catch (e: HttpStatusException) {
                if ("voice_gate_denied" !in e.body.decodeToString()) throw e
                Log.i(TAG, "live voice is not enabled for this account, using voice notes")
                app.liveRefused = System.currentTimeMillis()
                call = null
                note(source, buffer.preRollBytesAtTrigger)
            }
        } catch (e: TimeoutCancellationException) {
            failure = "Muse did not answer"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = (e as? HttpStatusException)?.body?.decodeToString()?.take(200) ?: ""
            Log.w(TAG, "conversation failed: ${e.javaClass.simpleName}: ${e.message} $detail")
            failure = "The conversation was cut off"
        } finally {
            call = null
            stop.complete(Unit)
            runCatching { track?.close() }
            audio.abandonAudioFocusRequest(focus)
            if (screen.isHeld) screen.release()
            withContext(NonCancellable) { withTimeoutOrNull(2_000) { line?.join() } ?: line?.cancel() }
            app.ui.update { it.copy(talk = null) }
            failure?.let { problem(it) }
        }
    }
}
