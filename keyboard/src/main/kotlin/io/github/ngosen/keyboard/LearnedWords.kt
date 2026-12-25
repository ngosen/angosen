package io.github.ngosen.keyboard

/** Đoán dấu's store once open: the words it learns, shared by every field. */
interface WordStore {
    /** How every field learns; [Learning.OFF] drops what counts toward learning. */
    fun setLearning(mode: Learning)

    /** How many take-backs of a changed word, 1 to 3, before Đoán dấu leaves it as typed. */
    fun setKeptAfter(times: Int) {}

    /**
     * Saves and returns once written, after a save already running; false when some was not.
     * Blocks on the disk.
     */
    fun saveAndWait(): Boolean

    /** Forgets everything learned, in memory and on the disk; false when some was left. */
    fun forget(): Boolean

    /** The learned words on the disk did not load; the store then never writes over them. */
    val broken: Boolean
}

/** What is kept between runs about the learned words, and the files they are in. */
interface LearnedDisk {
    /**
     * Forgets asked for, counted, so that finishing one never clears a later one. Each is
     * written before the setter returns, or kept for [flush] when the write fails.
     */
    var forgetsAsked: Int

    /** The [forgetsAsked] count the last forget that succeeded covered. */
    var forgetsDone: Int

    /** The learned words did not load the last time the store opened. */
    var broken: Boolean

    /** Removes the learned files while no store has them open; false when some are left. */
    fun removeFiles(): Boolean

    /** Writes what a setter could not; false when some is still not written. Blocks on the disk. */
    fun flush(): Boolean

    /** [forgetsAsked] and [forgetsDone] as last written: what a restart would read. */
    val writtenAsked: Int
    val writtenDone: Int
}

/**
 * The words the keyboard learns, for the whole process: opens the store, turns learning on and
 * off as fields change, saves, and forgets. Everything that touches the disk runs in turn on
 * [worker], one task at a time, so a forget asked for while the store opens waits for it, and
 * nothing removes files a store is writing. Call everything else on the main thread; results
 * come back through [main].
 */
class LearnedWords<S : WordStore>(
    private val disk: LearnedDisk,
    private val worker: (Runnable) -> Unit,
    private val main: (Runnable) -> Unit,
) {
    /** The open store, on the main thread; null before it opens or when it did not. */
    var store: S? = null
        private set

    /** Whether opening was started; a store that did not open is not tried again this process. */
    var opening = false
        private set

    // A store that did not open: callers are not kept waiting for one that never comes.
    private var failed = false

    /** The store as the worker sees it; only touched on the worker. */
    private var workerStore: S? = null

    // Null until a field says: a store that opens before any field is left as the core starts.
    private var wanted: Learning? = null

    // Null until the store is told: a store opening with the user's switch off still gets OFF,
    // which drops the counts it read from the disk.
    private var applied: Learning? = null
    private val onOpen = mutableListOf<(S) -> Unit>()

    /**
     * Called on the main thread after every forget, asked now or left from before, for the
     * keyboard to drop suggestions it may show from what went.
     */
    var onForgotten: (() -> Unit)? = null

    /**
     * Opens the store on the worker with [open], once per process; [opened] is called with it
     * on the main thread, now if it is open already, and not at all if it does not open. When
     * [mayOpen], asked on the worker first, says no, no one waiting is called and a later call
     * tries again.
     */
    fun open(mayOpen: () -> Boolean, open: () -> S?, opened: (S) -> Unit) {
        store?.let {
            opened(it)
            return
        }
        if (failed) return
        onOpen += opened
        if (opening) return
        opening = true
        worker(Runnable {
            if (!mayOpen()) {
                val forgot = removeIfPending()
                main(Runnable {
                    opening = false
                    // Callers ask again when they want the store; the services gone meanwhile
                    // would otherwise be kept for as long as the guard refuses.
                    onOpen.clear()
                    if (forgot) onForgotten?.invoke()
                })
                return@Runnable
            }
            val s = open()
            val forgot = if (s != null) {
                workerStore = s
                disk.broken = s.broken
                // Asked for before a restart, or while no store could be reached; clears broken.
                forgetPending(s::forget) != null
            } else {
                removeIfPending()
            }
            main(Runnable {
                if (forgot) onForgotten?.invoke()
                store = s
                if (s == null) {
                    failed = true
                    onOpen.clear()
                    return@Runnable
                }
                apply()
                val waiting = onOpen.toList()
                onOpen.clear()
                waiting.forEach { it(s) }
            })
        })
    }

    /**
     * How the field being typed in treats the store. The store is told only when this changes:
     * each change resets what counts toward learning a word.
     */
    fun learnHere(mode: Learning) {
        wanted = mode
        apply()
    }

    private fun apply() {
        val s = store ?: return
        val mode = wanted ?: return
        if (mode == applied) return
        s.setLearning(mode)
        applied = mode
    }

    /**
     * Saves what was learned, on the worker. Waiting there for a save already running means a
     * later one is never skipped, as the core's own background save would be. Forget counts
     * that failed to write go first. Nothing is saved while the counts on the disk still ask
     * for a forget already done: a restart would do it again and take words saved now with it.
     */
    fun save() {
        worker(Runnable {
            disk.flush()
            val replays = disk.writtenDone < disk.writtenAsked && disk.forgetsDone >= disk.writtenAsked
            if (!replays) workerStore?.saveAndWait()
        })
    }

    /**
     * A forget left from before, with no store holding the files: they can go directly. Whether
     * one ran, succeeded or not, as a store's forget may clear its memory before the disk fails.
     */
    private fun removeIfPending() = forgetPending(disk::removeFiles) != null

    /**
     * On the worker: runs [forget] if a forget is asked and not done, and records success.
     * Null when nothing was pending, else whether all of it went.
     */
    private fun forgetPending(forget: () -> Boolean): Boolean? {
        val asked = disk.forgetsAsked
        if (disk.forgetsDone >= asked) return null
        val ok = forget()
        if (ok) {
            disk.forgetsDone = asked
            disk.broken = false
        }
        return ok
    }

    /**
     * Forgets every learned word, then calls [done] on the main thread with whether all of it
     * went. Works whether the store is open, opening, did not open or was never opened: with no
     * store, nothing writes the files, so they are removed directly.
     */
    fun forget(done: (Boolean) -> Unit) {
        // Recorded now, not when the worker gets to it: it may be opening or saving, and the
        // process may be killed meanwhile.
        disk.forgetsAsked += 1
        worker(Runnable {
            // Another chance for an ask the main thread could not write, before the forget,
            // which may take a while, runs; the forget goes ahead either way.
            disk.flush()
            val s = workerStore
            // Done already when the store forgot it while opening.
            val ok = forgetPending { s?.forget() ?: disk.removeFiles() } ?: true
            main(Runnable {
                // Also on failure: the core may have cleared its memory before the disk failed.
                onForgotten?.invoke()
                done(ok)
            })
        })
    }

    /**
     * Runs [task] on the worker with the open store, for the settings page, then calls [done]
     * on the main thread with its result. Null, without running [task], when no store is open
     * or a forget is still owed: the task would list or change words about to go. [forgets]
     * says the task removes words, so the keyboard drops suggestions it may show from them.
     */
    fun <R : Any> withStore(forgets: Boolean = false, task: (S) -> R, done: (R?) -> Unit) {
        worker(Runnable {
            val s = workerStore
            val out = if (s == null || disk.forgetsDone < disk.forgetsAsked) null else task(s)
            main(Runnable {
                if (forgets && out != null) onForgotten?.invoke()
                done(out)
            })
        })
    }

    /** The learned words did not load when the store last opened; [forget] clears it. */
    val broken: Boolean get() = disk.broken
}
