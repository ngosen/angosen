package io.github.ngosen.android

import android.app.Application

/** Exists so crashes are kept from the start of the process, whether the keyboard or settings opened it. */
class NgoSenApp : Application() {
    override fun onCreate() {
        ErrorLog.install(this)
        super.onCreate()
        // A flaw here must not keep the keyboard from starting; it is tried again, not for ever.
        runCatching { AutoBackup(this).start() }
    }
}
