package local.portal.muse

import android.content.Context
import android.os.SystemClock
import io.github.muserooms.muse.audio.checkAudio
import io.github.muserooms.muse.rtc.MuseOpusEncoder
import io.github.muserooms.muse.wakeword.WakeWordDetector
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Checks the parts that Android 9 lacks, without the microphone, the speaker or the network. */
object SelfTest {
    /** When each setting wakes on the sound files put there, in seconds. Four files at a time. */
    fun scan(c: Context) {
        val dir = c.getExternalFilesDir(null)!!
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        File(dir, "scan.txt").delete()
        val lines = dir.listFiles()!!.filter { it.name.endsWith(".pcm") }.flatMap { f -> listOf(false, true).map { sensitive ->
            pool.submit(java.util.concurrent.Callable {
                val times = ArrayList<String>()
                Ear(sensitive).use { ear -> f.inputStream().buffered(1 shl 16).use { i ->
                    val b = ByteArray(1920); val s = ShortArray(960); var at = 0L
                    while (true) {
                        var n = 0
                        while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }
                        if (n < 2) break
                        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s, 0, n / 2); at += n / 2
                        if (ear.feed(s, n / 2)) times += "%.2f".format(java.util.Locale.ROOT, at / 24000.0)
                    }
                } }
                "${f.name} ${if (sensitive) "extra" else "normal"} ${times.joinToString(",")}"
            })
        } }.map { it.get() }
        pool.shutdown()
        File(dir, "scan.tmp").writeText(lines.joinToString("\n") + "\n")
        File(dir, "scan.tmp").renameTo(File(dir, "scan.txt"))
    }

    fun run(c: Context): String = runCatching {
        val out = StringBuilder()
        checkAudio().forEach { out.append("${it.name}: ${it.status}; ") }
        MuseOpusEncoder().use { e ->
            val pcm = ByteBuffer.allocate(MuseOpusEncoder.FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until MuseOpusEncoder.FRAME_BYTES / 2) pcm.putShort((8000 * sin(2 * PI * 440 * i / 48000)).toInt().toShort())
            val at = SystemClock.elapsedRealtimeNanos()
            var bytes = 0
            repeat(500) { bytes += e.encode(pcm.array()).size }
            out.append("Opus: 10 s of sound to $bytes bytes in ${(SystemClock.elapsedRealtimeNanos() - at) / 1_000_000} ms; ")
        }
        WakeWordDetector().use { d ->
            d.selfCheck()
            out.append("wake word: tones ignored; ")
            // Sound files put there by the test script, 24 kHz mono 16-bit without a header.
            c.getExternalFilesDir(null)?.listFiles()?.filter { it.name.endsWith(".pcm") }?.sorted()?.forEach { f: File ->
                val s = f.readBytes().let { b -> ShortArray(b.size / 2).also { ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) } }
                val at = SystemClock.elapsedRealtimeNanos()
                val counts = listOf(false, true).map { sensitive -> Ear(sensitive).use { ear ->
                    var hits = 0; var sure = 0
                    for (p in s.indices step 960) { val f2 = s.copyOfRange(p, minOf(p + 960, s.size)); if (ear.feed(f2, f2.size)) { hits++; if (ear.sure) sure++ } }
                    "$hits ($sure sure)" } }
                val ms = (SystemClock.elapsedRealtimeNanos() - at) / 1_000_000
                out.append("${f.name}: normal ${counts[0]}, extra sensitive ${counts[1]}, ${s.size / 24} ms of sound in $ms ms; ")
            }
        }
        out.toString()
    }.getOrElse { "FAILED ${it.javaClass.simpleName}: ${it.message}" }
}
