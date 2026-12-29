package local.portal.muse

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 24 kHz mono 16-bit sound as a WAV file. */
internal fun wav(pcm: ByteArray): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
    put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
    putInt(24_000); putInt(48_000); putShort(2); putShort(16); put("data".toByteArray()); putInt(pcm.size); put(pcm)
}.array()
