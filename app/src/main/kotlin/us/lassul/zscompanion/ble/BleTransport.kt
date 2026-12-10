package us.lassul.zscompanion.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_INDICATE
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_NOTIFY
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_WRITE
import android.bluetooth.BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import us.lassul.zscompanion.TAG

private fun uuid16(short: String) = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")

private val CCCD = uuid16("2902")

/**
 * Serial-over-BLE services of common ELM327 adapters and their
 * characteristics, as in AndrOBD's BleCommService. Which one notifies and
 * which one is written is decided by the characteristic properties.
 */
private val SERIAL_SERVICES: Map<UUID, List<UUID>> = mapOf(
    // Vgate iCar Pro / Vlink.
    uuid16("18f0") to listOf(uuid16("2af0"), uuid16("2af1")),
    // HM-10 / CC254x: one characteristic for both directions.
    uuid16("ffe0") to listOf(uuid16("ffe1")),
    uuid16("fff0") to listOf(uuid16("fff1"), uuid16("fff2")),
    // Nordic UART.
    UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e") to listOf(
        UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
        UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
    ),
    // Microchip transparent UART.
    UUID.fromString("49535343-fe7d-4ae5-8fa9-9fafd205e455") to listOf(
        UUID.fromString("49535343-1e4d-4bd9-ba61-23c647249616"),
        UUID.fromString("49535343-8841-43f4-a8d4-ecbe34729bb3"),
    ),
    // Telit TIO.
    uuid16("fefb") to listOf(
        UUID.fromString("00000001-0000-1000-8000-008025000000"),
        UUID.fromString("00000002-0000-1000-8000-008025000000"),
    ),
)

private class SerialChars(val notify: BluetoothGattCharacteristic, val write: BluetoothGattCharacteristic)

private fun findSerial(services: List<BluetoothGattService>): SerialChars? {
    for (service in services) {
        val chars = SERIAL_SERVICES[service.uuid]?.mapNotNull { service.getCharacteristic(it) } ?: continue
        val notify = chars.firstOrNull { it.properties and (PROPERTY_NOTIFY or PROPERTY_INDICATE) != 0 }
        val write = chars.lastOrNull { it.properties and (PROPERTY_WRITE or PROPERTY_WRITE_NO_RESPONSE) != 0 }
        if (notify != null && write != null) return SerialChars(notify, write)
    }
    return null
}

/**
 * GATT link to a BLE ELM327 adapter. [connect] returns once notifications
 * are enabled; a disconnect closes [incoming]. Callers need
 * BLUETOOTH_CONNECT.
 */
@SuppressLint("MissingPermission")
class BleTransport private constructor() : Transport {
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)

    private lateinit var gatt: BluetoothGatt
    private lateinit var writeChar: BluetoothGattCharacteristic
    private val ready = CompletableDeferred<Unit>()
    private val writeLock = Mutex()

    @Volatile
    private var writeDone: CompletableDeferred<Int>? = null

    private fun fail(reason: String) {
        Log.w(TAG, "BLE: $reason")
        val e = IOException(reason)
        ready.completeExceptionally(e)
        writeDone?.completeExceptionally(e)
        incoming.close()
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                Log.i(TAG, "BLE: connected, discovering services")
                if (!g.discoverServices()) fail("service discovery did not start")
            } else {
                fail("disconnected (status $status, state $newState)")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return fail("service discovery failed ($status)")
            val serial = findSerial(g.services)
                ?: return fail("no serial service in ${g.services.map { it.uuid }}")
            Log.i(TAG, "BLE: notify ${serial.notify.uuid}, write ${serial.write.uuid}")
            writeChar = serial.write
            if (!g.setCharacteristicNotification(serial.notify, true)) return fail("cannot enable notifications")
            val cccd = serial.notify.getDescriptor(CCCD) ?: return run { ready.complete(Unit) }
            val value = if (serial.notify.properties and PROPERTY_NOTIFY != 0) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            }
            val started = if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
            if (!started) fail("cannot write CCCD")
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) ready.complete(Unit) else fail("CCCD write failed ($status)")
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeDone?.complete(status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            incoming.trySend(value.copyOf())
        }

        @Deprecated("Used below API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) incoming.trySend(c.value.copyOf())
        }
    }

    override suspend fun write(data: ByteArray) = writeLock.withLock {
        if (incoming.isClosedForSend) throw IOException("not connected")
        val done = CompletableDeferred<Int>()
        writeDone = done
        val type = if (writeChar.properties and PROPERTY_WRITE_NO_RESPONSE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        val started = if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeCharacteristic(writeChar, data, type) == BluetoothStatusCodes.SUCCESS
        } else {
            writeChar.writeType = type
            @Suppress("DEPRECATION")
            writeChar.value = data
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(writeChar)
        }
        if (!started) throw IOException("write did not start")
        val status = withTimeoutOrNull(WRITE_TIMEOUT_MS) { done.await() } ?: throw IOException("write not confirmed")
        if (status != BluetoothGatt.GATT_SUCCESS) throw IOException("write failed ($status)")
    }

    override fun close() {
        incoming.close()
        if (::gatt.isInitialized) {
            gatt.disconnect()
            gatt.close()
        }
    }

    companion object {
        private const val SCAN_TIMEOUT_MS = 10_000L
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val WRITE_TIMEOUT_MS = 2_000L

        /** Connects to the adapter at [address]; throws [IOException] on failure. */
        suspend fun connect(context: Context, address: String): BleTransport {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: throw IOException("no Bluetooth")
            if (!adapter.isEnabled) throw IOException("Bluetooth is off")
            val device = find(adapter, address)
            val t = BleTransport()
            Log.i(TAG, "BLE: connecting to $address")
            t.gatt = device.connectGatt(context, false, t.callback, BluetoothDevice.TRANSPORT_LE)
                ?: throw IOException("connectGatt failed")
            try {
                withTimeoutOrNull(CONNECT_TIMEOUT_MS) { t.ready.await() } ?: throw IOException("connect timeout")
            } catch (e: Exception) {
                t.close()
                throw e
            }
            return t
        }

        /**
         * Scans for [address] and returns the device as seen in the scan. BLE-only
         * adapters (Vgate "IOS-Vlink") use a random static address; on the box a
         * direct connect only succeeds after the stack saw the adapter in a scan
         * (measured: endless connect timeouts after a reboot, also with
         * getRemoteLeDevice(ADDRESS_TYPE_RANDOM); one scan and it connected).
         */
        private suspend fun find(adapter: BluetoothAdapter, address: String): BluetoothDevice {
            val scanner = adapter.bluetoothLeScanner ?: throw IOException("no BLE scanner")
            val found = CompletableDeferred<BluetoothDevice>()
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    found.complete(result.device)
                }

                override fun onScanFailed(errorCode: Int) {
                    found.completeExceptionally(IOException("scan failed ($errorCode)"))
                }
            }
            val filter = ScanFilter.Builder().setDeviceAddress(address).build()
            val scanSettings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(listOf(filter), scanSettings, callback)
            try {
                return withTimeoutOrNull(SCAN_TIMEOUT_MS) { found.await() }
                    ?: throw IOException("adapter not found (asleep or unplugged?)")
            } finally {
                scanner.stopScan(callback)
            }
        }
    }
}
