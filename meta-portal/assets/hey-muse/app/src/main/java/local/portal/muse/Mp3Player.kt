package local.portal.muse

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import java.nio.ByteBuffer
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay

/** Speaks MP3 while it is still arriving. Android's MediaPlayer first waits for the whole of it. */
class Mp3Player(private val onStart: () -> Unit) {
    /** Times the sound ran out before more had arrived. */
    var gaps = 0; private set
    private var codec: MediaCodec? = null
    private var track: AudioTrack? = null
    private var written = 0L
    private val info = MediaCodec.BufferInfo()

    /** Returns when all of it has been heard. */
    suspend fun play(pieces: ReceiveChannel<ByteArray>) {
        val frames = Mp3Frames()
        try {
            for (piece in pieces) for (frame in frames.add(piece)) {
                val c = codec ?: open(frames.rate, frames.channels).also { codec = it }
                feed(c, frame)
                drain(c, 0)
            }
            val c = codec ?: return
            feed(c, null)
            while (!drain(c, 10_000)) delay(1)
            val t = track ?: return
            begin(t)
            gaps = t.underrunCount
            val end = System.nanoTime() + 3_000_000_000L
            while (t.playbackHeadPosition.toLong() and 0xffffffffL < written && System.nanoTime() < end) delay(20)
            delay(100) // From there to the speaker.
        } finally {
            codec?.release()
            track?.let { it.pause(); it.flush(); it.release() }
        }
    }

    private fun open(rate: Int, channels: Int) = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_MPEG).apply {
        try {
            configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_MPEG, rate, channels), null, null, 0)
            start()
        } catch (e: Exception) { release(); throw e }
    }

    /** One frame, or null for the end. */
    private suspend fun feed(c: MediaCodec, frame: ByteArray?) {
        while (true) {
            val i = c.dequeueInputBuffer(5_000)
            if (i < 0) { drain(c, 0); continue }
            if (frame != null) c.getInputBuffer(i)!!.put(frame)
            c.queueInputBuffer(i, 0, frame?.size ?: 0, 0, if (frame == null) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            return
        }
    }

    /** Sends what is decoded to the speaker. True at the end. */
    private suspend fun drain(c: MediaCodec, waitUs: Long): Boolean {
        while (true) {
            val i = c.dequeueOutputBuffer(info, waitUs)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) return false
            if (i < 0) continue
            val sound = c.getOutputBuffer(i)!!
            sound.position(info.offset).limit(info.offset + info.size)
            if (info.size > 0) write(track ?: speaker(c.outputFormat).also { track = it }, sound)
            c.releaseOutputBuffer(i, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }

    private fun speaker(f: MediaFormat): AudioTrack {
        val rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val mask = if (f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(mask).build()
        return AudioTrack.Builder().setAudioFormat(format)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT), rate * 2 * format.channelCount * HEAD_START_MS / 1_000))
            .build()
    }

    /** Never blocks, so that End stops it at once. */
    private suspend fun write(t: AudioTrack, sound: ByteBuffer) {
        while (sound.hasRemaining()) {
            val n = t.write(sound, sound.remaining(), AudioTrack.WRITE_NON_BLOCKING)
            if (n < 0) throw java.io.IOException("speaker error $n")
            written += n / t.format.channelCount / 2
            if (sound.hasRemaining()) { begin(t); delay(10) }
        }
    }

    /** Once the track is full, so that a short hiccup in the network is not heard. */
    private fun begin(t: AudioTrack) {
        if (t.playState == AudioTrack.PLAYSTATE_PLAYING) return
        t.play()
        onStart()
    }

    private companion object { const val HEAD_START_MS = 500 }
}
