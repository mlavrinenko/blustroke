package com.blustroke.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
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

/** The GAP name the dongle advertises; Android keeps it in the bond record. */
const val DONGLE_NAME = "blustroke"

/**
 * Whether Android holds a bond to the dongle, independent of any live link.
 * The bond record keeps the GAP name, so no address is persisted; a denied
 * permission, an off adapter or a nameless record all read as no bond.
 */
@SuppressLint("MissingPermission")
fun hasDongleBond(context: Context): Boolean {
    val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = manager?.adapter ?: return false
    return runCatching { adapter.bondedDevices.orEmpty().any { it.name == DONGLE_NAME } }.getOrDefault(false)
}

/**
 * The BLE central to the dongle.
 *
 * Scans for [SERVICE_UUID], connects with autoConnect off, discovers the RX
 * characteristic and writes encoded frames through [FrameTransport], which
 * blocks on each write-with-response so the payloads arrive in order. An
 * unbonded peer runs the SW1 pairing flow before [connect] returns; a write
 * later refused for lack of a bond still pairs and retries once.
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

        /** How long to let the OS and the held SW1 finish pairing. */
        const val BOND_TIMEOUT_MS = 45_000L

        /** How often the wait re-asks for the bond while SW1 is held. */
        const val BOND_RETRY_MS = 2_500L

        /**
         * How long `BOND_BONDING` may last before the stack is declared
         * wedged. A healthy pairing completes in a couple of seconds.
         */
        const val BOND_STUCK_MS = 20_000L

        /**
         * Head start before the first `createBond()`: the OS dialog and the
         * SMP exchange start immediately with it, so the button must already
         * be down for the dongle to store anything.
         */
        const val PAIR_LEAD_MS = 6_000L

        val SERVICE_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e1")
        val RX_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e2")
        val VERSION_UUID: UUID = UUID.fromString("b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e3")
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

    /** Whether the connected peer is bonded; false when not connected. */
    val isBonded: Boolean
        get() = device?.bondState == BluetoothDevice.BOND_BONDED

    /** Whether the RX characteristic was discovered and can be written. */
    fun isLinked(): Boolean = gatt != null && rx != null

    /** The protocol version read on this connection; 0 until it is known. */
    val protocolVersion: Int
        get() = version

    /**
     * Scans for the dongle and connects to it, blocking until the link is
     * ready to write or the attempt fails. Pairing stays lazy: an unbonded
     * link is returned and the first refused write pairs. Use
     * [connectPairing] to finish the bond before this returns.
     */
    fun connect(): Boolean = connect(ensureBond = false)

    /**
     * Like [connect], but a peer the phone has no bond to runs the SW1 pairing
     * flow before this returns, so "Pair now" completes the bond on its own
     * instead of waiting for a send to be refused.
     */
    fun connectPairing(): Boolean = connect(ensureBond = true)

    private fun connect(ensureBond: Boolean): Boolean {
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
        return !ensureBond || ensureBonded()
    }

    /** Encodes [frame] and writes it, pairing and retrying once if refused. */
    override fun send(frame: Frame) {
        if (!isLinked()) {
            throw IOException("not linked to the dongle")
        }
        try {
            transport.send(frame)
        } catch (refused: AuthRequiredException) {
            onLog("write refused; pairing window may be closed")
            if (device?.bondState == BluetoothDevice.BOND_BONDED) {
                // The OS still holds a bond the dongle just refused, so the two
                // sides disagree. `createBond()` is a no-op on an already-bonded
                // device, so retrying cannot repair it. Say so and stop instead
                // of looping with a false "Bonded".
                fail(
                    "bond is stale: forget the dongle in Bluetooth settings, " +
                        "then hold SW1 and pair again",
                )
                closeGatt()
                throw refused
            }
            if (!requestPairing()) {
                throw refused
            }
            transport.send(frame)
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
     * so a forget never triggers the pairing retry.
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
        val status =
            synchronized(writeLock) {
                writeLatch = null
                writeStatus
            }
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
                        }
                        version = 0
                        connectedOk = false
                        synchronized(connectLock) { connectLatch?.countDown() }
                        if (state is LinkState.Linked || state is LinkState.Connecting) {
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
                val versionCharacteristic = service.getCharacteristic(VERSION_UUID)
                if (versionCharacteristic == null) {
                    // Old firmware: no version characteristic at all.
                    version = 0
                    finishLink(connection)
                    return
                }
                @Suppress("DEPRECATION")
                val started = connection.readCharacteristic(versionCharacteristic)
                if (!started) {
                    onLog("version read did not start")
                    version = 0
                    finishLink(connection)
                }
            }

            override fun onCharacteristicRead(
                connection: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                @Suppress("DEPRECATION")
                completeVersionRead(connection, characteristic, status, characteristic.value)
            }

            override fun onCharacteristicRead(
                connection: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                completeVersionRead(connection, characteristic, status, value)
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
     * Records the version read once per connection and completes the link.
     *
     * Absent, short or undecodable counts as version 0, so an unreadable
     * characteristic never blocks the link or throws.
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
        finishLink(connection)
    }

    /** Publishes the linked state with the read version and releases the connect wait. */
    private fun finishLink(connection: BluetoothGatt) {
        connectedOk = true
        publish(
            LinkState.Linked(
                bonded = connection.device.bondState == BluetoothDevice.BOND_BONDED,
                protocolVersion = version,
            ),
        )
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

    /**
     * Finishes link security after a ready connection: a peer the phone has no
     * bond to is run through [requestPairing] before `connect` returns, so
     * "Pair now" pairs on its own instead of leaving an unencrypted link whose
     * first write is refused.
     */
    private fun ensureBonded(): Boolean {
        val target = device ?: return false
        if (target.bondState == BluetoothDevice.BOND_BONDED) {
            return true
        }
        return requestPairing()
    }

    /**
     * Runs the pairing window: the dongle is bondable only while SW1 is held,
     * so ask the OS to bond, wait for the held button, and reconnect. The app
     * is the only initiator: the firmware's pairing window only flips
     * `bondable` and never sends a security request while the button is down,
     * so Android shows one pairing dialog, not two.
     */
    private fun requestPairing(): Boolean {
        val target = device ?: return false
        onLog("pairing required; hold SW1 (OS bond state ${target.bondState})")
        publish(LinkState.Pairing("Hold the dongle's button (SW1); pairing starts in a few seconds"))
        // The OS dialog and the SMP exchange start the moment `createBond()`
        // is called, so a user who taps Pair first and reaches for the button
        // second completes the pairing with the window closed: Android stores
        // the key it derived, the dongle stores nothing. Give the press a
        // head start; `awaitBond`'s retries cover a slow finger.
        SystemClock.sleep(PAIR_LEAD_MS)
        if (target.bondState != BluetoothDevice.BOND_BONDED) {
            target.createBond()
        }
        if (!awaitBond(target)) {
            publish(LinkState.Failed("pairing not complete; hold SW1 and retry"))
            return false
        }
        // The successful attempt may have been a retry, and a pairing that
        // completed outside the window drops the link the caller connected on,
        // so prove on a fresh connection: the dongle requests security for a
        // stored bond, and the Ping is served only once it is encrypted.
        onLog("bonded; reconnecting")
        if (!connectTo(target)) {
            return false
        }
        if (!proveBond()) {
            // The OS bond record can lie: a pairing that completed outside the
            // SW1 window stores nothing on the dongle, and only a write shows
            // it. The record cannot be removed from here, so point at the
            // system screen and the button.
            closeGatt()
            publish(
                LinkState.Failed(
                    "the dongle stored no bond; forget it in Bluetooth settings, hold SW1 and pair again",
                ),
            )
            return false
        }
        return true
    }

    /**
     * Proves the dongle serves a frame over the live link: the firmware takes
     * a write only from a peer it has bonded and encrypted, so a `Ping` is a
     * cheap authenticated round trip. Android's bond record alone can be
     * ahead of the dongle's store, which is the case this catches.
     */
    private fun proveBond(): Boolean = runCatching { transport.send(Frame.Ping) }.isSuccess

    /**
     * Waits for the OS to record a bond, re-asking every [BOND_RETRY_MS] while
     * the user holds SW1: the dongle's window is a physical button that may go
     * down after the first `createBond()` lands, and a retry inside the held
     * window is what makes one Pair tap work instead of demanding that the
     * button already be down. A `BOND_BONDING` state is left alone, since a
     * second request while the stack is pairing is a no-op — but one that
     * outlives [BOND_STUCK_MS] is Android's bond machine wedged (seen after a
     * pairing completed outside the window), which no retry can clear.
     */
    private fun awaitBond(target: BluetoothDevice): Boolean {
        val deadline = SystemClock.elapsedRealtime() + BOND_TIMEOUT_MS
        var nextAttempt = SystemClock.elapsedRealtime() + BOND_RETRY_MS
        var bondingSince = 0L
        while (SystemClock.elapsedRealtime() < deadline) {
            val state = target.bondState
            if (state == BluetoothDevice.BOND_BONDED) {
                return true
            }
            if (state == BluetoothDevice.BOND_BONDING) {
                if (bondingSince == 0L) {
                    bondingSince = SystemClock.elapsedRealtime()
                } else if (SystemClock.elapsedRealtime() - bondingSince >= BOND_STUCK_MS) {
                    publish(
                        LinkState.Failed(
                            "Bluetooth is stuck bonding; turn Bluetooth off and on, then hold SW1 and pair again",
                        ),
                    )
                    return false
                }
            } else {
                bondingSince = 0L
            }
            if (SystemClock.elapsedRealtime() >= nextAttempt) {
                nextAttempt = SystemClock.elapsedRealtime() + BOND_RETRY_MS
                if (state == BluetoothDevice.BOND_NONE && !target.createBond()) {
                    onLog("the OS did not start a bond; is another pairing running?")
                }
            }
            SystemClock.sleep(200)
        }
        return false
    }

    private fun closeGatt() {
        val connection = gatt ?: return
        runCatching { connection.disconnect() }
        runCatching { connection.close() }
        gatt = null
        rx = null
        version = 0
        versionRead.set(false)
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
