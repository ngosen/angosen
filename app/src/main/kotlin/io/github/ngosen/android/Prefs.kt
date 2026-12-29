package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import io.github.ngosen.keyboard.EmojiSize
import io.github.ngosen.keyboard.HoldTime
import io.github.ngosen.keyboard.KeyColours
import io.github.ngosen.keyboard.ClipKeep
import io.github.ngosen.keyboard.Fixing
import io.github.ngosen.keyboard.KeyFont
import io.github.ngosen.keyboard.KeyHeight
import io.github.ngosen.keyboard.KeyTint
import io.github.ngosen.keyboard.OwnTheme
import io.github.ngosen.keyboard.PhotoFit
import io.github.ngosen.keyboard.KeyVoice
import io.github.ngosen.keyboard.SettingKey
import io.github.ngosen.keyboard.SettingKey.Goes
import io.github.ngosen.keyboard.SettingKey.Kind
import io.github.ngosen.keyboard.SidewaysWidth
import io.github.ngosen.keyboard.FloatFit
import io.github.ngosen.keyboard.KeyboardFit
import io.github.ngosen.keyboard.LabelSize
import io.github.ngosen.keyboard.Method
import io.github.ngosen.keyboard.ToolGrid
import io.github.ngosen.keyboard.Toolbar
import io.github.ngosen.keyboard.SoundSet
import io.github.ngosen.keyboard.Vibration

/** The keyboard's settings. Read by the input method each time a field opens. */
internal class Prefs(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        keepOldDefaults()
        keepOneHeight()
        keepOnlyPhoto()
        keepSoundLevel()
    }

    /** The slider once reached far louder with our own sounds: what it was set to keeps its loudness. */
    private fun keepSoundLevel() {
        if (!prefs.contains(KEY_SOUND_VOLUME)) return
        val level = KeyVoice.levelFrom(prefs.getInt(KEY_SOUND_VOLUME, 60), keySound)
        prefs.edit().putInt(KEY_SOUND_LEVEL, level).remove(KEY_SOUND_VOLUME).apply()
    }

    /** One height once served both ways of holding the phone: sideways starts from it, then goes its own way. */
    private fun keepOneHeight() {
        if (prefs.contains(HEIGHTS_APART)) return
        val edit = prefs.edit().putBoolean(HEIGHTS_APART, true)
        val old = prefs.getString(KEY_HEIGHT, null)
        if (old != null && !prefs.contains(KEY_HEIGHT_LANDSCAPE)) edit.putString(KEY_HEIGHT_LANDSCAPE, old)
        edit.apply()
    }

    /** Test builds kept a single photo in settings of its own: it becomes the first theme. */
    private fun keepOnlyPhoto() {
        val photo = prefs.getInt("photo_version", 0)
        if (photo == 0) return
        val first = OwnTheme(
            photo, prefs.getFloat("photo_x", 0.5f), prefs.getFloat("photo_y", 0.5f),
            percent = prefs.getInt("photo_percent", PhotoFit.DEFAULT_PERCENT), tint = flatTint(), colours = keyColours,
        )
        prefs.edit().putString(THEMES, OwnTheme.encode(themes + first))
            .putInt(THEME, if (prefs.getBoolean("photo_on", false)) photo else 0).remove("photo_version").apply()
    }

    /**
     * A phone that used a version with other defaults keeps what it had: once for each change of
     * defaults, on the first run after it. A new install, a new profile or cleared storage takes the new defaults. Use
     * shows as settings or files already saved: install times cannot tell a new profile from an
     * update on every Android version.
     */
    private fun keepOldDefaults() {
        if (prefs.contains(DEFAULTS_SEEN) && prefs.contains(TYPING_DEFAULTS_SEEN)) return
        val used = prefs.all.isNotEmpty() || context.filesDir.list()?.isNotEmpty() == true ||
            context.noBackupFilesDir.list()?.isNotEmpty() == true
        val edit = prefs.edit().putBoolean(DEFAULTS_SEEN, true).putBoolean(TYPING_DEFAULTS_SEEN, true)
        // Marks were added, and two Spaces typed a period, by default before.
        if (used && !prefs.contains(TYPING_DEFAULTS_SEEN)) {
            if (!prefs.contains(ADDS_MARKS)) edit.putBoolean(ADDS_MARKS, true)
            if (!prefs.contains(DOUBLE_SPACE)) edit.putBoolean(DOUBLE_SPACE, true)
        }
        // Keys were low by default before.
        if (used && !prefs.contains(DEFAULTS_SEEN) && !prefs.contains(KEY_HEIGHT)) edit.putString(KEY_HEIGHT, KeyHeight.LOW.id)
        edit.apply()
    }

    var method: Method
        get() = Method.fromId(prefs.getString(METHOD, null))
        set(value) {
            val before = method
            if (value == before) return
            prefs.edit().putString(METHOD, value.id).putString(METHOD_BEFORE, before.id).apply()
        }

    /** What the keyboard's own button switches to: the method used before this one. */
    val otherMethod: Method
        get() {
            val now = method
            val before = prefs.getString(METHOD_BEFORE, null)?.let(Method::fromId)
            return before?.takeIf { it != now } ?: if (now == Method.TELEX) Method.VNI else Method.TELEX
        }

    /** How much of BiAn is on, 1 to 3; each level has the ones before it. */
    var bianLevel: Int
        get() = prefs.getInt(BIAN_LEVEL, 1).coerceIn(1, 3)
        set(value) = prefs.edit().putInt(BIAN_LEVEL, value).apply()

    /**
     * Whether ô and ơ are on k and g in BiAn rather than on l and p, at the screen's side. On, unlike
     * on a computer: here the keys show what they type.
     */
    var bianShortReach: Boolean
        get() = prefs.getBoolean(BIAN_SHORT_REACH, true)
        set(value) = prefs.edit().putBoolean(BIAN_SHORT_REACH, value).apply()

    /** Whether BiAn writes lý and mỹ for the keys of lí and mĩ. */
    var bianWritesY: Boolean
        get() = prefs.getBoolean(BIAN_Y, false)
        set(value) = prefs.edit().putBoolean(BIAN_Y, value).apply()

    /** Whether the keys show what they mean in BiAn. */
    var bianLabels: Boolean
        get() = prefs.getBoolean(BIAN_LABELS, true)
        set(value) = prefs.edit().putBoolean(BIAN_LABELS, value).apply()

    /** How tall the keys are, kept apart for upright and sideways: the hands hold it otherwise. */
    fun keyHeight(landscape: Boolean): KeyHeight = KeyHeight.fromId(prefs.getString(heightKey(landscape), null))

    fun setKeyHeight(landscape: Boolean, value: KeyHeight) =
        prefs.edit().putString(heightKey(landscape), value.id).apply()

    private fun heightKey(landscape: Boolean) = if (landscape) KEY_HEIGHT_LANDSCAPE else KEY_HEIGHT

    /** The font on the keys. */
    var keyFont: KeyFont
        get() = KeyFont.fromId(prefs.getString(KEY_FONT, null))
        set(value) = prefs.edit().putString(KEY_FONT, value.id).apply()

    /** The V key wears the app icon's lotus shoots, not a plain letter. */
    var lotusV: Boolean
        get() = prefs.getBoolean(LOTUS_V, true)
        set(value) = prefs.edit().putBoolean(LOTUS_V, value).apply()

    /** How large the emoji panel's emoji are. */
    var emojiSize: EmojiSize
        get() = EmojiSize.fromId(prefs.getString(EMOJI_SIZE, null))
        set(value) = prefs.edit().putString(EMOJI_SIZE, value.id).apply()

    /** How wide the keys spread sideways, a [tablet]'s apart: its default is the whole width. */
    fun sidewaysWidth(tablet: Boolean): SidewaysWidth =
        SidewaysWidth.fromId(prefs.getString(if (tablet) TABLET_WIDTH else SIDEWAYS_WIDTH, null), tablet)

    fun setSidewaysWidth(tablet: Boolean, value: SidewaysWidth) =
        prefs.edit().putString(if (tablet) TABLET_WIDTH else SIDEWAYS_WIDTH, value.id).apply()

    /** Lift of the keyboard in dp, kept apart for upright and sideways. */
    fun raiseDp(landscape: Boolean): Int =
        prefs.getInt(raiseKey(landscape), KeyboardFit.defaultRaiseDp(landscape)).coerceIn(0, KeyboardFit.MAX_RAISE_DP)

    fun setRaiseDp(landscape: Boolean, dp: Int) = prefs.edit().putInt(raiseKey(landscape), dp).apply()

    private fun raiseKey(landscape: Boolean) = if (landscape) RAISE_LANDSCAPE else RAISE_PORTRAIT

    /**
     * Calls [onChange] after any setting changes, including from the keyboard's own bar. The
     * caller keeps the returned listener: SharedPreferences holds it only weakly.
     */
    fun listen(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onChange() }
            .also { prefs.registerOnSharedPreferenceChangeListener(it) }

    fun unlisten(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    /** Digits on top of the Telex letters, as VNI always has; off keeps them on a long press. */
    var digitRow: Boolean
        get() = prefs.getBoolean(DIGIT_ROW, false)
        set(value) = prefs.edit().putBoolean(DIGIT_ROW, value).apply()

    var vibrate: Boolean
        get() = prefs.getBoolean(VIBRATE, true)
        set(value) = prefs.edit().putBoolean(VIBRATE, value).apply()

    /** How hard a key vibrates: [Vibration.SYSTEM], the phone's own touch feedback, by default. */
    var vibrateLevel: Int
        get() = prefs.getInt(VIBRATE_LEVEL, Vibration.SYSTEM).coerceIn(Vibration.SYSTEM, Vibration.STRONGEST)
        set(value) = prefs.edit().putInt(VIBRATE_LEVEL, value.coerceIn(Vibration.SYSTEM, Vibration.STRONGEST)).apply()

    /** Whether keys sound; off until the user asks for it. */
    var keySounds: Boolean
        get() = prefs.getBoolean(KEY_SOUNDS, false)
        set(value) = prefs.edit().putBoolean(KEY_SOUNDS, value).apply()

    var keySound: SoundSet
        get() = SoundSet.named(prefs.getString(KEY_SOUND, null))
        set(value) = prefs.edit().putString(KEY_SOUND, value.name).apply()

    /** In percent, 5 to 100. */
    var keySoundVolume: Int
        get() = prefs.getInt(KEY_SOUND_LEVEL, 50).coerceIn(5, 100)
        set(value) = prefs.edit().putInt(KEY_SOUND_LEVEL, value.coerceIn(5, 100)).apply()

    /** Whether our sounds follow the media volume, heard on silent too; off, as others may be near. */
    var keySoundsWhenSilent: Boolean
        get() = prefs.getBoolean(KEY_SOUNDS_WHEN_SILENT, false)
        set(value) = prefs.edit().putBoolean(KEY_SOUNDS_WHEN_SILENT, value).apply()

    /**
     * How many times a word Đoán dấu changed must be taken back before it stays as typed: 1 to
     * 3, 2 by default as on Linux.
     */
    var keptAfter: Int
        get() = prefs.getInt(KEPT_AFTER, 2).coerceIn(1, 3)
        set(value) = prefs.edit().putInt(KEPT_AFTER, value.coerceIn(1, 3)).apply()

    /** Đoán dấu adds marks at Space to words typed without them; off until the user asks for it. */
    var addsMarks: Boolean
        get() = prefs.getBoolean(ADDS_MARKS, TypingSetup.ADDS_MARKS)
        set(value) = prefs.edit().putBoolean(ADDS_MARKS, value).apply()

    /** Đoán dấu fixes mistyped syllables at Space, as boldly as [fixing]; on unless turned off. */
    var fixTypos: Boolean
        get() = prefs.getBoolean(FIX_TYPOS, TypingSetup.FIX_TYPOS)
        set(value) = prefs.edit().putBoolean(FIX_TYPOS, value).apply()

    /** Words with hỏi and ngã mixed up (`chổ`) are fixed as they end; on unless turned off. */
    var fixMisspellings: Boolean
        get() = prefs.getBoolean(FIX_MISSPELLINGS, TypingSetup.FIX_MISSPELLINGS)
        set(value) = prefs.edit().putBoolean(FIX_MISSPELLINGS, value).apply()

    /** Keys that spell an English word and a syllable (`is` and í) give the English word first; off until asked for. */
    var prefersEnglish: Boolean
        get() = prefs.getBoolean(PREFERS_ENGLISH, false)
        set(value) = prefs.edit().putBoolean(PREFERS_ENGLISH, value).apply()

    var fixing: Fixing
        get() = Fixing.fromId(prefs.getString(FIXING, null))
        set(value) = prefs.edit().putString(FIXING, value.id).apply()

    /** Space and punctuation expand chat abbreviations (`đc` to `được`); on unless turned off. */
    var chatShorthand: Boolean
        get() = prefs.getBoolean(CHAT_SHORTHAND, TypingSetup.CHAT_SHORTHAND)
        set(value) = prefs.edit().putBoolean(CHAT_SHORTHAND, value).apply()

    /** Light or dark keys whatever the phone shows; a theme of the user's own keeps its choice to itself. */
    var keyColours: KeyColours
        get() = theme?.colours ?: keyTint.only ?: plainColours
        set(value) =
            if (theme != null) editTheme { it.copy(colours = value) } else prefs.edit().putString(KEY_COLOURS, value.id).apply()

    /** Light or dark for the plain colours, whatever theme is worn now. */
    val plainColours: KeyColours get() = KeyColours.fromId(prefs.getString(KEY_COLOURS, null))

    /** The keys' colours, or over a photo those of their marks. */
    val keyTint: KeyTint get() = theme?.tint ?: KeyTint.fromId(prefs.getString(KEY_TINT, null))

    /** Over a photo the keys are flat, whatever they were before. */
    private fun flatTint() = keyTint.takeUnless { it.glazed } ?: KeyTint.JADE

    /** Wears the plain colour or ready-made look [tint] instead of a theme of the user's own. */
    fun wear(tint: KeyTint) {
        prefs.edit().putString(KEY_TINT, tint.id).apply()
        wear(0)
    }

    /** The looks the user made, oldest first. */
    val themes: List<OwnTheme> get() = OwnTheme.decode(prefs.getString(THEMES, null))

    /** The one the keyboard wears; null when it wears a plain colour. */
    val theme: OwnTheme? get() = prefs.getInt(THEME, 0).let { photo -> themes.find { it.photo == photo } }

    /** The photo behind the keys; null when they lie on their plain colour. */
    val photo: PhotoLook? get() = theme?.let { PhotoLook(it.photo, it.x, it.y, it.zoom, it.percent) }

    /** Changes the theme worn now; it keeps its photo's number. */
    fun editTheme(change: (OwnTheme) -> OwnTheme) {
        val now = theme ?: return
        prefs.edit().putString(THEMES, OwnTheme.encode(themes.map { if (it == now) change(it) else it })).apply()
    }

    /** Wears the theme of [photo], or with 0 a plain colour; a photo still being copied no longer comes in. */
    fun wear(photo: Int) {
        val now = theme?.photo ?: 0
        val edit = prefs.edit().putInt(THEME, photo)
        if (photo != now) edit.putInt(THEME_BEFORE, now)
        edit.apply()
        nextPhoto()
    }

    /** The number for a photo about to be copied in: never one used before, so nothing takes it for an old one. */
    fun nextPhoto(): Int = (prefs.getInt(PHOTO_LAST, 0) + 1).also { prefs.edit().putInt(PHOTO_LAST, it).apply() }

    /**
     * Wears the photo copied in as [photo], in the theme whose photo is [instead] or, with 0, in a new
     * one that starts with the keys as they look; false when the user has chosen something else since.
     */
    fun newPhoto(photo: Int, instead: Int): Boolean {
        if (prefs.getInt(PHOTO_LAST, 0) != photo) return false
        val all = when {
            instead > 0 && themes.none { it.photo == instead } -> return false
            instead > 0 -> themes.map { if (it.photo == instead) it.copy(photo = photo, x = 0.5f, y = 0.5f, zoom = 1f) else it }
            themes.size >= OwnTheme.MOST -> return false
            else -> themes + OwnTheme(photo, tint = flatTint(), colours = keyColours)
        }
        val now = theme?.photo ?: 0
        val edit = prefs.edit().putString(THEMES, OwnTheme.encode(all)).putInt(THEME, photo)
        if (now != instead || instead == 0) edit.putInt(THEME_BEFORE, now)
        edit.apply()
        return true
    }

    /** The first of [count] numbers for photos about to be copied in together. */
    fun nextPhotos(count: Int): Int {
        val first = prefs.getInt(PHOTO_LAST, 0) + 1
        prefs.edit().putInt(PHOTO_LAST, first + count - 1).apply()
        return first
    }

    /** Keeps the themes [new], whose photos were copied in up to number [last]; false as in [newPhoto]. */
    fun addThemes(new: List<OwnTheme>, last: Int): Boolean {
        if (prefs.getInt(PHOTO_LAST, 0) != last || themes.size + new.size > OwnTheme.MOST) return false
        prefs.edit().putString(THEMES, OwnTheme.encode(themes + new)).apply()
        return true
    }

    /** Whether deleting the theme worn now brings back another one, not the plain colour. */
    val hasThemeBefore: Boolean get() = themeBefore() != 0

    private fun themeBefore(): Int {
        val before = prefs.getInt(THEME_BEFORE, 0)
        return if (themes.any { it.photo == before && it != theme }) before else 0
    }

    /** Forgets the theme worn now and goes back to the one worn before it, or to the plain colour. */
    fun dropTheme() {
        val now = theme ?: return
        prefs.edit().putString(THEMES, OwnTheme.encode(themes - now)).putInt(THEME, themeBefore()).remove(THEME_BEFORE).apply()
        nextPhoto()
    }

    var holdMs: Int
        get() = HoldTime.clamp(prefs.getInt(HOLD_MS, HoldTime.DEFAULT_MS))
        set(value) = prefs.edit().putInt(HOLD_MS, HoldTime.clamp(value)).apply()

    /** Whether a held letter gives the digit or symbol in its corner. */
    var holdSymbols: Boolean
        get() = prefs.getBoolean(HOLD_SYMBOLS, true)
        set(value) = prefs.edit().putBoolean(HOLD_SYMBOLS, value).apply()

    /** Whether the strip offers words while typing. */
    var suggestWords: Boolean
        get() = prefs.getBoolean(SUGGEST_WORDS, true)
        set(value) = prefs.edit().putBoolean(SUGGEST_WORDS, value).apply()

    /** Capitals at the start of sentences, where the field asks for them. */
    var autoCaps: Boolean
        get() = prefs.getBoolean(AUTO_CAPS, true)
        set(value) = prefs.edit().putBoolean(AUTO_CAPS, value).apply()

    /** Two taps on the space bar after a word type ". "; off until the user asks for it. */
    var doubleSpacePeriod: Boolean
        get() = prefs.getBoolean(DOUBLE_SPACE, TypingSetup.DOUBLE_SPACE_PERIOD)
        set(value) = prefs.edit().putBoolean(DOUBLE_SPACE, value).apply()

    /** Translucent keys over a blur of the app; solid where the phone cannot blur. */
    /** The buttons chosen for the bar above the keys, in order, between the two always there. */
    var toolbar: List<Toolbar.Tool>
        get() = Toolbar.decode(prefs.getString(TOOLBAR, null))
        set(value) = prefs.edit().putString(TOOLBAR, Toolbar.encode(value)).apply()

    /** The tools in the grid on the keyboard, in order, and those hidden from it. */
    var toolGrid: ToolGrid
        get() = ToolGrid.decode(prefs.getString(TOOL_GRID, null))
        set(value) = prefs.edit().putString(TOOL_GRID, value.encode()).apply()

    var glass: Boolean
        get() = prefs.getBoolean(GLASS, true)
        set(value) = prefs.edit().putBoolean(GLASS, value).apply()

    /** How dense the translucent background is, 0 to 100; null for the design's own, which differs in light and dark. */
    var glassPercent: Int?
        get() = prefs.getInt(GLASS_PERCENT, -1).takeIf { it in 0..100 }
        set(value) = prefs.edit().apply { if (value == null) remove(GLASS_PERCENT) else putInt(GLASS_PERCENT, value) }.apply()

    /** The enlarged letter shown above a pressed key. */
    var keyPreview: Boolean
        get() = prefs.getBoolean(KEY_PREVIEW, true)
        set(value) = prefs.edit().putBoolean(KEY_PREVIEW, value).apply()

    /**
     * Đoán dấu learns the words typed, to suggest them; on unless turned off. Off, it learns
     * nothing new but still suggests what it learned.
     */
    var learnWords: Boolean
        get() = prefs.getBoolean(LEARN_WORDS, true)
        set(value) = prefs.edit().putBoolean(LEARN_WORDS, value).apply()

    /** Whether copied pictures are kept too, in files; null until the user has said. */
    var clipPictures: Boolean?
        get() = if (prefs.contains(CLIP_PICTURES)) prefs.getBoolean(CLIP_PICTURES, false) else null
        set(value) = prefs.edit().apply { if (value == null) remove(CLIP_PICTURES) else putBoolean(CLIP_PICTURES, value) }.apply()

    /** The clipboard history: copies kept in memory for [clipKeep], offered for pasting. */
    var clipHistory: Boolean
        get() = prefs.getBoolean(CLIP_HISTORY, true)
        set(value) = prefs.edit().putBoolean(CLIP_HISTORY, value).apply()

    var clipKeep: ClipKeep
        get() = ClipKeep.fromId(prefs.getString(CLIP_KEEP, null))
        set(value) = prefs.edit().putString(CLIP_KEEP, value.id).apply()

    /** An emoji offered in the word strip for the word typed; on unless turned off. */
    var emojiSuggest: Boolean
        get() = prefs.getBoolean(EMOJI_SUGGEST, true)
        set(value) = prefs.edit().putBoolean(EMOJI_SUGGEST, value).apply()

    /**
     * Whether the microphone button dictates over the keys, rather than going to Google's voice
     * keyboard. Unless chosen, it does where the phone can.
     */
    var voiceInside: Boolean
        get() = if (prefs.contains(VOICE_INSIDE)) prefs.getBoolean(VOICE_INSIDE, false) else Dictation.available(context)
        set(value) = prefs.edit().putBoolean(VOICE_INSIDE, value).apply()

    /** Plain typing, switched by a swipe on the space bar; kept until switched back. */
    var english: Boolean
        get() = prefs.getBoolean(ENGLISH, false)
        set(value) = prefs.edit().putBoolean(ENGLISH, value).apply()

    /** The side the keys keep to for typing with one hand, upright on a phone. */
    var oneHand: KeyboardFit.Hand
        get() = KeyboardFit.Hand.fromId(prefs.getString(ONE_HAND, null))
        set(value) {
            // The side left behind is the one to come back to, even if it was set before this was kept.
            val side = if (value != KeyboardFit.Hand.BOTH) value else oneHand
            val edit = prefs.edit().putString(ONE_HAND, value.id)
            if (side != KeyboardFit.Hand.BOTH) edit.putString(ONE_HAND_SIDE, side.id)
            edit.apply()
        }

    /** The side one hand last kept the keys to, for the toolbar button to go back to; right at first. */
    val oneHandSide: KeyboardFit.Hand
        get() = KeyboardFit.Hand.fromId(prefs.getString(ONE_HAND_SIDE, null))
            .takeIf { it != KeyboardFit.Hand.BOTH } ?: KeyboardFit.Hand.RIGHT

    /** Whether the keyboard floats as a small board, whichever way the phone is held. */
    var floating: Boolean
        get() = prefs.getBoolean(FLOATING, false)
        set(value) = prefs.edit().putBoolean(FLOATING, value).apply()

    /**
     * Whether the keys stand in two halves where they fit: at first on a [wide] screen only
     * ([KeyboardFit.splitAtFirst]), and not on a [tablet] held sideways. A phone's choice is kept
     * apart, as a foldable is both, and so is that tablet's.
     */
    fun split(wide: Boolean, tablet: Boolean = false): Boolean =
        prefs.getBoolean(splitKey(wide, tablet), wide && !tablet)

    fun setSplit(wide: Boolean, tablet: Boolean, value: Boolean) =
        prefs.edit().putBoolean(splitKey(wide, tablet), value).apply()

    private fun splitKey(wide: Boolean, tablet: Boolean) = if (tablet) SPLIT_TABLET else if (wide) SPLIT else SPLIT_PHONE

    /** Where the floating board stands, kept apart for each way the phone is held. */
    fun floatSpot(landscape: Boolean): FloatFit.Spot =
        FloatFit.Spot.decode(prefs.getString(FLOAT_SPOT[if (landscape) 1 else 0], null), landscape)

    fun setFloatSpot(landscape: Boolean, spot: FloatFit.Spot) =
        prefs.edit().putString(FLOAT_SPOT[if (landscape) 1 else 0], spot.encode()).apply()

    /** The letters' size on the keys, in percent of the standard size. */
    var labelPercent: Int
        get() = LabelSize.clamp(prefs.getInt(LABEL_PERCENT, LabelSize.DEFAULT_PERCENT))
        set(value) = prefs.edit().putInt(LABEL_PERCENT, LabelSize.clamp(value)).apply()

    /** A finger drawn over the letters writes a word, off at first; the floating board always takes it. */
    var swipeTyping: Boolean
        get() = prefs.getBoolean(SWIPE_TYPING, false)
        set(value) = prefs.edit().putBoolean(SWIPE_TYPING, value).apply()

    /** Two fingers pinch the keyboard into a floating board, and spread it back or into halves. */
    var pinches: Boolean
        get() = prefs.getBoolean(PINCHES, true)
        set(value) = prefs.edit().putBoolean(PINCHES, value).apply()

    /** The practice screen keeps the strokes swiped there; off until the user turns it on. */
    var swipeSaving: Boolean
        get() = prefs.getBoolean(SWIPE_SAVING, false)
        set(value) = prefs.edit().putBoolean(SWIPE_SAVING, value).apply()

    /** The practice screen's sentence, to go on from where the user left. */
    var swipeSentence: Int
        get() = prefs.getInt(SWIPE_SENTENCE, 0)
        set(value) = prefs.edit().putInt(SWIPE_SENTENCE, value).apply()

    /** Whether the appearance page shows its keyboard when held upright. */
    var previewShown: Boolean
        get() = prefs.getBoolean(PREVIEW_SHOWN, true)
        set(value) = prefs.edit().putBoolean(PREVIEW_SHOWN, value).apply()

    /** When a backup file was last saved, as an ISO date and time; null before the first. */
    var backupSaved: String?
        get() = prefs.getString(BACKUP_SAVED, null)
        set(value) = prefs.edit().putString(BACKUP_SAVED, value).apply()

    /**
     * What each setting a backup carries is now, chosen by the user or not: another version may
     * start with other choices. Null where the design chooses.
     */
    fun forBackup(): Map<String, Any?> = mapOf(
        METHOD to method.id,
        BIAN_LEVEL to bianLevel,
        BIAN_SHORT_REACH to bianShortReach,
        BIAN_Y to bianWritesY,
        BIAN_LABELS to bianLabels,
        ADDS_MARKS to addsMarks,
        FIX_TYPOS to fixTypos,
        FIXING to fixing.id,
        FIX_MISSPELLINGS to fixMisspellings,
        PREFERS_ENGLISH to prefersEnglish,
        CHAT_SHORTHAND to chatShorthand,
        KEPT_AFTER to keptAfter,
        SUGGEST_WORDS to suggestWords,
        EMOJI_SUGGEST to emojiSuggest,
        LEARN_WORDS to learnWords,
        SWIPE_TYPING to swipeTyping,
        PINCHES to pinches,
        AUTO_CAPS to autoCaps,
        DOUBLE_SPACE to doubleSpacePeriod,
        HOLD_SYMBOLS to holdSymbols,
        HOLD_MS to holdMs,
        KEY_HEIGHT to keyHeight(landscape = false).id,
        KEY_HEIGHT_LANDSCAPE to keyHeight(landscape = true).id,
        KEY_FONT to keyFont.id,
        LOTUS_V to lotusV,
        LABEL_PERCENT to labelPercent,
        EMOJI_SIZE to emojiSize.id,
        // The plain look, also while a theme of the user's own is worn over it.
        KEY_COLOURS to plainColours.id,
        KEY_TINT to KeyTint.fromId(prefs.getString(KEY_TINT, null)).id,
        GLASS to glass,
        GLASS_PERCENT to glassPercent,
        TOOLBAR to Toolbar.encode(toolbar),
        TOOL_GRID to toolGrid.encode(),
        DIGIT_ROW to digitRow,
        KEY_PREVIEW to keyPreview,
        VIBRATE to vibrate,
        VIBRATE_LEVEL to vibrateLevel,
        KEY_SOUNDS to keySounds,
        KEY_SOUND to keySound.name,
        KEY_SOUND_LEVEL to keySoundVolume,
        KEY_SOUNDS_WHEN_SILENT to keySoundsWhenSilent,
        RAISE_PORTRAIT to raiseDp(landscape = false),
        RAISE_LANDSCAPE to raiseDp(landscape = true),
        SIDEWAYS_WIDTH to sidewaysWidth(tablet = false).id,
        TABLET_WIDTH to sidewaysWidth(tablet = true).id,
        SPLIT to split(wide = true),
        SPLIT_PHONE to split(wide = false),
        SPLIT_TABLET to split(wide = true, tablet = true),
        ONE_HAND to oneHand.id,
        ONE_HAND_SIDE to oneHandSide.id,
    )

    /**
     * Takes [settings] from a backup in place of the ones here, all or none; false when they could
     * not be written. Those that fit only the phone they come from go in when [sameModel]. [wear] is
     * the photo of the theme to wear, 0 for the plain look they hold, null to leave that alone.
     */
    @SuppressLint("ApplySharedPref")
    fun restore(settings: Map<String, Any?>, sameModel: Boolean, wear: Int?): Boolean {
        val edit = prefs.edit()
        val now = theme?.photo ?: 0
        if (wear != null && wear != now) edit.putInt(THEME, wear).putInt(THEME_BEFORE, now)
        for (key in KEYS) {
            if (key.name !in settings || key.goes == Goes.NOWHERE || key.goes == Goes.SAME_MODEL && !sameModel) continue
            when (val value = settings[key.name]) {
                null -> edit.remove(key.name)
                is Boolean -> edit.putBoolean(key.name, value)
                is Int -> edit.putInt(key.name, value)
                is Float -> edit.putFloat(key.name, value)
                is String -> edit.putString(key.name, value)
            }
        }
        // A file from before the two heights went apart holds the one for both.
        if (KEY_HEIGHT in settings && KEY_HEIGHT_LANDSCAPE !in settings) {
            edit.putString(KEY_HEIGHT_LANDSCAPE, settings[KEY_HEIGHT] as String?)
        }
        // They hold the choices of the phone they come from: nothing older is left to keep.
        return edit.putBoolean(DEFAULTS_SEEN, true).putBoolean(TYPING_DEFAULTS_SEEN, true).commit()
    }

    companion object {
        /** On a phone never used before: says so before [keepOldDefaults] looks for traces of use. */
        @SuppressLint("ApplySharedPref")
        fun takeNewDefaults(context: Context) {
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
                .putBoolean(DEFAULTS_SEEN, true).putBoolean(TYPING_DEFAULTS_SEEN, true).commit()
        }

        const val SWIPE_SAVING = "swipe_saving"
        const val PREVIEW_SHOWN = "preview_shown"
        const val SWIPE_TYPING = "swipe_typing"
        const val PINCHES = "pinches"
        const val SWIPE_SENTENCE = "swipe_sentence"
        const val LABEL_PERCENT = "label_percent"
        const val FLOATING = "floating"
        const val SPLIT = "split"
        const val SPLIT_PHONE = "split_phone"
        const val SPLIT_TABLET = "split_tablet"
        val FLOAT_SPOT = listOf("float_spot", "float_spot_sideways")
        const val ONE_HAND = "one_hand"
        const val ONE_HAND_SIDE = "one_hand_side"
        const val ENGLISH = "english"
        const val VOICE_INSIDE = "voice_inside"
        const val CLIP_HISTORY = "clip_history"
        const val CLIP_PICTURES = "clip_pictures"
        const val CLIP_KEEP = "clip_keep"
        const val KEY_TINT = "key_tint"
        const val THEMES = "own_themes"
        const val THEME = "own_theme"
        const val THEME_BEFORE = "own_theme_before"
        const val PHOTO_LAST = "photo_last"
        const val HOLD_SYMBOLS = "hold_symbols"
        const val SUGGEST_WORDS = "suggest_words"
        const val EMOJI_SUGGEST = "emoji_suggest"
        const val EMOJI_SIZE = "emoji_size"
        const val LEARN_WORDS = "learn_words"
        const val METHOD = "method"
        const val METHOD_BEFORE = "method_before"
        const val BIAN_LEVEL = "bian_level"
        const val BIAN_SHORT_REACH = "bian_short_reach"
        const val BIAN_Y = "bian_y"
        const val BIAN_LABELS = "bian_labels"
        const val TOOLBAR = "toolbar"
        const val TOOL_GRID = "tool_grid"
        const val VIBRATE = "vibrate"
        const val VIBRATE_LEVEL = "vibrate_level"
        const val KEY_SOUNDS = "key_sounds"
        const val KEY_SOUND = "key_sound"
        const val KEY_SOUND_VOLUME = "key_sound_volume"
        const val KEY_SOUND_LEVEL = "key_sound_level"
        const val KEY_SOUNDS_WHEN_SILENT = "key_sounds_when_silent"
        const val DIGIT_ROW = "digit_row"
        const val KEY_PREVIEW = "key_preview"
        const val GLASS = "glass"
        const val GLASS_PERCENT = "glass_percent"
        const val DOUBLE_SPACE = "double_space_period"
        const val KEPT_AFTER = "kept_after"
        const val ADDS_MARKS = "adds_marks"
        const val TYPING_DEFAULTS_SEEN = "typing_defaults_seen"
        const val FIX_TYPOS = "fix_typos"
        const val FIXING = "fixing"
        const val FIX_MISSPELLINGS = "fix_misspellings"
        const val PREFERS_ENGLISH = "prefers_english"
        const val CHAT_SHORTHAND = "chat_shorthand"
        const val KEY_HEIGHT = "key_height"
        const val KEY_HEIGHT_LANDSCAPE = "key_height_landscape"

        /** Set once the one height kept before was given to both ways of holding the phone. */
        const val HEIGHTS_APART = "key_heights_apart"
        const val KEY_FONT = "key_font"
        const val LOTUS_V = "lotus_v"
        const val SIDEWAYS_WIDTH = "sideways_width"
        const val TABLET_WIDTH = "tablet_width"
        const val KEY_COLOURS = "key_colours"
        const val HOLD_MS = "hold_ms"
        const val AUTO_CAPS = "auto_caps"
        const val DEFAULTS_SEEN = "defaults_seen"
        const val RAISE_PORTRAIT = "raise_portrait"
        const val RAISE_LANDSCAPE = "raise_landscape"
        const val BACKUP_SAVED = "backup_saved"

        /** Every setting, and whether a backup carries it; a test fails for one missing here. */
        val KEYS = listOf(
            SettingKey(METHOD, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(ADDS_MARKS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(FIX_TYPOS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(FIXING, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(FIX_MISSPELLINGS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(PREFERS_ENGLISH, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(BIAN_LEVEL, Kind.NUMBER, Goes.ANYWHERE),
            SettingKey(BIAN_SHORT_REACH, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(BIAN_Y, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(BIAN_LABELS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(CHAT_SHORTHAND, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(KEPT_AFTER, Kind.NUMBER, Goes.ANYWHERE),
            SettingKey(SUGGEST_WORDS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(EMOJI_SUGGEST, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(LEARN_WORDS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(SWIPE_TYPING, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(PINCHES, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(AUTO_CAPS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(DOUBLE_SPACE, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(HOLD_SYMBOLS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(HOLD_MS, Kind.NUMBER, Goes.ANYWHERE),
            SettingKey(KEY_HEIGHT, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(KEY_HEIGHT_LANDSCAPE, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(HEIGHTS_APART, Kind.FLAG, Goes.NOWHERE),
            SettingKey(KEY_FONT, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(LOTUS_V, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(LABEL_PERCENT, Kind.NUMBER, Goes.ANYWHERE),
            SettingKey(EMOJI_SIZE, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(KEY_COLOURS, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(KEY_TINT, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(GLASS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(GLASS_PERCENT, Kind.NUMBER, Goes.ANYWHERE),
            SettingKey(TOOLBAR, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(TOOL_GRID, Kind.TEXT, Goes.ANYWHERE),
            SettingKey(DIGIT_ROW, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(KEY_PREVIEW, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(VIBRATE, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(VIBRATE_LEVEL, Kind.NUMBER, Goes.ANYWHERE),
            SettingKey(KEY_SOUNDS, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(KEY_SOUND, Kind.TEXT, Goes.ANYWHERE),
            // Read once, for the level that took its place.
            SettingKey(KEY_SOUND_VOLUME, Kind.NUMBER, Goes.NOWHERE),
            SettingKey(KEY_SOUND_LEVEL, Kind.NUMBER, Goes.ANYWHERE),
            SettingKey(KEY_SOUNDS_WHEN_SILENT, Kind.FLAG, Goes.ANYWHERE),
            SettingKey(RAISE_PORTRAIT, Kind.NUMBER, Goes.SAME_MODEL),
            SettingKey(RAISE_LANDSCAPE, Kind.NUMBER, Goes.SAME_MODEL),
            SettingKey(SIDEWAYS_WIDTH, Kind.TEXT, Goes.SAME_MODEL),
            SettingKey(TABLET_WIDTH, Kind.TEXT, Goes.SAME_MODEL),
            SettingKey(SPLIT, Kind.FLAG, Goes.SAME_MODEL),
            SettingKey(SPLIT_PHONE, Kind.FLAG, Goes.SAME_MODEL),
            SettingKey(SPLIT_TABLET, Kind.FLAG, Goes.SAME_MODEL),
            SettingKey(ONE_HAND, Kind.TEXT, Goes.SAME_MODEL),
            SettingKey(ONE_HAND_SIDE, Kind.TEXT, Goes.SAME_MODEL),
            // Themes need their photos, and a photo's number means nothing on another phone.
            SettingKey(THEMES, Kind.TEXT, Goes.NOWHERE),
            SettingKey(THEME, Kind.NUMBER, Goes.NOWHERE),
            SettingKey(THEME_BEFORE, Kind.NUMBER, Goes.NOWHERE),
            SettingKey(PHOTO_LAST, Kind.NUMBER, Goes.NOWHERE),
            // Turning the history off deletes pins, and keeping pictures is asked once on each phone.
            SettingKey(CLIP_HISTORY, Kind.FLAG, Goes.NOWHERE),
            SettingKey(CLIP_PICTURES, Kind.FLAG, Goes.NOWHERE),
            SettingKey(CLIP_KEEP, Kind.TEXT, Goes.NOWHERE),
            // Depends on the phone's speech service and on a permission given there.
            SettingKey(VOICE_INSIDE, Kind.FLAG, Goes.NOWHERE),
            // How the keyboard stands right now, and what only this phone has seen.
            SettingKey(ENGLISH, Kind.FLAG, Goes.NOWHERE),
            SettingKey(METHOD_BEFORE, Kind.TEXT, Goes.NOWHERE),
            SettingKey(FLOATING, Kind.FLAG, Goes.NOWHERE),
            SettingKey(FLOAT_SPOT[0], Kind.TEXT, Goes.NOWHERE),
            SettingKey(FLOAT_SPOT[1], Kind.TEXT, Goes.NOWHERE),
            SettingKey(SWIPE_SAVING, Kind.FLAG, Goes.NOWHERE),
            SettingKey(SWIPE_SENTENCE, Kind.NUMBER, Goes.NOWHERE),
            SettingKey(PREVIEW_SHOWN, Kind.FLAG, Goes.NOWHERE),
            SettingKey(DEFAULTS_SEEN, Kind.FLAG, Goes.NOWHERE),
            SettingKey(TYPING_DEFAULTS_SEEN, Kind.FLAG, Goes.NOWHERE),
            SettingKey(BACKUP_SAVED, Kind.TEXT, Goes.NOWHERE),
            // Read once from test builds that kept a single photo.
            SettingKey("photo_version", Kind.NUMBER, Goes.NOWHERE),
            SettingKey("photo_x", Kind.FRACTION, Goes.NOWHERE),
            SettingKey("photo_y", Kind.FRACTION, Goes.NOWHERE),
            SettingKey("photo_percent", Kind.NUMBER, Goes.NOWHERE),
            SettingKey("photo_on", Kind.FLAG, Goes.NOWHERE),
        )
    }
}
