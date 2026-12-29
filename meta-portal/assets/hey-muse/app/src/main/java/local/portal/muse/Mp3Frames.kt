package local.portal.muse

/** Cuts MP3 that arrives in pieces of any size into whole frames, as the decoder wants them. */
class Mp3Frames {
    var rate = 0; private set
    var channels = 0; private set
    private var data = ByteArray(0)
    private var skip = 0

    fun add(piece: ByteArray): List<ByteArray> {
        data += piece
        val out = ArrayList<ByteArray>()
        var at = 0
        while (true) {
            if (skip > 0) { val n = minOf(skip, data.size - at); at += n; skip -= n }
            if (data.size - at < 10) break
            if (data[at] == 'I'.code.toByte() && data[at + 1] == 'D'.code.toByte() && data[at + 2] == '3'.code.toByte()) {
                skip = 10 + (6..9).fold(0) { n, i -> (n shl 7) or (data[at + i].toInt() and 0x7F) }
                continue
            }
            val length = length(at)
            if (length == 0) { at++; continue }
            if (data.size - at < length) break
            out += data.copyOfRange(at, at + length)
            at += length
        }
        data = data.copyOfRange(at, data.size)
        return out
    }

    /** Bytes in the frame that starts here, or 0 if none does. */
    private fun length(at: Int): Int {
        val b = data[at + 1].toInt() and 0xFF
        val c = data[at + 2].toInt() and 0xFF
        if (data[at] != 0xFF.toByte() || b and 0xE0 != 0xE0 || b and 0x06 != 0x02) return 0 // Layer III only.
        val version = b shr 3 and 3 // 3: MPEG 1, 2: MPEG 2, 0: MPEG 2.5
        val speed = c shr 4
        val hz = c shr 2 and 3
        if (version == 1 || speed == 0 || speed == 15 || hz == 3) return 0
        rate = RATES[hz] shr when (version) { 3 -> 0; 2 -> 1; else -> 2 }
        channels = if (data[at + 3].toInt() shr 6 and 3 == 3) 1 else 2
        return (if (version == 3) 144_000 * SPEEDS_1[speed] else 72_000 * SPEEDS_2[speed]) / rate + (c shr 1 and 1)
    }

    private companion object {
        val RATES = intArrayOf(44_100, 48_000, 32_000)
        val SPEEDS_1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
        val SPEEDS_2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
    }
}
