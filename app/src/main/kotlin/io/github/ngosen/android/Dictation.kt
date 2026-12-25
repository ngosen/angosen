package io.github.ngosen.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.inputmethod.InputConnection
import io.github.ngosen.keyboard.Spoken

/**
 * Dictation over the keys. This records, Google's speech service on the phone recognizes, and the
 * words come back here and are written into the field, underlined until they are final. Nothing heard
 * is logged, kept or learned. Main thread only.
 */
internal class Dictation(private val context: Context, private val host: Host) {
    enum class State { STARTING, LISTENING, STOPPED, NO_PERMISSION, NO_PACK, DOWNLOADING, KEYBOARD_OFF, FAILED }

    interface Host {
        val connection: InputConnection?
        val inputType: Int

        /** Writes [text] for good, in place of the underlined words. */
        fun commit(text: String)

        /** The bar shows [state], or goes away when null. */
        fun show(state: State?)

        /** How loud the voice is, 0 to 1. */
        fun level(level: Float)

        /** Whether a key is still held, whose character goes where the caret was. */
        fun keyHeld(): Boolean

        /** Whether Google's voice keyboard is turned off, which keeps its service asleep on some phones. */
        fun speechOff(): Boolean

        /** Listening ended by itself after a silence. */
        fun fellSilent()
    }

    var state: State? = null
        private set(value) {
            if (field == value) return
            field = value
            watchCalls(live)
            if (value == null) letSleep()
            host.show(value)
        }

    /** Listening, or about to. */
    val live get() = state == State.STARTING || state == State.LISTENING

    /** Whether underlined words are in the field. */
    val composing get() = saying.isNotEmpty()

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var ear: Ear? = null
    private var mic: Microphone? = null
    private var link: SpeechLink? = null

    // Whether the service answers when called without Android's recognizer in between.
    private var direct = true
    private var heardAt = 0L

    // Whether the service has shown that it has Vietnamese on the phone.
    private var packSeen = false

    // Whether the service has answered anything: one kept asleep by the phone never does.
    private var awake = false

    // What was around the caret when listening began, until words are written there.
    private var anchor: Pair<String, String>? = null

    // The underlined words, and the text before them.
    private var saying = ""
    private var before: CharSequence? = null

    // The words written last, until a key follows them.
    private var tail = ""

    fun start() {
        // A connection from before may belong to a service that has died.
        letSleep()
        hush()
        settle()
        // The phone may have put the service to sleep since.
        awake = false
        // Those words may have been sent or deleted since.
        if (!stillThere()) tail = ""
        if (!mayRecord()) {
            state = State.NO_PERMISSION
            return
        }
        listen()
        heard()
    }

    private fun mayRecord() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Stops listening; the last words may still arrive. */
    fun stop() {
        if (!live) return
        main.removeCallbacks(resume)
        main.removeCallbacks(silence)
        state = State.STOPPED
        if (ear?.ready == true) {
            mic?.end()
            link?.stop() ?: recognizer?.stopListening()
            main.postDelayed(giveUp, LAST_WORDS_MS)
        } else {
            hush()
            settle()
        }
    }

    /** Stops at once, with the words as they stand. */
    fun halt() {
        hush()
        settle()
        if (live) state = State.STOPPED
    }

    /** [halt], and the bar goes away. */
    fun close() {
        hush()
        settle()
        state = null
    }

    /** A key goes down: the words are final as they stand, and listening goes on once the keys rest. */
    fun keyDown() {
        if (ear == null && !live) return
        val goOn = live
        hush()
        settle()
        if (!goOn) return
        state = State.STARTING
        heard()
        main.postDelayed(resume, KEYS_REST_MS)
    }

    /** The field is gone or its text was changed by the app: nothing more is written there. */
    fun leave(keepBar: Boolean = false) {
        hush()
        if (composing) host.connection?.finishComposingText()
        saying = ""
        tail = ""
        state = if (keepBar && state != null) State.STOPPED else null
    }

    /** Whether the caret still follows the words written last. */
    fun stillThere(): Boolean {
        val mine = saying.ifEmpty { tail }
        if (mine.isEmpty()) return anchor == null || anchor == around()
        val ic = host.connection ?: return false
        return ic.getTextBeforeCursor(mine.length, 0)?.toString() == mine && ic.getSelectedText(0).isNullOrEmpty()
    }

    private fun around() = host.connection.let {
        it?.getTextBeforeCursor(LOOKBACK, 0)?.toString().orEmpty() to it?.getSelectedText(0)?.toString().orEmpty()
    }

    /** Whether a letter typed now starts a new word after the spoken ones, and so needs a space. */
    fun spaceDue(): Boolean = tail.isNotEmpty() && Spoken.spaceDue(tail) && stillThere()

    /** A key wrote after the words: they are like any other text now. */
    fun forgetTail() {
        tail = ""
    }

    fun destroy() {
        hush()
        letSleep()
        watchCalls(false)
        recognizer?.destroy()
        recognizer = null
    }

    /** Opens Google's window that downloads the Vietnamese pack. */
    fun download() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        // Asked through the recognizer, the service opens this window itself, from the background,
        // which Android blocks.
        val window = Intent(DOWNLOAD_ACTION).setPackage(SPEECH_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        try {
            context.startActivity(window)
            state = State.DOWNLOADING
            return
        } catch (_: ActivityNotFoundException) {
            // Another version of the service: ask it.
        } catch (_: SecurityException) {
        }
        val r = recognizer() ?: return
        state = State.DOWNLOADING
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            r.triggerModelDownload(request())
            return
        }
        r.triggerModelDownload(request(), context.mainExecutor, object : ModelDownloadListener {
            override fun onProgress(percent: Int) = Unit
            override fun onScheduled() = Unit
            override fun onSuccess() = ended(State.STOPPED)
            override fun onError(error: Int) = ended(State.NO_PACK)

            // The user may have left the bar, or tried again, since.
            private fun ended(to: State) {
                if (state == State.DOWNLOADING) state = to
            }
        })
    }

    private val resume = object : Runnable {
        override fun run() {
            if (!live) return
            if (host.keyHeld()) main.postDelayed(this, KEYS_REST_MS) else listen()
        }
    }

    private val silence = Runnable {
        stop()
        host.fellSilent()
    }

    // The last words never came: those on screen stay.
    private val giveUp = Runnable {
        hush()
        settle()
    }

    // The service may listen well though it cannot tell what it has, as without a network on some phones.
    private val unanswered = Runnable {
        val r = recognizer
        val e = ear
        if (r != null && e != null) record(r, e)
    }

    private val noAnswer = Runnable {
        if (link != null) {
            direct = false
            hush()
            listenAwake()
            heard()
        } else {
            ear?.onError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    private fun heard() {
        heardAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(silence)
        if (live) main.postDelayed(silence, SILENCE_MS)
    }

    // Bound from the visible keyboard, the service may run: a phone that limits apps in the
    // background may stop Android from starting it for the recognizer alone.
    private var wake: ServiceConnection? = null
    private var service: IBinder? = null

    private var waking = false

    private val listenNow = Runnable {
        stopWaking()
        if (live) listenAwake()
    }

    private fun stopWaking() {
        waking = false
        main.removeCallbacks(listenNow)
    }

    private fun listen() {
        val name = service(context)
        if (wake == null && name != null) {
            val c = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    service = binder
                    if (waking) listenNow.run()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    service = null
                    if (link != null) ear?.onError(SpeechRecognizer.ERROR_CLIENT)
                }
            }
            wake = c
            val bound = try {
                context.bindService(
                    Intent(RecognitionService.SERVICE_INTERFACE).setComponent(name),
                    c,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        Context.BIND_AUTO_CREATE or Context.BIND_INCLUDE_CAPABILITIES
                    } else {
                        Context.BIND_AUTO_CREATE
                    },
                )
            } catch (_: SecurityException) {
                false
            }
            if (!bound) letSleep()
        }
        state = State.STARTING
        // The recognizer still tries if the service does not come up.
        if (wake == null || service != null) {
            listenAwake()
        } else {
            waking = true
            main.postDelayed(listenNow, WAKE_MS)
        }
    }

    private fun letSleep() {
        wake?.let(context::unbindService)
        wake = null
        service = null
    }

    private fun listenAwake() {
        val s = service
        if (direct && s != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            state = State.STARTING
            anchor = around()
            val l = SpeechLink(s, main, Ear().also { ear = it }).also { link = it }
            mic = Microphone.open()
            // Without its pack the service says so: no need to ask first.
            l.start(request().also { mic?.describe(it) }, context.attributionSource)
            if (!awake) main.postDelayed(noAnswer, START_MS)
            return
        }
        val r = recognizer()
        if (r == null) {
            hush()
            state = State.FAILED
            return
        }
        state = State.STARTING
        anchor = around()
        val e = Ear().also { ear = it }
        if (packSeen) record(r, e) else checkPack(r, e)
    }

    private fun record(r: SpeechRecognizer, e: Ear) {
        r.setRecognitionListener(e)
        // It records by itself here: Android may pass the request on later, when a pipe of ours is closed.
        r.startListening(request())
        if (!awake) main.postDelayed(noAnswer, START_MS)
    }

    /**
     * Asks first whether Vietnamese is on the phone, to offer its pack if not. Google's service
     * keeps to the phone for a request that prefers offline, so no answer is no reason to stop.
     */
    private fun checkPack(r: SpeechRecognizer, e: Ear) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        r.checkRecognitionSupport(request(), context.mainExecutor, object : RecognitionSupportCallback {
            // The answer comes twice, and a second start would cancel the first.
            private var answered = false

            override fun onSupportResult(support: RecognitionSupport) {
                if (ear !== e || answered) return
                answered = true
                awake = true
                main.removeCallbacks(noAnswer)
                val here = support.installedOnDeviceLanguages.any(::vietnamese)
                val online = support.onlineLanguages.any(::vietnamese)
                // Listening already, without waiting for this: only a way over the network ends it.
                if (!main.hasCallbacks(unanswered) && !online) return
                main.removeCallbacks(unanswered)
                packSeen = here && !online
                when {
                    packSeen -> record(r, e)
                    online -> e.onError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
                    else -> e.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
                }
            }

            // Google's service reports that it cannot check just before it answers.
            override fun onError(error: Int) = Unit

            private fun vietnamese(tag: String) = tag.startsWith("vi")
        })
        main.postDelayed(unanswered, ANSWER_MS)
    }

    /** Ends the session without waiting for its words. */
    private fun hush() {
        main.removeCallbacks(resume)
        main.removeCallbacks(silence)
        main.removeCallbacks(giveUp)
        main.removeCallbacks(noAnswer)
        main.removeCallbacks(unanswered)
        stopWaking()
        mic?.close()
        mic = null
        if (ear != null) link?.cancel() ?: recognizer?.cancel()
        link = null
        ear = null
        anchor = null
    }

    /** Makes the underlined words final, unless the app or the user has changed the text since. */
    private fun settle() {
        if (!composing) return
        if (stillThere()) {
            commit()
        } else {
            host.connection?.finishComposingText()
            saying = ""
            tail = ""
        }
    }

    private fun commit() {
        tail = saying
        saying = ""
        host.commit(tail)
    }

    private fun write(words: String, final: Boolean) {
        if (words.isBlank()) {
            if (final) settle()
            return
        }
        if (live) heard()
        val ic = host.connection ?: return
        if (!stillThere()) {
            leave(keepBar = true)
            return
        }
        if (!composing) before = ic.getTextBeforeCursor(LOOKBACK, 0)
        val text = Spoken.fit(words, before, host.inputType)
        anchor = null
        if (final) {
            saying = text
            commit()
        } else if (text != saying) {
            saying = text
            ic.setComposingText(text, 1)
        }
    }

    // Kept between sessions: one made right after another is destroyed loses its service.
    private fun recognizer(): SpeechRecognizer? = recognizer
        ?: service(context)?.let { SpeechRecognizer.createSpeechRecognizer(context, it) }?.also { recognizer = it }

    private fun request() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // One session over many sentences, so no word falls between two.
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS.toInt())
            putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
        }
    }

    private inner class Ear : RecognitionListener {
        // Words of a session just cancelled may still come, to the next one's listener.
        var ready = false

        private val mine get() = ear === this

        private fun words(b: Bundle?) =
            b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

        override fun onReadyForSpeech(params: Bundle?) {
            if (!mine) return
            ready = true
            awake = true
            // It could not listen without the pack: no need to ask before the next session.
            packSeen = true
            main.removeCallbacks(noAnswer)
            if (live) state = State.LISTENING
        }

        override fun onBeginningOfSpeech() {
            if (mine && live) heard()
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (mine && state == State.LISTENING) host.level(((rmsdB - QUIET_DB) / (LOUD_DB - QUIET_DB)).coerceIn(0f, 1f))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (mine && ready) write(words(partialResults), final = false)
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (mine && ready) write(words(segmentResults), final = true)
        }

        override fun onEndOfSegmentedSession() {
            if (mine && ready) over()
        }

        override fun onResults(results: Bundle?) {
            if (!mine || !ready) return
            write(words(results), final = true)
            over()
        }

        override fun onError(error: Int) {
            if (!mine) return
            if (!live || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                over()
                return
            }
            hush()
            settle()
            packSeen = false
            direct = true
            val asleep = !awake
            awake = false
            state = when (error) {
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> State.NO_PACK
                // The service's own permission may be the one missing: asking for ours would not help.
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> if (mayRecord()) State.FAILED else State.NO_PERMISSION
                SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
                    if (asleep && host.speechOff()) State.KEYBOARD_OFF else State.FAILED
                else -> State.FAILED
            }
            if (state == State.FAILED || state == State.KEYBOARD_OFF) {
                // Its service may be gone; the next try makes another.
                recognizer?.destroy()
                recognizer = null
            }
        }

        // The service ended the session, which it may do at any pause.
        private fun over() {
            ear = null
            link = null
            mic?.close()
            mic = null
            main.removeCallbacks(giveUp)
            main.removeCallbacks(noAnswer)
            settle()
            if (!live) return
            if (SystemClock.elapsedRealtime() - heardAt >= SILENCE_MS) {
                silence.run()
            } else {
                state = State.STARTING
                main.postDelayed(resume, AGAIN_MS)
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    // An AudioManager.OnModeChangedListener (API 31); Any so older versions load.
    private var callWatch: Any? = null

    /** A call that comes in ends the dictation: what is said in it is not for the field. */
    private fun watchCalls(on: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || on == (callWatch != null)) return
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (on) {
            val l = AudioManager.OnModeChangedListener { if (it != AudioManager.MODE_NORMAL) halt() }
            audio.addOnModeChangedListener(context.mainExecutor, l)
            callWatch = l
        } else {
            audio.removeOnModeChangedListener(callWatch as AudioManager.OnModeChangedListener)
            callWatch = null
        }
    }

    companion object {
        const val SPEECH_PACKAGE = "com.google.android.tts"
        private const val DOWNLOAD_ACTION = "com.google.recognition.action.DOWNLOAD_LANGUAGE"
        private const val LANGUAGE = "vi-VN"

        /** Enough text before the caret for a sentence's end, as for the keys' own capitals. */
        private const val LOOKBACK = 64
        private const val SILENCE_MS = 15_000L
        private const val KEYS_REST_MS = 400L
        private const val AGAIN_MS = 100L
        private const val ANSWER_MS = 1500L
        private const val START_MS = 4000L
        private const val WAKE_MS = 1000L
        private const val LAST_WORDS_MS = 1500L

        // The range Android's own recognizers report; louder or quieter is cut.
        private const val QUIET_DB = 0f
        private const val LOUD_DB = 10f

        /**
         * Whether this phone can dictate here: one session over many sentences, the punctuation
         * and the pack's download all need Android 13.
         */
        fun available(context: Context) = newEnough() && service(context) != null

        fun newEnough() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        /** Google's recognizer, asked for by name: the phone's default may be another or none. */
        private fun service(context: Context): ComponentName? {
            val intent = Intent(RecognitionService.SERVICE_INTERFACE).setPackage(SPEECH_PACKAGE)
            return context.packageManager.queryIntentServices(intent, 0).firstOrNull()
                ?.serviceInfo?.let { ComponentName(it.packageName, it.name) }
        }
    }
}
