package io.github.ngosen.keyboard

/** Which of the phone's voice keyboards the microphone button switches to. */
object VoiceKeyboards {
    /**
     * Google's only: it goes back to the keyboard before it by itself, which another maker's may
     * not do. Its speech services first; the Google app holds the voice keyboard on older phones.
     */
    val PACKAGES = listOf("com.google.android.tts", "com.google.android.googlequicksearchbox")

    /**
     * Whether the voice keyboard of Google's speech service is there but turned off. Phones sold
     * in China may not let the service answer other apps until that keyboard is on.
     */
    fun speechOff(found: List<Found>): Boolean =
        found.filter { it.packageName == PACKAGES[0] }.let { it.isNotEmpty() && it.none(Found::enabled) }

    /** An installed voice keyboard: its input method id, its package, and whether it is turned on. */
    data class Found(val id: String, val packageName: String, val enabled: Boolean)

    /** One that is turned on if there is any, else one the user can turn on; null with neither. */
    fun choose(found: List<Found>): Found? = found
        .filter { it.packageName in PACKAGES }
        .minWithOrNull(compareBy({ !it.enabled }, { PACKAGES.indexOf(it.packageName) }))
}
