package local.portal.muse

/**
 * Finds the end of a spoken question from sound levels. Room noise, a TV or a door must not keep it
 * waiting: quiet is judged against how loud the speaker was, and short noises don't restart the pause.
 */
class Pause(private val patience: Long) {
    enum class End { PAUSE, LIMIT, NOTHING }

    var spoken = 0L; private set
    var waited = 0L; private set
    private var quiet = 0L
    private var burst = 0L
    private var voice = 0f
    private var last = 0
    private val threshold get() = maxOf(FLOOR, (voice * 0.25f).toInt())

    fun add(level: Int, ms: Long): End? {
        last = level
        waited += ms
        if (level >= threshold) {
            burst += ms
            spoken += ms
            voice += (level - voice) * if (level > voice) 0.3f else 0.03f
        } else burst = 0
        if (burst >= BURST_MS) quiet = 0 else quiet += ms
        return when {
            spoken < MIN_SPEECH_MS -> if (waited > patience) End.NOTHING else null
            quiet > PAUSE_MS -> End.PAUSE
            waited > LIMIT_MS -> End.LIMIT
            else -> null
        }
    }

    override fun toString() = "waited $waited, speech $spoken, quiet $quiet, level $last of $threshold"

    private companion object {
        const val FLOOR = 150
        const val BURST_MS = 120L
        const val MIN_SPEECH_MS = 240L
        const val PAUSE_MS = 1_300L
        const val LIMIT_MS = 15_000L
    }
}
