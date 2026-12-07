package com.blustroke.app

import android.content.Context
import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The lifecycle of one shared link, pure over an injected handle.
 */
internal class LinkKeeper<T : Any>(
    private val create: () -> T,
    private val isOpen: (T) -> Boolean,
    private val open: (T) -> Boolean,
    private val close: (T) -> Unit,
) {
    private val lock = Any()

    @Volatile
    private var current: T? = null

    /** The one link, built on first use and then reused. */
    fun link(): T =
        current ?: synchronized(lock) {
            current ?: create().also { current = it }
        }

    /** The current link, or null when none was built or it was disconnected. */
    fun current(): T? = current

    fun connect(): Boolean =
        synchronized(lock) {
            val link = current ?: create().also { current = it }
            if (isOpen(link)) true else open(link)
        }

    /** Closes the one link and forgets it; the next [link] builds a fresh one. */
    fun disconnect() {
        val closed = synchronized(lock) { current.also { current = null } } ?: return
        close(closed)
    }
}

object DongleKeeper {
    private const val TAG = "BlustrokeKeeper"

    /** The application context of the first caller; never an activity. */
    @Volatile
    private var appContext: Context? = null

    private val listeners = CopyOnWriteArrayList<(LinkState) -> Unit>()

    private val keeper =
        LinkKeeper<DongleLink>(
            create = {
                val context = appContext ?: error("DongleKeeper.link() needs a context first")
                DongleLink(context, ::publish, ::log)
            },
            isOpen = { it.isLinked() },
            open = { it.connect() },
            close = { it.close() },
        )

    /** The one link, built on first use; [context] only seeds the app context. */
    fun link(context: Context): DongleLink {
        appContext = context.applicationContext
        return keeper.link()
    }

    /** The current link, or null when none was built or it was disconnected. */
    fun current(): DongleLink? = keeper.current()

    /** Connects the one link, building it if needed; true when it is linked. */
    fun connect(context: Context): Boolean {
        appContext = context.applicationContext
        return keeper.connect()
    }

    /** Closes and forgets the link: the only path that drops it. */
    fun disconnect() = keeper.disconnect()

    /** Registers [listener]; it runs on the thread that published the state. */
    fun addListener(listener: (LinkState) -> Unit) {
        listeners.add(listener)
    }

    /** Unregisters [listener]. */
    fun removeListener(listener: (LinkState) -> Unit) {
        listeners.remove(listener)
    }

    /** Publishes one state: the app log, the bus and every listener. */
    private fun publish(state: LinkState) {
        log("link: $state")
        DictationBus.update { it.copy(link = state) }
        for (listener in listeners) {
            listener(state)
        }
    }

    /** Mirrors one line to logcat and the in-app log; never any dictated text. */
    private fun log(message: String) {
        Log.i(TAG, message)
        LogBus.log(LogLevel.INFO, message)
    }
}
