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

        /** How long the pairing itself may take once the window is open. */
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

    /** Guards the one version read per connection; the read is best-effort. */
    private val versionRead = AtomicBoolean(false)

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

    /** Whether the RX characteristic was discovered and can be written. */
    fun isLinked(): Boolean = gatt != null && rx != null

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
        val bluetooth = adapter
        if (bluetooth == null) {
            return fail("no Bluetooth adapter")
        }
        if (!bluetooth.isEnabled) {
            return fail("Bluetooth is off")
        }
        val target =
            device ?: run {
                publish(LinkState.Scanning)
                scanForDongle(bluetooth) ?: return fail("no blustroke dongle found; is it powered?")
            }
        if (!connectTo(target)) {
            return false
        }

        if (!pairingSupported(version)) {
            // Old firmware: no pairing characteristic and no arming. It can
            // still dictate if this phone already holds its bond; a probe
            // write is the only way to know.
            return if (proveBond()) {
                publish(LinkState.Linked(version))
                true
            } else {
                fail("the dongle is too old to pair; update its firmware")
            }
        }

        expecting = true
        try {
            val status = synchronized(stateLock) { lastStatus }
            if (status == null) {
                return fail("the dongle did not report its pairing state")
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

    /** The Pair path: arm if needed, then wait out the window and the pairing. */
    private fun pairWith(status: PairingStatus): Boolean =
        when (status) {
            PairingStatus.BONDED -> finishLinked()
            PairingStatus.RESUME -> resumeStoredBond()
            PairingStatus.WINDOW_OPEN -> awaitBond()
            else -> armAndWait()
        }

    /**
     * Asks the dongle to encrypt the live link from the bond both sides hold.
     * The dongle also does this on connect; the command covers a request that
     * was missed and makes the failure observable.
     */
    private fun resumeStoredBond(): Boolean {
        onLog("dongle holds the bond; resuming encryption")
        if (!sendControl(PairingCommand.RESUME)) {
            return fail("the dongle did not accept the resume command")
        }
        val seen = awaitStatus(RESUME_TIMEOUT_MS) { it == PairingStatus.BONDED }
        if (seen == PairingStatus.BONDED) {
            return finishLinked()
        }
        return fail(
            "the stored key did not resume; remove blustroke in Bluetooth settings, " +
                "hold SW1 and tap Pair again",
        )
    }

    /** Arms the window and waits for SW1 to open it. */
    private fun armAndWait(): Boolean {
        onLog("pairing: arming the SW1 window")
        if (!sendControl(PairingCommand.ARM)) {
            return fail("the dongle did not accept the pairing command")
        }
        publish(LinkState.AwaitingWindow)
        val seen =
            awaitStatus(WINDOW_TIMEOUT_MS) {
                it == PairingStatus.WINDOW_OPEN ||
                    it == PairingStatus.BONDED ||
                    it == PairingStatus.PAIRED_NO_BOND ||
                    it == PairingStatus.FOREIGN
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

            PairingStatus.FOREIGN -> {
                publish(LinkState.NeedsPairing(PairingStatus.FOREIGN, version))
                fail("the dongle is paired to another device; hold SW1 for 3 s to clear it")
            }

            else -> {
                fail("the pairing window did not open; hold SW1 and tap Pair again")
            }
        }
    }

    /**
     * Waits for the phone's confirmation to finish. The firmware keeps the
     * window open for 30 s and disconnects when it expires, which arrives
     * here as a dropped link.
     */
    private fun awaitBond(): Boolean {
        publish(LinkState.Pairing)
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
                closeGatt()
                fail(pairingGuidance("the pairing did not complete"))
            }

            else -> {
                closeGatt()
                fail(pairingGuidance("the pairing did not finish"))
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
            closeGatt()
            return fail(pairingGuidance("the dongle did not accept a write after pairing"))
        }
        publish(LinkState.Linked(version))
        return true
    }

    private fun failPairedNoBond(): Boolean {
        closeGatt()
        return fail(
            "the pairing stored no key on the dongle; remove blustroke in Bluetooth settings " +
                "and hold SW1 while tapping Pair again",
        )
    }

    /** Appends the settings step when Android still holds a record to remove. */
    private fun pairingGuidance(message: String): String =
        if (device?.bondState == BluetoothDevice.BOND_BONDED) {
            "$message; remove blustroke in Bluetooth settings, then hold SW1 and tap Pair again"
        } else {
            message
        }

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
                    publish(LinkState.Failed("dongle has no RX characteristic"))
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
            val steady =
                if (status == PairingStatus.BONDED) {
                    LinkState.Linked(version)
                } else {
                    LinkState.NeedsPairing(status, version)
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
                if (linkDown) {
                    return null
                }
                stateWait = latch
            }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining > 0) {
                latch.await(remaining, TimeUnit.MILLISECONDS)
            }
            synchronized(stateLock) { stateWait = null }
            if (SystemClock.elapsedRealtime() >= deadline) {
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
                fail("no BLE scanner on this adapter")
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
            fail("Bluetooth scan permission denied: ${denied.message ?: denied.javaClass.simpleName}")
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
            return fail("connectGatt returned null")
        }
        gatt = connection
        val ready = latch.await(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS) && connectedOk
        if (!ready) {
            if (state !is LinkState.Failed) {
                publish(LinkState.Failed("connection timed out"))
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
        version = 0
        versionRead.set(false)
        synchronized(stateLock) { lastStatus = null }
    }

    private fun isAuthStatus(status: Int): Boolean =
        status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION ||
            status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION ||
            status == 0x89

    private fun fail(message: String): Boolean {
        Log.w(TAG, message)
        LogBus.log(LogLevel.WARN, message)
        publish(LinkState.Failed(message))
        return false
    }

    private fun publish(next: LinkState) {
        state = next
        onState(next)
    }
}
