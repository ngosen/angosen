package io.github.ngosen.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import io.github.ngosen.keyboard.Clip
import io.github.ngosen.keyboard.Key
import io.github.ngosen.keyboard.KeyVoice
import io.github.ngosen.keyboard.Layout
import io.github.ngosen.keyboard.SoundPace
import io.github.ngosen.keyboard.SoundSet
import java.io.IOException

/**
 * Plays the sound of each key. Both ways of playing follow the phone's system volume, so a phone
 * on silent keeps quiet, unless the user wants our sounds to follow the media volume instead. Starting a sound can take a few milliseconds, so it has its own thread:
 * the letter never waits for it.
 */
internal class KeySounds(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: Player? = null

    /** The set playing, or null while off. */
    private var set: SoundSet? = null
    private var loudness = 0f
    private var plain = false
    private var media = false

    /** The microphone is listening: it would hear the keys. */
    var hushed = false

    /**
     * Plays [wanted] at [percent] of full volume from now on; null turns the sounds off. [whenSilent]:
     * a phone on silent still sounds the keys, which Android's own sound cannot do.
     */
    fun use(wanted: SoundSet?, percent: Int, whenSilent: Boolean, plain: Boolean = false) {
        this.plain = plain
        loudness = wanted?.let { KeyVoice.loudness(percent, it) } ?: 0f
        val media = followsMedia(wanted, whenSilent)
        if (wanted == set && media == this.media) return
        set = wanted
        this.media = media
        if (wanted == null) {
            close()
            return
        }
        (player ?: Player().also { player = it }).load(wanted, media)
    }

    fun down(key: Key, layout: Layout) {
        if (set == null || hushed) return
        val clip = KeyVoice.down(key, layout, plain)
        player?.play(clip, loudness, phone = set == SoundSet.PHONE)
    }

    fun close() {
        set = null
        player?.close()
        player = null
    }

    /** A thread and the sounds loaded on it: one closing late cannot take the next one's sounds along. */
    private inner class Player {
        private val thread = HandlerThread("key-sounds", Process.THREAD_PRIORITY_AUDIO).apply { start() }
        private val handler = Handler(thread.looper)

        // Touched only on the thread.
        private var pool: SoundPool? = null
        private val clips = HashMap<Clip, Int>()
        private val pace = SoundPace()

        fun load(wanted: SoundSet, media: Boolean) {
            handler.post {
                unload()
                wanted.folder?.let { open(it, media) }
            }
        }

        fun play(clip: Clip, gain: Float, phone: Boolean) {
            handler.post {
                if (!pace.starts(SystemClock.uptimeMillis())) return@post
                if (phone) {
                    audio?.playSoundEffect(EFFECTS[clip] ?: AudioManager.FX_KEYPRESS_STANDARD, gain)
                } else {
                    // A clip still loading plays nothing. At its own speed, for Android not to resample it.
                    clips[clip]?.let { pool?.play(it, gain, gain, 0, 0, 1f) }
                }
            }
        }

        fun close() {
            handler.post(::unload)
            thread.quitSafely()
        }

        private fun open(folder: String, media: Boolean) {
            val p = SoundPool.Builder()
                .setMaxStreams(STREAMS)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(if (media) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .apply {
                            // Media can be recorded by other apps, and keys tell when and what is typed.
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
                            }
                        }
                        .build(),
                )
                .build()
            pool = p
            for (clip in Clip.entries) {
                try {
                    context.assets.openFd("sounds/$folder/${clip.file}.wav").use { clips[clip] = p.load(it, 1) }
                } catch (_: IOException) {
                    // That key stays silent.
                }
            }
        }

        private fun unload() {
            pool?.release()
            pool = null
            clips.clear()
        }
    }

    companion object {
        // Two fast thumbs, a key each still ringing.
        private const val STREAMS = 4

        private val EFFECTS = mapOf(
            Clip.SPACE to AudioManager.FX_KEYPRESS_SPACEBAR,
            Clip.BACKSPACE to AudioManager.FX_KEYPRESS_DELETE,
            Clip.ENTER to AudioManager.FX_KEYPRESS_RETURN,
        )

        /** Whether [set] sounds at the media volume rather than the system's. */
        fun followsMedia(set: SoundSet?, whenSilent: Boolean) = whenSilent && set?.folder != null

        /** Whether the phone's own volume leaves nothing to hear. */
        fun phoneSilent(context: Context, media: Boolean): Boolean {
            val audio = context.getSystemService(AudioManager::class.java) ?: return false
            if (media) return audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
            return audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.getStreamVolume(AudioManager.STREAM_SYSTEM) == 0
        }
    }
}
