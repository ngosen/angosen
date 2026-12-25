package io.github.ngosen.android

import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Parcel
import android.os.Parcelable
import android.os.RemoteException
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer

/**
 * One session with a speech service this app is bound to, without Android's recognizer in between:
 * on some phones that one never reaches the service. Speaks the calls of Android's
 * IRecognitionService and IRecognitionListener, the same from Android 13 to 16.
 */
internal class SpeechLink(
    private val service: IBinder,
    private val main: Handler,
    private val listener: RecognitionListener,
) {
    private val ear = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code !in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            data.enforceInterface(LISTENER)
            val call: () -> Unit = when (code) {
                READY -> data.bundle().let { { listener.onReadyForSpeech(it) } }
                BEGINNING -> listener::onBeginningOfSpeech
                LEVEL -> data.readFloat().let { { listener.onRmsChanged(it) } }
                ERROR -> data.readInt().let { { listener.onError(it) } }
                RESULTS -> data.bundle().let { { listener.onResults(it) } }
                PARTIAL -> data.bundle().let { { listener.onPartialResults(it) } }
                SEGMENT -> data.bundle().let { { listener.onSegmentResults(it ?: Bundle.EMPTY) } }
                SEGMENTS_END -> listener::onEndOfSegmentedSession
                else -> return true
            }
            main.post(call)
            return true
        }

        private fun Parcel.bundle() = readTypedObject(Bundle.CREATOR)
    }

    fun start(request: Intent, from: Parcelable) = call(START) {
        writeTypedObject(request, 0)
        writeStrongBinder(ear)
        writeTypedObject(from, 0)
    }

    fun stop() = call(STOP) { writeStrongBinder(ear) }

    fun cancel() = call(CANCEL) {
        writeStrongBinder(ear)
        writeInt(0)
    }

    private fun call(code: Int, arguments: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(SERVICE)
            data.arguments()
            service.transact(code, data, null, IBinder.FLAG_ONEWAY)
        } catch (_: RemoteException) {
            main.post { listener.onError(SpeechRecognizer.ERROR_CLIENT) }
        } finally {
            data.recycle()
        }
    }

    private companion object {
        const val SERVICE = "android.speech.IRecognitionService"
        const val START = 1
        const val STOP = 2
        const val CANCEL = 3

        const val LISTENER = "android.speech.IRecognitionListener"
        const val READY = 1
        const val BEGINNING = 2
        const val LEVEL = 3
        const val ERROR = 6
        const val RESULTS = 7
        const val PARTIAL = 8
        const val SEGMENT = 9
        const val SEGMENTS_END = 10
    }
}
