package com.blustroke.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.blustroke.proto.SwitchChord

/**
 * The observable device book: every edit validates, persists, and notifies the
 * host so the active device change reaches the live session.
 *
 * The book starts empty on a fresh install. No device is created
 * automatically: the user adds the first one, and until then dictation uses the
 * global model choice and the US layout.
 */
class DeviceController(
    private val prefs: DevicePrefs,
    private val onChanged: () -> Unit,
) {
    var book by mutableStateOf(deviceBook(prefs.load()))
        private set

    /** The active device, or null while the user has added none. */
    val active: Device? get() = book.active

    /** Appends a device; returns a refusal or null when saved. */
    fun add(
        name: String,
        layoutIds: List<String>,
        os: HostOs,
        switchChord: SwitchChord?,
    ): DeviceError? {
        book.validate(name)?.let { return it }
        book = book.add(name, layoutIds, os, switchChord)
        save()
        return null
    }

    /** Replaces one device; returns a refusal or null when saved. */
    fun update(
        id: String,
        name: String,
        layoutIds: List<String>,
        os: HostOs,
        switchChord: SwitchChord?,
    ): DeviceError? {
        book.validate(name, exceptId = id)?.let { return it }
        val next = book.update(id, name, layoutIds, os, switchChord)
        if (next == book) return null
        book = next
        save()
        return null
    }

    /** Removes one device; the last one is refused so the app keeps a choice. */
    fun remove(id: String): DeviceError? {
        val next = book.remove(id)
        if (next == book) return DeviceError.LAST_DEVICE
        book = next
        save()
        return null
    }

    /**
     * Copies one device under a free name; the copy is not activated.
     * [copyFormat] is the localized `%1$s copy` pattern.
     */
    fun duplicate(
        id: String,
        copyFormat: String,
    ) {
        val next = book.duplicate(id, copyFormat)
        if (next == book) return
        book = next
        save()
    }

    /**
     * Adds [device] (when it carries no id) or replaces it, and makes it
     * active in one save, so a caller pairing it with a model change does not
     * resolve an intermediate state. Returns a refusal or null when saved.
     */
    fun put(device: Device): DeviceError? {
        val error =
            if (device.id.isEmpty()) {
                book.validate(device.name)
            } else {
                book.validate(device.name, exceptId = device.id)
            }
        if (error != null) return error
        book =
            if (device.id.isEmpty()) {
                val added = book.add(device.name, device.layoutIds, device.os, device.switchChord)
                added.copy(activeId = added.devices.last().id)
            } else {
                book.update(device.id, device.name, device.layoutIds, device.os, device.switchChord).activate(device.id)
            }
        save()
        return null
    }

    /** Makes one device active; the host reloads the typing plan. */
    fun activate(id: String) {
        if (book.activeId == id) return
        book = book.activate(id)
        save()
    }

    private fun save() {
        prefs.save(book)
        onChanged()
    }
}
