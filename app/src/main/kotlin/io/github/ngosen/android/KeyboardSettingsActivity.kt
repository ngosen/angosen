package io.github.ngosen.android

import android.content.ActivityNotFoundException
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.TextView
import io.github.ngosen.keyboard.HoldTime
import io.github.ngosen.keyboard.KeyKind
import io.github.ngosen.keyboard.Layouts
import io.github.ngosen.keyboard.SoundSet
import io.github.ngosen.keyboard.Vibration

/** What a key does when touched: vibration, sound, its letter popping up, and what holding it gives. */
internal class KeyboardSettingsActivity : SettingsPage() {
    private var showLevel = {}
    private var showSounds = {}
    private val sounds by lazy { KeySounds(this) }

    // The sample's keys still to be played.
    private val sample = Handler(Looper.getMainLooper())

    // The phone's volume may be turned while this page is open.
    private val volume = object : ContentObserver(sample) {
        override fun onChange(selfChange: Boolean) = showSounds()
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volume)
    }

    /** The phone's keyboard vibration may have changed meanwhile. */
    override fun onResume() {
        super.onResume()
        showLevel()
        showSounds()
    }

    override fun onStop() {
        super.onStop()
        contentResolver.unregisterContentObserver(volume)
        quiet()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The try field stays in view above the settings, so a change shows while the keyboard is up.
        page(R.layout.activity_keyboard_settings, pinHeader = roomToPin())
        markHeadings(R.id.hold_heading)

        showLevel = vibrateLevel()
        bindSwitch(R.id.row_preview, R.id.switch_preview, prefs.keyPreview) { prefs.keyPreview = it }
        bindSwitch(R.id.row_pinches, R.id.switch_pinches, prefs.pinches) { prefs.pinches = it }
        bindSwitch(R.id.row_hold_symbols, R.id.switch_hold_symbols, prefs.holdSymbols) { prefs.holdSymbols = it }
        holdTime()
        val vibrate = bindSwitch(R.id.row_vibrate, R.id.switch_vibrate, prefs.vibrate) {
            prefs.vibrate = it
            showLevel()
        }
        showSounds = keySounds()
        val sound = bindSwitch(R.id.row_key_sounds, R.id.switch_key_sounds, prefs.keySounds) {
            prefs.keySounds = it
            if (!it) quiet()
            showSounds()
        }
        // The keyboard's own tools switch these too, with this page behind it.
        listen {
            if (vibrate.isChecked == prefs.vibrate && sound.isChecked == prefs.keySounds) return@listen
            vibrate.isChecked = prefs.vibrate
            sound.isChecked = prefs.keySounds
            if (!prefs.keySounds) quiet()
            showLevel()
            showSounds()
        }
    }

    /**
     * The strength slider, shown while vibration is on, or the way to the phone's own page where
     * that decides; returns how to show or hide them again.
     */
    private fun vibrateLevel(): () -> Unit {
        val group = findViewById<View>(R.id.group_vibrate_level)
        val value = findViewById<TextView>(R.id.vibrate_level_value)
        val seek = findViewById<SeekBar>(R.id.vibrate_level_seek)
        val names = resources.getStringArray(R.array.vibrate_levels)
        seek.isSaveEnabled = false
        seek.max = Vibration.STRONGEST
        fun show(level: Int) {
            value.text = names[level]
            showValue(seek, value.text, Vibration.SYSTEM, 1)
        }
        fun set(level: Int) {
            prefs.vibrateLevel = level
            KeyFeel.level = level
            seek.progress = level
            show(level)
            // Each step vibrates as a key will, so the user feels what they chose.
            KeyFeel.tap(seek)
        }
        seek.progress = prefs.vibrateLevel
        show(prefs.vibrateLevel)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) set(progress)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        findViewById<View>(R.id.vibrate_level_reset).setOnClickListener { set(Vibration.SYSTEM) }
        val phonePage = KeyFeel.phonePage(this)
        val phoneRow = findViewById<View>(R.id.row_vibrate_phone)
        phoneRow.setOnClickListener {
            try {
                phonePage?.let(::startActivity)
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return {
            fun shown(on: Boolean) = if (on && prefs.vibrate) View.VISIBLE else View.GONE
            group.visibility = shown(phonePage == null)
            phoneRow.visibility = shown(phonePage != null)
            val vibrates = KeyFeel.phoneVibrates(this)
            findViewById<TextView>(R.id.vibrate_phone_status)
                .setText(if (vibrates) R.string.vibrate_phone_on else R.string.vibrate_phone_off)
            findViewById<TextView>(R.id.vibrate_level_summary)
                .setText(if (vibrates) R.string.vibrate_level_summary else R.string.vibrate_level_off)
        }.also { it() }
    }

    /** How long a key is held for its other characters; the try field above feels each step. */
    private fun holdTime() {
        val value = findViewById<TextView>(R.id.hold_value)
        val seek = findViewById<SeekBar>(R.id.hold_seek)
        seek.isSaveEnabled = false
        seek.max = (HoldTime.MAX_MS - HoldTime.MIN_MS) / HoldTime.STEP_MS
        fun show() {
            value.text = holdSaid()
            showValue(seek, value.text, HoldTime.MIN_MS, HoldTime.STEP_MS)
        }
        fun set(ms: Int) {
            prefs.holdMs = ms
            show()
            applyToKeyboard()
        }
        fun place() {
            seek.progress = (prefs.holdMs - HoldTime.MIN_MS) / HoldTime.STEP_MS
        }
        place()
        show()
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) set(HoldTime.MIN_MS + progress * HoldTime.STEP_MS)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        findViewById<View>(R.id.hold_reset).setOnClickListener {
            set(HoldTime.DEFAULT_MS)
            place()
        }
    }

    /** Which sound and how loud, shown while the sounds are on; returns how to show or hide them again. */
    private fun keySounds(): () -> Unit {
        // The set loads as it is chosen: heard a moment later it is whole.
        fun hear() {
            sounds.use(prefs.keySound, prefs.keySoundVolume, prefs.keySoundsWhenSilent)
            sample.removeCallbacksAndMessages(SAMPLE)
            playSample()
        }
        soundTiles {
            prefs.keySound = it
            showSounds()
            hear()
            applyToKeyboard()
        }
        bindSwitch(R.id.row_sounds_when_silent, R.id.switch_sounds_when_silent, prefs.keySoundsWhenSilent) {
            prefs.keySoundsWhenSilent = it
            showSounds()
            hear()
        }
        val value = findViewById<TextView>(R.id.key_sound_volume_value)
        val seek = findViewById<SeekBar>(R.id.key_sound_volume_seek)
        seek.isSaveEnabled = false
        seek.max = (100 - VOLUME_STEP) / VOLUME_STEP
        fun show() {
            value.text = getString(R.string.percent, prefs.keySoundVolume)
            showValue(seek, value.text, VOLUME_STEP, VOLUME_STEP)
        }
        seek.progress = prefs.keySoundVolume / VOLUME_STEP - 1
        show()
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                prefs.keySoundVolume = (progress + 1) * VOLUME_STEP
                show()
                hear()
                applyToKeyboard()
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
        return {
            findViewById<View>(R.id.group_key_sounds).visibility = if (prefs.keySounds) View.VISIBLE else View.GONE
            val ours = prefs.keySound.folder != null
            findViewById<View>(R.id.row_sounds_when_silent).visibility = if (ours) View.VISIBLE else View.GONE
            val media = KeySounds.followsMedia(prefs.keySound, prefs.keySoundsWhenSilent)
            // The volume buttons change what the slider here is heard through.
            volumeControlStream = if (media) AudioManager.STREAM_MUSIC else AudioManager.STREAM_SYSTEM
            val silent = prefs.keySounds && KeySounds.phoneSilent(this, media)
            findViewById<TextView>(R.id.key_sounds_summary).setText(
                when {
                    silent && media -> R.string.key_sounds_silent_media
                    silent -> R.string.key_sounds_silent
                    media -> R.string.key_sounds_summary_media
                    else -> R.string.key_sounds_summary
                },
            )
        }.also { it() }
    }

    /** A tile for each sound with the shape of its knock; [choose] is told of a tap on the chosen one too. */
    private fun soundTiles(choose: (SoundSet) -> Unit) {
        val into = findViewById<LinearLayout>(R.id.sound_tiles)
        val tiles = SoundSet.entries.associateWith { set ->
            (layoutInflater.inflate(R.layout.tile_sound, into, false) as RadioButton).apply {
                val (name, shape) = look(set)
                setText(name)
                if (set == SoundSet.PHONE) contentDescription = getString(R.string.sound_phone)
                setCompoundDrawablesRelativeWithIntrinsicBounds(0, shape, 0, 0)
                isChecked = set == prefs.keySound
            }
        }
        for ((set, tile) in tiles) {
            tile.setOnClickListener {
                for ((other, t) in tiles) t.isChecked = other == set
                choose(set)
            }
        }
        val width = resources.configuration.screenWidthDp - 2 * (CARD_MARGIN_DP + TILES_PAD_DP)
        layTiles(this, into, tiles.values.toList(), width, listOf(tiles.size, 4, 3, 2))
    }

    private fun look(set: SoundSet): Pair<Int, Int> = when (set) {
        SoundSet.PHONE -> R.string.sound_phone_short to R.drawable.ic_sound_phone
        SoundSet.FULL -> R.string.sound_full to R.drawable.ic_sound_dam
        SoundSet.CRISP -> R.string.sound_crisp to R.drawable.ic_sound_danh
        SoundSet.SOFT -> R.string.sound_soft to R.drawable.ic_sound_dem
        SoundSet.CREAM -> R.string.sound_cream to R.drawable.ic_sound_cream
        SoundSet.HOLY_PANDA -> R.string.sound_holy_panda to R.drawable.ic_sound_holypanda
        SoundSet.ALPACA -> R.string.sound_alpaca to R.drawable.ic_sound_alpaca
        SoundSet.TOPRE -> R.string.sound_topre to R.drawable.ic_sound_topre
    }

    private fun quiet() {
        sample.removeCallbacksAndMessages(SAMPLE)
        sounds.close()
    }

    /** A few keys as a hand would type them. */
    private fun playSample() {
        val keys = Layouts.LETTERS.rows.flatMap { it.keys }
        val typed = "ngosen".map { c -> keys.first { it.text == "$c" } } + keys.first { it.kind == KeyKind.SPACE }
        typed.forEachIndexed { i, key ->
            val at = SystemClock.uptimeMillis() + SAMPLE_DELAY_MS + i * SAMPLE_GAP_MS
            sample.postAtTime({ sounds.down(key, Layouts.LETTERS) }, SAMPLE, at)
        }
    }

    private companion object {
        // As in the layout: the card from the edge of the page, the tiles from the card's.
        const val CARD_MARGIN_DP = 16
        const val TILES_PAD_DP = 12
        val SAMPLE = Any()
        const val VOLUME_STEP = 5
        const val SAMPLE_DELAY_MS = 250L
        const val SAMPLE_GAP_MS = 150L
    }
}
