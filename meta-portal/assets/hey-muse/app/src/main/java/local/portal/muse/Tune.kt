package local.portal.muse

import io.github.muserooms.muse.wakeword.WakeSensitivity
import io.github.muserooms.muse.wakeword.WakeWordDetector
import java.util.Random

/**
 * Prepares the Portal's sound for the wake word model only; conversations get the sound as it is.
 * The Portal's noise filter leaves pauses almost silent, unlike the rooms the model was trained on.
 */
class Tune(val name: String, private val gain: Float, private val noise: Float) {
    private val random = Random(1)
    private val out = ShortArray(960)
    fun apply(pcm: ShortArray, n: Int): ShortArray {
        for (i in 0 until n) out[i] = (pcm[i] * gain + if (noise > 0) random.nextGaussian().toFloat() * noise else 0f)
            .coerceIn(-32768f, 32767f).toInt().toShort()
        return out
    }
    companion object {
        val ALL = listOf(Tune("as it is", 1f, 0f), Tune("louder x3", 3f, 0f), Tune("louder x8", 8f, 0f), Tune("quieter", 0.3f, 0f),
            Tune("room noise 20", 1f, 20f), Tune("room noise 80", 1f, 80f), Tune("louder x3, room noise 60", 3f, 60f), Tune("louder x3, room noise 200", 3f, 200f))
    }
}

/**
 * Hears "Hey Muse". One person's voice at 1-2 m was caught 11 times with louder sound and high sensitivity,
 * 9 times without. A second, stricter detector tells how sure it is.
 */
class Ear(sensitive: Boolean) : java.io.Closeable {
    private val tune = if (sensitive) Tune("louder x8", 8f, 0f) else Tune("as it is", 1f, 0f)
    private val main = WakeWordDetector(if (sensitive) WakeSensitivity.HIGH else WakeSensitivity.DEFAULT)
    private val strict = if (sensitive) WakeWordDetector(WakeSensitivity.DEFAULT) else null
    private var sureAt = -1_000_000L
    private var clock = 0L
    var score = 0f; private set
    /** Whether the stricter detector heard it too, within the last second. */
    val sure get() = strict == null || clock - sureAt < 24_000
    fun feed(pcm: ShortArray, n: Int): Boolean {
        clock += n
        if (strict?.feed(pcm, n) == true) sureAt = clock
        val heard = main.feed(tune.apply(pcm, n), n)
        score = main.takePeakScore()
        return heard
    }
    fun reset() { main.reset(); strict?.reset(); sureAt = -1_000_000L }
    override fun close() { main.close(); strict?.close() }
}
