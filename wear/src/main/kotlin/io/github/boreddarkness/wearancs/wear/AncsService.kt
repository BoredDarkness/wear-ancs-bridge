package io.github.boreddarkness.wearancs.wear

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.app.NotificationCompat
import io.github.boreddarkness.wearancs.protocol.ActionId
import io.github.boreddarkness.wearancs.protocol.AncsUuids

/**
 * Foreground service that makes the watch discoverable to the iPhone and keeps the ANCS link alive.
 *
 * Roles: on the link layer the watch is a *peripheral* (it advertises, the iPhone connects),
 * but for GATT it is a *client* of the iPhone's ANCS server. The (empty) GATT server is only
 * opened to learn when the iPhone connects; [AncsClient] then talks to ANCS over the same link.
 */
@SuppressLint("MissingPermission") // MainActivity requests permissions before starting the service.
class AncsService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var presenter: NotificationPresenter

    private var advertiser: BluetoothLeAdvertiser? = null
    private var gattServer: BluetoothGattServer? = null
    private var client: AncsClient? = null
    private var advertising = false

    override fun onCreate() {
        super.onCreate()
        presenter = NotificationPresenter(this)
        startForeground(
            FOREGROUND_ID,
            foregroundNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        registerReceiver(bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
        startPeripheral()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_PERFORM -> {
                val uid = intent.getLongExtra(EXTRA_UID, -1)
                val action = ActionId.entries.firstOrNull { it.code == intent.getIntExtra(EXTRA_ACTION, -1) }
                if (uid >= 0 && action != null) {
                    client?.performAction(uid, action) ?: BridgeState.log("Action ignored: iPhone not connected")
                    presenter.cancel(uid)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopAdvertising()
        client?.close()
        client = null
        gattServer?.close()
        gattServer = null
        presenter.cancelAll()
        unregisterReceiver(bondReceiver)
        BridgeState.setStatus(BridgeState.Status.STOPPED)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startPeripheral() {
        val manager = getSystemService(BluetoothManager::class.java)
        val adapter = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            fail("Bluetooth is off")
            return
        }
        advertiser = adapter.bluetoothLeAdvertiser ?: run {
            fail("This watch can't advertise over BLE")
            return
        }
        gattServer = manager.openGattServer(this, serverCallback) ?: run {
            fail("Couldn't open GATT server")
            return
        }
        startAdvertising()
    }

    private fun startAdvertising() {
        if (advertising) return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        // Solicitation of ANCS (16 bytes) makes the iPhone list us in Settings → Bluetooth.
        val data = AdvertiseData.Builder()
            .addServiceSolicitationUuid(ParcelUuid.fromString(AncsUuids.SERVICE))
            .build()
        // The name doesn't fit next to a 128-bit UUID in 31 bytes, so it goes into the scan response.
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()
        // Marked before the async result so a second call can't start a duplicate advertiser.
        advertising = true
        advertiser?.startAdvertising(settings, data, scanResponse, advertiseCallback)
    }

    private fun stopAdvertising() {
        if (!advertising) return
        advertiser?.stopAdvertising(advertiseCallback)
        advertising = false
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) {
            BridgeState.setStatus(BridgeState.Status.ADVERTISING)
            BridgeState.log("Advertising. On iPhone: Settings → Bluetooth → pick this watch")
        }

        override fun onStartFailure(errorCode: Int) {
            advertising = false
            val reason = when (errorCode) {
                ADVERTISE_FAILED_DATA_TOO_LARGE -> "data too large (device name too long?)"
                ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "too many advertisers"
                ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "not supported"
                ADVERTISE_FAILED_ALREADY_STARTED -> "already started"
                else -> "error $errorCode"
            }
            fail("Advertising failed: $reason")
        }
    }

    private val serverCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            handler.post { handleLink(device, newState) }
        }
    }

    private fun handleLink(device: BluetoothDevice, newState: Int) {
        when (newState) {
            BluetoothProfile.STATE_CONNECTED -> {
                if (client != null) return
                BridgeState.log("iPhone connected: ${device.address}")
                BridgeState.setStatus(BridgeState.Status.CONNECTED)
                stopAdvertising()
                client = AncsClient(this, device, presenter, onDisconnected = ::onClientDisconnected)
                    .also { it.connect() }
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                BridgeState.log("Link to ${device.address} closed")
                onClientDisconnected()
            }
        }
    }

    private fun onClientDisconnected() {
        if (client == null && advertising) return
        client?.close()
        client = null
        BridgeState.setStatus(BridgeState.Status.ADVERTISING)
        startAdvertising()
    }

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
            when (state) {
                BluetoothDevice.BOND_BONDING -> BridgeState.log("Pairing…")
                BluetoothDevice.BOND_BONDED -> client?.onBonded()
                BluetoothDevice.BOND_NONE -> BridgeState.log("Not paired")
            }
        }
    }

    private fun fail(message: String) {
        BridgeState.log(message)
        BridgeState.setStatus(BridgeState.Status.ERROR)
    }

    private fun foregroundNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(SERVICE_CHANNEL_ID, "Bridge status", NotificationManager.IMPORTANCE_LOW),
        )
        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Connected to iPhone notifications")
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "io.github.boreddarkness.wearancs.STOP"
        const val ACTION_PERFORM = "io.github.boreddarkness.wearancs.PERFORM"
        const val EXTRA_UID = "uid"
        const val EXTRA_ACTION = "action"

        private const val FOREGROUND_ID = 1
        private const val SERVICE_CHANNEL_ID = "service"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, AncsService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AncsService::class.java))
        }
    }
}
