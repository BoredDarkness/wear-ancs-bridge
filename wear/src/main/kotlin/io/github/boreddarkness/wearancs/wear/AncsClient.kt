package io.github.boreddarkness.wearancs.wear

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.boreddarkness.wearancs.protocol.ActionId
import io.github.boreddarkness.wearancs.protocol.AncsError
import io.github.boreddarkness.wearancs.protocol.AncsUuids
import io.github.boreddarkness.wearancs.protocol.AttributeRequest
import io.github.boreddarkness.wearancs.protocol.ControlPointCommands
import io.github.boreddarkness.wearancs.protocol.DataSourceAssembler
import io.github.boreddarkness.wearancs.protocol.DataSourceResponse
import io.github.boreddarkness.wearancs.protocol.EventId
import io.github.boreddarkness.wearancs.protocol.MalformedResponseException
import io.github.boreddarkness.wearancs.protocol.NotificationAttributeId
import io.github.boreddarkness.wearancs.protocol.NotificationSourceEvent
import io.github.boreddarkness.wearancs.protocol.PendingRequest
import java.util.UUID

/**
 * GATT client for the iPhone's ANCS service.
 *
 * All GATT callbacks are re-posted to the main looper, so the queue, the
 * assembler and the event map are only ever touched from one thread.
 */
@SuppressLint("MissingPermission") // Permissions are checked before the service starts.
class AncsClient(
    private val context: Context,
    private val device: BluetoothDevice,
    private val presenter: NotificationPresenter,
    private val onDisconnected: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val queue = GattOperationQueue()
    private val assembler = DataSourceAssembler()

    /** Events waiting for their attributes, keyed by notification UID. */
    private val events = mutableMapOf<Long, NotificationSourceEvent>()

    private var gatt: BluetoothGatt? = null
    private var controlPoint: BluetoothGattCharacteristic? = null
    private var subscriptions = 0
    private var skippedPreExisting = 0

    fun connect() {
        BridgeState.log("Opening GATT client to ${device.address}")
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun close() {
        queue.clear()
        assembler.reset()
        events.clear()
        gatt?.close()
        gatt = null
    }

    /** Called by the service when bonding finishes: ANCS is only visible to bonded devices. */
    fun onBonded() {
        if (subscriptions < 2) {
            BridgeState.log("Bonded, discovering services again")
            gatt?.discoverServices()
        }
    }

    fun performAction(uid: Long, action: ActionId) {
        BridgeState.log("Action $action for #$uid")
        writeControlPoint(ControlPointCommands.performNotificationAction(uid, action), expected = null)
    }

    // region GATT callbacks (binder thread → main thread)

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            handler.post { handleConnectionState(gatt, status, newState) }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            handler.post {
                BridgeState.log("MTU $mtu")
                gatt.discoverServices()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            handler.post { handleServicesDiscovered(gatt, status) }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            handler.post { handleSubscribed(descriptor, status) }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            handler.post { handleControlPointWritten(status) }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            val copy = value.copyOf()
            handler.post { handleValue(characteristic.uuid, copy) }
        }
    }

    // endregion

    private fun handleConnectionState(gatt: BluetoothGatt, status: Int, newState: Int) {
        when (newState) {
            BluetoothProfile.STATE_CONNECTED -> {
                BridgeState.log("GATT client connected")
                // A larger MTU means fewer Data Source fragments. Discovery continues in onMtuChanged.
                if (!gatt.requestMtu(DESIRED_MTU)) gatt.discoverServices()
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                BridgeState.log("GATT client disconnected (status $status)")
                close()
                presenter.cancelAll()
                onDisconnected()
            }
        }
    }

    private fun handleServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        val service = gatt.getService(UUID.fromString(AncsUuids.SERVICE))
        if (status != BluetoothGatt.GATT_SUCCESS || service == null) {
            BridgeState.log("ANCS not found (status $status). Waiting for bonding…")
            if (device.bondState == BluetoothDevice.BOND_NONE) {
                BridgeState.setStatus(BridgeState.Status.BONDING)
                device.createBond()
            }
            return
        }

        val notificationSource = service.getCharacteristic(UUID.fromString(AncsUuids.NOTIFICATION_SOURCE))
        val dataSource = service.getCharacteristic(UUID.fromString(AncsUuids.DATA_SOURCE))
        controlPoint = service.getCharacteristic(UUID.fromString(AncsUuids.CONTROL_POINT))
        if (notificationSource == null || dataSource == null || controlPoint == null) {
            BridgeState.log("ANCS service is incomplete")
            BridgeState.setStatus(BridgeState.Status.ERROR)
            return
        }

        BridgeState.log("ANCS found, subscribing")
        subscriptions = 0
        // The spec recommends subscribing to Data Source first, so no response is ever missed.
        subscribe(gatt, dataSource)
        subscribe(gatt, notificationSource)
    }

    private fun subscribe(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        gatt.setCharacteristicNotification(characteristic, true)
        val cccd = characteristic.getDescriptor(CCCD_UUID) ?: return
        queue.enqueue {
            gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        }
    }

    private fun handleSubscribed(descriptor: BluetoothGattDescriptor, status: Int) {
        val name = shortName(descriptor.characteristic.uuid)
        when (status) {
            BluetoothGatt.GATT_SUCCESS -> {
                subscriptions++
                BridgeState.log("Subscribed to $name")
                if (subscriptions == 2) BridgeState.setStatus(BridgeState.Status.READY)
                queue.onComplete()
            }
            BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION, BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION -> {
                // Not bonded yet. onBonded() restarts discovery and subscriptions.
                BridgeState.log("$name needs pairing (status $status)")
                BridgeState.setStatus(BridgeState.Status.BONDING)
                queue.clear()
                if (device.bondState == BluetoothDevice.BOND_NONE) device.createBond()
            }
            else -> {
                BridgeState.log("Subscribing to $name failed (status $status)")
                queue.onComplete()
            }
        }
    }

    private var lastWriteExpected: PendingRequest? = null

    private fun writeControlPoint(command: ByteArray, expected: PendingRequest?) {
        queue.enqueue {
            val gatt = gatt ?: return@enqueue false
            val characteristic = controlPoint ?: return@enqueue false
            val started = gatt.writeCharacteristic(
                characteristic,
                command,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            ) == BluetoothStatusCodes.SUCCESS
            if (started && expected != null) assembler.expect(expected)
            lastWriteExpected = if (started) expected else null
            started
        }
    }

    private fun handleControlPointWritten(status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            val error = AncsError.from(status)?.name ?: "status $status"
            BridgeState.log("Control Point rejected: $error")
            // No response will come for this command.
            lastWriteExpected?.let { assembler.cancel(it) }
        }
        lastWriteExpected = null
        queue.onComplete()
    }

    private fun handleValue(uuid: UUID, value: ByteArray) {
        when (uuid) {
            NOTIFICATION_SOURCE_UUID -> handleEvent(value)
            DATA_SOURCE_UUID -> handleData(value)
        }
    }

    private fun handleEvent(value: ByteArray) {
        val event = NotificationSourceEvent.parse(value) ?: run {
            BridgeState.log("Ignored malformed event (${value.size} bytes)")
            return
        }
        when (event.eventId) {
            EventId.REMOVED -> {
                events.remove(event.notificationUid)
                presenter.cancel(event.notificationUid)
            }
            EventId.ADDED, EventId.MODIFIED -> {
                // On connect the iPhone replays everything in Notification Center; skip those for now.
                if (event.isPreExisting) {
                    if (++skippedPreExisting % 10 == 1) BridgeState.log("Skipping pre-existing notifications…")
                    return
                }
                events[event.notificationUid] = event
                val attributes = REQUESTED_ATTRIBUTES.map { AttributeRequest(it.first, it.second) }
                writeControlPoint(
                    ControlPointCommands.getNotificationAttributes(event.notificationUid, attributes),
                    PendingRequest.NotificationAttributes(event.notificationUid, attributes.map { it.id }),
                )
            }
        }
    }

    private fun handleData(value: ByteArray) {
        val responses = try {
            assembler.onFragment(value)
        } catch (e: MalformedResponseException) {
            BridgeState.log("Malformed Data Source response: ${e.message}")
            return
        }
        for (response in responses) {
            if (response !is DataSourceResponse.NotificationAttributes) continue
            val event = events.remove(response.notificationUid) ?: continue
            presenter.show(event, response.attributes)
            BridgeState.log("Notification #${event.notificationUid} from ${response.attributes[NotificationAttributeId.APP_IDENTIFIER]}")
        }
    }

    private fun shortName(uuid: UUID): String = when (uuid) {
        NOTIFICATION_SOURCE_UUID -> "Notification Source"
        DATA_SOURCE_UUID -> "Data Source"
        else -> uuid.toString()
    }

    private companion object {
        const val DESIRED_MTU = 185
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val NOTIFICATION_SOURCE_UUID: UUID = UUID.fromString(AncsUuids.NOTIFICATION_SOURCE)
        val DATA_SOURCE_UUID: UUID = UUID.fromString(AncsUuids.DATA_SOURCE)

        /** Attribute + max length (ignored for attributes without a length). */
        val REQUESTED_ATTRIBUTES = listOf(
            NotificationAttributeId.APP_IDENTIFIER to AttributeRequest.DEFAULT_MAX_LENGTH,
            NotificationAttributeId.TITLE to 64,
            NotificationAttributeId.MESSAGE to 512,
            NotificationAttributeId.POSITIVE_ACTION_LABEL to AttributeRequest.DEFAULT_MAX_LENGTH,
            NotificationAttributeId.NEGATIVE_ACTION_LABEL to AttributeRequest.DEFAULT_MAX_LENGTH,
        )
    }
}
