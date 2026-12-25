package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.IOException

/**
 * The microphone as a pipe the speech service reads from. Recorded here, by the visible keyboard:
 * a phone that limits the service in the background may keep the microphone from it. The sound is
 * only passed on, never kept.
 */
internal class Microphone private constructor(private val record: AudioRecord, pipe: Array<ParcelFileDescriptor>) {
    private val source = pipe[0]
    private val sink = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])

    @Volatile private var open = true

    private val pump = Thread({
        val sound = ByteArray(CHUNK)
        try {
            while (open) {
                val n = record.read(sound, 0, sound.size)
                if (n < 0) break
                if (n > 0 && writable()) sink.write(sound, 0, n)
            }
        } catch (_: IOException) {
            // The service closed its end.
        } catch (_: ErrnoException) {
        } finally {
            record.release()
            try {
                sink.close()
            } catch (_: IOException) {
            }
        }
    }, "microphone")

    /** Waits for room in the pipe, so a service that stops reading cannot hold the microphone on. */
    private fun writable(): Boolean {
        val poll = StructPollfd().apply {
            fd = sink.fd
            events = OsConstants.POLLOUT.toShort()
        }
        while (open) if (Os.poll(arrayOf(poll), POLL_MS) > 0) return true
        return false
    }

    /** Tells the service in [request] to read from here. */
    fun describe(request: Intent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        request.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
    }

    /** Ends the sound; the service still gets what was said before. */
    fun end() {
        open = false
    }

    fun close() {
        end()
        source.close()
    }

    companion object {
        private const val RATE = 16_000

        /** 20 ms of sound: under what a pipe takes whole once it has room. */
        private const val CHUNK = RATE / 50 * 2
        private const val POLL_MS = 100

        /** Enough for what is said while the service starts. */
        private const val BUFFER = RATE * 2 * 4

        /** Null when the microphone cannot be had here: the service then tries its own. */
        @SuppressLint("MissingPermission") // Dictation asks before it listens.
        fun open(): Microphone? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    BUFFER,
                )
            } catch (_: IllegalArgumentException) {
                return null
            }
            try {
                if (record.state == AudioRecord.STATE_INITIALIZED) {
                    record.startRecording()
                    if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        return Microphone(record, ParcelFileDescriptor.createPipe()).apply { pump.start() }
                    }
                }
            } catch (_: IllegalStateException) {
            } catch (_: IOException) {
            }
            record.release()
            return null
        }
    }
}
