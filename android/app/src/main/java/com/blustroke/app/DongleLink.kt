package com.blustroke.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import com.blustroke.app.ui.UiText
import com.blustroke.proto.Frame
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Whether a clear-bond request could reach a dongle that can act on it. */
enum class ClearBondOutcome {
    /** The frame was written to the live link; the dongle acts on it. */
    SENT,

    /** There is no live link, so nothing was sent. */
    NOT_LINKED,

    /** The dongle's version cannot decode the frame, so nothing was sent. */
    OLD_FIRMWARE,
}

/**
 * How long the dongle keeps a fresh-pair window open once SW1 opens it. The
 * firmware closes it after this; the Pair screen counts it down.
 */
const val PAIRING_WINDOW_MS: Long = 30_000L

/**
 * The BLE central to the dongle.
 *
 * Scans for [SERVICE_UUID], connects with autoConnect off, discovers the RX
 * characteristic and writes encoded frames through [FrameTransport], which
 * blocks on each write-with-response so the payloads arrive in order.
 *
 * Pairing is the dongle's, not Android's: this class never calls
 * `createBond()`. It reads the dongle's [PairingStatus], subscribes to its
 * notifications, and [pair] arms the SW1 window with a control write. Every
 * wait is driven by a notification under a deadline — no sleeps and no bond
 * retries — and [LinkState.Linked] is published only after a probe write is
 * served over the bonded, encrypted link.
 *
 * All blocking methods are meant to be called off the main thread.
 */
@SuppressLint("MissingPermission")
class DongleLink(
    context: Context,
    private val onState: (LinkState) -> Unit,
    private val onLog: (String) -> Unit = {},
) : RawTransport,
    FrameSender {
    private companion object {
        const val TAG = "BlustrokeLink"
        const val SCAN_TIMEOUT_MS = 15_000L
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val WRITE_TIMEOUT_MS = 5_000L

        /** How long the Pair flow waits for SW1 to open the window. */
        const val WINDOW_TIMEOUT_MS = 60_000L

        /**
         * How long the pairing itself may take once the window is open. The
         * Android stack's own bond cap is 35 s, so this only needs to outlast
         * it.
         */
        const val BOND_TIMEOUT_MS = 40_000L

        /** How long a silent resume of the stored bond may take. */
        const val RESUME_TIMEOUT_MS = 5_000L

        val SERVICE_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e1")
        val RX_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e2")
        val VERSION_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e3")
        val STATE_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e4")
        val CONTROL_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e5")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private val appContext: Context = context.applicationContext
    private val manager: BluetoothManager? =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = manager?.adapter
    private val transport = FrameTransport(this)

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var rx: BluetoothGattCharacteristic? = null

    @Volatile
    private var control: BluetoothGattCharacteristic? = null

    @Volatile
    private var stateCharacteristic: BluetoothGattCharacteristic? = null

    @Volatile
    private var device: BluetoothDevice? = null

    @Volatile
    private var connectedOk = false

    @Volatile
    private var version = 0

    /**
     * Set by [close] so a dead link's late GATT callbacks cannot publish over
     * the link that replaced it.
     */
    @Volatile
    private var closed = false

    /**
     * True while [connect] or [pair] is running its own waits: notifications
     * then only wake those waits instead of publishing a steady state.
     */
    @Volatile
    private var expecting = false

    /** Set on disconnect so a wait cannot hang on a link that is gone. */
    @Volatile
    private var linkDown = false

    /** Set by [cancelPairing]; a Pair flow that sees it reports a cancel. */
    @Volatile
    private var cancelled = false

    /** Guards the one version read per connection; the read is best-effort. */
    private val versionRead = AtomicBoolean(false)

    /**
     * Set only when the pairing handshake for the current connection finished:
     * service discovery alone must not let the sender write, or a frame races
     * the encryption and every later write is refused by the stack.
     */
    @Volatile
    private var ready = false

    @Volatile
    var state: LinkState = LinkState.Idle
        private set

    private val scanning = AtomicBoolean(false)
    private val connectLock = Any()
    private var connectLatch: CountDownLatch? = null

    private val writeLock = Any()
    private var writeLatch: CountDownLatch? = null
    private var writeStatus = BluetoothGatt.GATT_SUCCESS

    /** Guards the pairing status and the single wait that follows it. */
    private val stateLock = Any()
    private var lastStatus: PairingStatus? = null
    private var stateWait: CountDownLatch? = null

    /**
     * Whether the link is discovered, handshaken and writable. A connection
     * that only found its characteristics is not ready: the dongle takes a
     * frame only from a peer it bonded and encrypted, and `finishLinked` is
     * what proves it.
     */
    fun isLinked(): Boolean = gatt != null && rx != null && ready

    /** The protocol version read on this connection; 0 until it is known. */
    val protocolVersion: Int
        get() = version

    /**
     * Scans for the dongle and connects. A dongle that holds this phone's
     * bond resumes silently; one that does not is left in
     * [LinkState.NeedsPairing] without sending anything the user did not ask
     * for. Returns true only when the link is ready to write.
     */
    fun connect(): Boolean = establish(pairing = false)

    /**
     * Scans, connects and runs the SW1 pairing flow: arm the window, wait for
     * SW1 to open it, follow the phone's confirmation, then prove the bond
     * with a write. Returns true only when [LinkState.Linked] was published.
     */
    fun pair(): Boolean = establish(pairing = true)

    private fun establish(pairing: Boolean): Boolean {
        closed = false
        cancelled = false
        val bluetooth = adapter
        if (bluetooth == null) {
            return fail(UiText(R.string.link_error_no_adapter))
        }
        if (!bluetooth.isEnabled) {
            return fail(UiText(R.string.link_error_bluetooth_off))
        }
        val target =
            device ?: run {
                publish(LinkState.Scanning)
                scanForDongle(bluetooth) ?: return fail(UiText(R.string.link_error_no_dongle))
            }
        if (!connectTo(target)) {
            return false
        }

        if (!pairingSupported(version)) {
            // Old firmware: no pairing characteristic and no arming. It can
            // still dictate if this phone already holds its bond; a probe
            // write is the only way to know.
            return if (proveBond()) {
                ready = true
                publish(LinkState.Linked(version))
                true
            } else {
                fail(UiText(R.string.step_firmware_old))
            }
        }

        expecting = true
        try {
            val status = synchronized(stateLock) { lastStatus }
            if (status == null) {
                return fail(UiText(R.string.pairing_error_no_state))
            }
            return if (pairing) pairWith(status) else follow(status)
        } finally {
            expecting = false
        }
    }

    /** The reconnect path: act on the state the dongle already reported. */
    private fun follow(status: PairingStatus): Boolean =
        when (status) {
            PairingStatus.BONDED -> {
                finishLinked()
            }

            PairingStatus.RESUME -> {
                resumeStoredBond()
            }

            else -> {
                publish(LinkState.NeedsPairing(status, version))
                false
            }
        }

    /**
     * The Pair path: arm if needed, then let the phone's own pairing start
     * while the dongle's window is open.
     */
    private fun pairWith(status: PairingStatus): Boolean =
        when (status) {
            PairingStatus.BONDED -> {
                finishLinked()
            }

            PairingStatus.RESUME -> {
                resumeStoredBond()
            }

            PairingStatus.WINDOW_OPEN -> {
                awaitBond()
            }

            PairingStatus.FOREIGN -> {
                publish(LinkState.NeedsPairing(PairingStatus.FOREIGN, version))
                fail(
                    UiText(R.string.pairing_error_foreign),
                    UiText(R.string.pairing_hint_foreign),
                )
            }

            else -> {
                armAndWait()
            }
        }

    /** Best-effort DISARM; the dongle also expires an unused arm by itself. */
    private fun disarm() {
        sendControl(PairingCommand.DISARM)
    }

    /**
     * Asks the dongle to encrypt the live link from the bond both sides hold.
     * The dongle also does this on connect; the command covers a request that
     * was missed and makes the failure observable.
     */
    private fun resumeStoredBond(): Boolean {
        onLog("dongle holds the bond; resuming encryption")
        if (!sendControl(PairingCommand.RESUME)) {
            return fail(UiText(R.string.link_error_command))
        }
        val seen = awaitStatus(RESUME_TIMEOUT_MS) { it == PairingStatus.BONDED }
        if (seen == PairingStatus.BONDED) {
            return finishLinked()
        }
        return fail(
            UiText(R.string.pairing_error_resume),
            UiText(R.string.pairing_hint_settings),
            LinkState.FailedAction.BLUETOOTH_SETTINGS,
        )
    }

    /** Arms the window and waits for SW1 to open it. */
    private fun armAndWait(): Boolean {
        onLog("pairing: arming the SW1 window")
        if (!sendControl(PairingCommand.ARM)) {
            return fail(UiText(R.string.link_error_command))
        }
        publish(LinkState.AwaitingWindow)
        val seen =
            awaitStatus(WINDOW_TIMEOUT_MS) {
                it == PairingStatus.WINDOW_OPEN ||
                    it == PairingStatus.BONDED ||
                    it == PairingStatus.PAIRED_NO_BOND
            }
        return when (seen) {
            PairingStatus.WINDOW_OPEN -> {
                awaitBond()
            }

            PairingStatus.BONDED -> {
                finishLinked()
            }

            PairingStatus.PAIRED_NO_BOND -> {
                failPairedNoBond()
            }

            else -> {
                disarm()
                fail(
                    UiText(R.string.pairing_error_no_window),
                    UiText(R.string.pairing_hint_hold),
                )
            }
        }
    }

    /**
     * Starts the phone's own pairing while the dongle's window is open: one
     * prompt `createBond()` call, so Android shows its single system dialog
     * instead of the extra consent step a peripheral Security Request causes.
     * A false return means the phone already holds a record, which only the
     * system settings can clear.
     */
    private fun awaitBond(): Boolean {
        publish(LinkState.Pairing(SystemClock.elapsedRealtime()))
        val target = device
        val started = target != null && runCatching { target.createBond() }.getOrDefault(false)
        if (!started) {
            disarm()
            return fail(UiText(R.string.pairing_error_stale), settingsHint(), settingsAction())
        }
        val seen =
            awaitStatus(BOND_TIMEOUT_MS) {
                it == PairingStatus.BONDED ||
                    it == PairingStatus.PAIRED_NO_BOND ||
                    it == PairingStatus.UNBONDED
            }
        return when (seen) {
            PairingStatus.BONDED -> {
                finishLinked()
            }

            PairingStatus.PAIRED_NO_BOND -> {
                failPairedNoBond()
            }

            PairingStatus.UNBONDED -> {
                disarm()
                closeGatt()
                fail(UiText(R.string.pairing_error_incomplete), settingsHint(), settingsAction())
            }

            else -> {
                disarm()
                closeGatt()
                fail(UiText(R.string.pairing_error_window_closed), settingsHint(), settingsAction())
            }
        }
    }

    /**
     * Proves the state before publishing [LinkState.Linked]: the dongle takes
     * a write only from a peer it has bonded and encrypted, so a `Ping` is a
     * cheap authenticated round trip.
     */
    private fun finishLinked(): Boolean {
        if (!proveBond()) {
            disarm()
            closeGatt()
            return fail(UiText(R.string.pairing_error_write), settingsHint(), settingsAction())
        }
        ready = true
        publish(LinkState.Linked(version))
        return true
    }

    private fun failPairedNoBond(): Boolean {
        disarm()
        closeGatt()
        return fail(
            UiText(R.string.pairing_error_no_key),
            UiText(R.string.pairing_hint_settings),
            LinkState.FailedAction.BLUETOOTH_SETTINGS,
        )
    }

    /** True when Android still holds a bond record this app cannot remove. */
    private fun phoneHoldsRecord(): Boolean = device?.bondState == BluetoothDevice.BOND_BONDED

    /** The settings step, only when the phone still holds a record to remove. */
    private fun settingsHint(): UiText? = if (phoneHoldsRecord()) UiText(R.string.pairing_hint_settings) else null

    /** The settings button a failure offers next to its hint. */
    private fun settingsAction(): LinkState.FailedAction? = if (phoneHoldsRecord()) LinkState.FailedAction.BLUETOOTH_SETTINGS else null

    /** Encodes [frame] and writes it; a refusal fails the link honestly. */
    override fun send(frame: Frame) {
        if (!isLinked()) {
            throw IOException("not linked to the dongle")
        }
        try {
            transport.send(frame)
        } catch (refused: AuthRequiredException) {
            onLog("write refused; the dongle does not have this phone's bond")
            publish(LinkState.NeedsPairing(PairingStatus.UNBONDED, version))
            throw refused
        }
    }

    /** Drops the GATT link and returns to [LinkState.Idle]. */
    fun close() {
        closed = true
        closeGatt()
        device = null
        publish(LinkState.Idle)
    }

    /**
     * Asks the dongle to clear its stored bond with the `0x07` frame. The
     * frame goes only to firmware whose `0x06` version says it can decode it:
     * an older dongle drops an unknown opcode, so it is told apart here and
     * the caller reports the fix. Writes directly instead of through [send],
     * so a forget never triggers a pairing flow.
     *
     * Blocks on the write; call off the main thread.
     *
     * @throws IOException if the frame cannot be written.
     * @throws AuthRequiredException if the peer refuses for lack of a bond.
     */
    fun clearBond(): ClearBondOutcome {
        if (!isLinked()) {
            return ClearBondOutcome.NOT_LINKED
        }
        if (!clearBondSupported(protocolVersion)) {
            return ClearBondOutcome.OLD_FIRMWARE
        }
        transport.send(Frame.ClearBond)
        return ClearBondOutcome.SENT
    }

    // --- RawTransport -----------------------------------------------------

    override fun write(bytes: ByteArray) {
        val connection = gatt ?: throw IOException("not connected")
        val characteristic = rx ?: throw IOException("RX characteristic missing")
        val status = writeBlocking(connection, characteristic, bytes)
        when {
            status == BluetoothGatt.GATT_SUCCESS -> {
                Unit
            }

            isAuthStatus(status) -> {
                throw AuthRequiredException()
            }

            connection.device.bondState != BluetoothDevice.BOND_BONDED -> {
                throw AuthRequiredException()
            }

            else -> {
                throw IOException("write failed with status $status")
            }
        }
    }

    /** Acknowledged write of [bytes]; returns the ATT status. Blocks. */
    private fun writeBlocking(
        connection: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray,
    ): Int {
        val latch = CountDownLatch(1)
        synchronized(writeLock) {
            writeLatch = latch
            writeStatus = BluetoothGatt.GATT_SUCCESS
        }
        val started = startWrite(connection, characteristic, bytes)
        if (!started) {
            synchronized(writeLock) { writeLatch = null }
            throw IOException("writeCharacteristic did not start")
        }
        if (!latch.await(WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            synchronized(writeLock) { writeLatch = null }
            throw IOException("write timed out")
        }
        return synchronized(writeLock) {
            writeLatch = null
            writeStatus
        }
    }

    private fun startWrite(
        connection: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        bytes: ByteArray,
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val result =
                connection.writeCharacteristic(
                    characteristic,
                    bytes,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                )
            return result == BluetoothStatusCodes.SUCCESS
        }
        @Suppress("DEPRECATION")
        characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        @Suppress("DEPRECATION")
        characteristic.value = bytes
        @Suppress("DEPRECATION")
        return connection.writeCharacteristic(characteristic)
    }

    /** Writes one control command; false when the write is refused or fails. */
    private fun sendControl(command: PairingCommand): Boolean {
        val connection = gatt ?: return false
        val characteristic = control ?: return false
        return runCatching {
            writeBlocking(connection, characteristic, byteArrayOf(command.wire)) ==
                BluetoothGatt.GATT_SUCCESS
        }.getOrDefault(false)
    }

    // --- GATT callbacks ---------------------------------------------------

    private val gattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(
                connection: BluetoothGatt,
                status: Int,
                newState: Int,
            ) {
                if (closed) {
                    return
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        onLog("connected; discovering services")
                        connection.discoverServices()
                    }

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        if (gatt !== connection) {
                            // A link this object already closed or replaced;
                            // its late callback must not clobber the state.
                            return
                        }
                        onLog("disconnected (status $status)")
                        synchronized(writeLock) {
                            if (writeLatch != null && status != BluetoothGatt.GATT_SUCCESS) {
                                writeStatus = status
                            }
                            writeLatch?.countDown()
                        }
                        if (gatt === connection) {
                            gatt = null
                            rx = null
                            control = null
                            stateCharacteristic = null
                        }
                        ready = false
                        version = 0
                        connectedOk = false
                        linkDown = true
                        wakeStateWait()
                        synchronized(connectLock) { connectLatch?.countDown() }
                        if (!expecting && state !is LinkState.Idle) {
                            publish(LinkState.Idle)
                        }
                    }
                }
            }

            override fun onServicesDiscovered(
                connection: BluetoothGatt,
                status: Int,
            ) {
                if (closed) {
                    return
                }
                val service = connection.getService(SERVICE_UUID)
                val characteristic = service?.getCharacteristic(RX_UUID)
                if (status != BluetoothGatt.GATT_SUCCESS || service == null || characteristic == null) {
                    onLog("service discovery failed (status $status)")
                    connectedOk = false
                    fail(UiText(R.string.link_error_no_rx))
                    synchronized(connectLock) { connectLatch?.countDown() }
                    return
                }
                rx = characteristic
                control = service.getCharacteristic(CONTROL_UUID)
                val versionCharacteristic = service.getCharacteristic(VERSION_UUID)
                if (versionCharacteristic == null) {
                    // Old firmware: no version characteristic at all.
                    version = 0
                    completeHandshake()
                    return
                }
                @Suppress("DEPRECATION")
                val started = connection.readCharacteristic(versionCharacteristic)
                if (!started) {
                    onLog("version read did not start")
                    version = 0
                    completeHandshake()
                }
            }

            override fun onDescriptorWrite(
                connection: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int,
            ) {
                if (closed || descriptor.uuid != CCCD_UUID) {
                    return
                }
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    onLog("pairing state subscription failed (status $status)")
                    completeHandshake()
                    return
                }
                val characteristic = stateCharacteristic
                if (characteristic == null) {
                    completeHandshake()
                    return
                }
                @Suppress("DEPRECATION")
                val started = connection.readCharacteristic(characteristic)
                if (!started) {
                    onLog("pairing state read did not start")
                    completeHandshake()
                }
            }

            override fun onCharacteristicRead(
                connection: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                @Suppress("DEPRECATION")
                completeRead(connection, characteristic, status, characteristic.value)
            }

            override fun onCharacteristicRead(
                connection: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                completeRead(connection, characteristic, status, value)
            }

            override fun onCharacteristicChanged(
                connection: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                @Suppress("DEPRECATION")
                noteStatus(characteristic, characteristic.value)
            }

            override fun onCharacteristicChanged(
                connection: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                noteStatus(characteristic, value)
            }

            override fun onCharacteristicWrite(
                connection: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                if (closed) {
                    return
                }
                synchronized(writeLock) {
                    writeStatus = status
                    writeLatch?.countDown()
                }
            }
        }

    /**
     * Records the version read once per connection, then subscribes to the
     * pairing state before reading it, so a `00 -> 01` edge cannot be missed.
     */
    private fun completeVersionRead(
        connection: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
        value: ByteArray?,
    ) {
        if (closed) {
            return
        }
        if (characteristic.uuid != VERSION_UUID) {
            return
        }
        if (!versionRead.compareAndSet(false, true)) {
            return
        }
        version =
            if (status == BluetoothGatt.GATT_SUCCESS) {
                protocolVersionFrom(value)
            } else {
                0
            }
        onLog("dongle protocol version $version")
        if (pairingSupported(version)) {
            subscribeToPairingState(connection)
        } else {
            completeHandshake()
        }
    }

    private fun subscribeToPairingState(connection: BluetoothGatt) {
        val service = connection.getService(SERVICE_UUID)
        val characteristic = service?.getCharacteristic(STATE_UUID)
        if (characteristic == null) {
            onLog("dongle has no pairing characteristic")
            completeHandshake()
            return
        }
        stateCharacteristic = characteristic
        connection.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(CCCD_UUID)
        if (descriptor == null) {
            onLog("pairing characteristic has no notification descriptor")
            completeHandshake()
            return
        }
        val started =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                connection.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                connection.writeDescriptor(descriptor)
            }
        if (!started) {
            onLog("pairing state subscription did not start")
            completeHandshake()
        }
    }

    /** Routes the one-off reads that complete the connect handshake. */
    private fun completeRead(
        connection: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
        value: ByteArray?,
    ) {
        if (closed) {
            return
        }
        when (characteristic.uuid) {
            VERSION_UUID -> {
                completeVersionRead(connection, characteristic, status, value)
            }

            STATE_UUID -> {
                onStatus(parseStatus(status, value))
                completeHandshake()
            }
        }
    }

    private fun noteStatus(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?,
    ) {
        if (closed || characteristic.uuid != STATE_UUID) {
            return
        }
        onStatus(parseStatus(BluetoothGatt.GATT_SUCCESS, value))
    }

    private fun parseStatus(
        status: Int,
        value: ByteArray?,
    ): PairingStatus {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            return PairingStatus.UNKNOWN
        }
        val byte = value?.firstOrNull()?.toInt()?.and(0xff) ?: return PairingStatus.UNKNOWN
        return PairingStatus.fromByte(byte)
    }

    /** Records a status and wakes the one wait that may be following it. */
    private fun onStatus(status: PairingStatus) {
        val latch =
            synchronized(stateLock) {
                lastStatus = status
                stateWait.also { stateWait = null }
            }
        latch?.countDown()
        if (!expecting && connectedOk) {
            // A window the dongle opened on its own (another Pair tap, or a
            // reconnect mid-window) still reads as a live countdown.
            val steady =
                when (status) {
                    PairingStatus.BONDED -> LinkState.Linked(version)
                    PairingStatus.WINDOW_OPEN -> LinkState.Pairing(SystemClock.elapsedRealtime())
                    else -> LinkState.NeedsPairing(status, version)
                }
            if (state != steady) {
                publish(steady)
            }
        }
    }

    /**
     * Waits for a status [accept] takes, up to [timeoutMs]. Returns null on
     * timeout or when the link drops first. Notification-driven: the wait
     * holds no lock and does not poll.
     */
    private fun awaitStatus(
        timeoutMs: Long,
        accept: (PairingStatus) -> Boolean,
    ): PairingStatus? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            val latch = CountDownLatch(1)
            synchronized(stateLock) {
                val seen = lastStatus
                if (seen != null && accept(seen)) {
                    return seen
                }
                if (linkDown || cancelled) {
                    return null
                }
                stateWait = latch
            }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining > 0) {
                latch.await(remaining, TimeUnit.MILLISECONDS)
            }
            synchronized(stateLock) { stateWait = null }
            if (cancelled || SystemClock.elapsedRealtime() >= deadline) {
                return null
            }
        }
    }

    /** Wakes a pending [awaitStatus] without a status change. */
    private fun wakeStateWait() {
        val latch = synchronized(stateLock) { stateWait.also { stateWait = null } }
        latch?.countDown()
    }

    private fun completeHandshake() {
        if (closed || connectedOk) {
            return
        }
        connectedOk = true
        synchronized(connectLock) { connectLatch?.countDown() }
    }

    // --- internals --------------------------------------------------------

    private fun scanForDongle(bluetooth: BluetoothAdapter): BluetoothDevice? {
        val scanner =
            bluetooth.bluetoothLeScanner ?: run {
                fail(UiText(R.string.link_error_no_scanner))
                return null
            }
        if (!scanning.compareAndSet(false, true)) {
            return null
        }
        val latch = CountDownLatch(1)
        var found: BluetoothDevice? = null
        val callback =
            object : ScanCallback() {
                override fun onScanResult(
                    callbackType: Int,
                    result: ScanResult,
                ) {
                    if (found == null) {
                        found = result.device
                        latch.countDown()
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    onLog("scan failed with error $errorCode")
                    latch.countDown()
                }
            }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE_UUID)).build()
        val settings =
            ScanSettings
                .Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
        try {
            scanner.startScan(listOf(filter), settings, callback)
            latch.await(SCAN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (denied: SecurityException) {
            onLog("Bluetooth scan permission denied: ${denied.message ?: denied.javaClass.simpleName}")
            fail(UiText(R.string.link_error_permission))
        } finally {
            runCatching { scanner.stopScan(callback) }
            scanning.set(false)
        }
        return found
    }

    private fun connectTo(target: BluetoothDevice): Boolean {
        device = target
        publish(LinkState.Connecting)
        closeGatt()
        connectedOk = false
        linkDown = false
        version = 0
        versionRead.set(false)
        val latch = CountDownLatch(1)
        synchronized(connectLock) { connectLatch = latch }
        val connection =
            target.connectGatt(
                appContext,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE,
            )
        if (connection == null) {
            return fail(UiText(R.string.link_error_connect))
        }
        gatt = connection
        val ready = latch.await(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS) && connectedOk
        if (!ready) {
            if (state !is LinkState.Failed) {
                fail(UiText(R.string.link_error_timeout))
            }
            closeGatt()
        }
        return ready
    }

    /** Proves the dongle serves a frame over the live link; see [finishLinked]. */
    private fun proveBond(): Boolean = runCatching { transport.send(Frame.Ping) }.isSuccess

    private fun closeGatt() {
        val connection = gatt
        if (connection != null) {
            runCatching { connection.disconnect() }
            runCatching { connection.close() }
        }
        gatt = null
        rx = null
        control = null
        stateCharacteristic = null
        ready = false
        version = 0
        versionRead.set(false)
        synchronized(stateLock) { lastStatus = null }
    }

    private fun isAuthStatus(status: Int): Boolean =
        status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION ||
            status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION ||
            status == 0x89

    @Suppress("SpreadOperator") // one resource format, not a hot path
    private fun fail(
        error: UiText,
        hint: UiText? = null,
        action: LinkState.FailedAction? = null,
    ): Boolean {
        val cancelledNow = cancelled
        val shown = if (cancelledNow) UiText(R.string.pairing_error_cancelled) else error
        ready = false
        val advice = if (cancelledNow) null else hint
        val offered = if (cancelledNow) null else action
        val text = appContext.getString(shown.id, *shown.args.toTypedArray())
        Log.w(TAG, text)
        LogBus.log(LogLevel.WARN, text)
        publish(LinkState.Failed(shown, advice, offered))
        return false
    }

    /**
     * Aborts a Pair flow that is waiting: the dongle's arm is dropped and the
     * wait wakes at once, so a cancel does not have to run the window clock
     * out. Safe when no flow is running.
     */
    fun cancelPairing() {
        cancelled = true
        disarm()
        synchronized(stateLock) { stateWait?.countDown() }
    }

    private fun publish(next: LinkState) {
        state = next
        onState(next)
    }
}
