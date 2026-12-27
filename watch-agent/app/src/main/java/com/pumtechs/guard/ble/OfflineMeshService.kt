package com.pumtechs.guard.ble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.pumtechs.guard.secure.PumGuardSecureStore
import com.pumtechs.guard.sync.SightingUploader
import java.time.Instant
import java.util.UUID

class OfflineMeshService : Service() {
    companion object {
        val PUM_MESH_UUID: ParcelUuid = ParcelUuid(UUID.fromString("0000FE9F-0000-1000-8000-00805F9B34FB"))
        private const val CHANNEL_ID = "pum_guard_mesh"
    }
    private var advertiser: android.bluetooth.le.BluetoothLeAdvertiser? = null
    private var scanner: android.bluetooth.le.BluetoothLeScanner? = null
    private var activeAdvertiseCallback: AdvertiseCallback? = null
    private var activeScanCallback: ScanCallback? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopAdvertisement = Runnable {
        activeAdvertiseCallback?.let { runCatching { advertiser?.stopAdvertising(it) } }
        activeAdvertiseCallback = null
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(1001, Notification.Builder(this, CHANNEL_ID).apply {
            setContentTitle("PUM-GUARD recovery protection")
            setContentText("Owner-enabled BLE recovery is active")
            setSmallIcon(android.R.drawable.ic_lock_lock)
            setOngoing(true)
        }.build())
        stopRadio()
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            ?: return START_NOT_STICKY
        advertiser = adapter.bluetoothLeAdvertiser
        scanner = adapter.bluetoothLeScanner
        val secureStore = PumGuardSecureStore.from(this)

        val token = secureStore.lostToken()
        val expiresAt = secureStore.lostTokenExpiresAt()
            ?.let { runCatching { Instant.parse(it) }.getOrNull() }
        if (secureStore.isLostMode() && token != null &&
            token.matches(Regex("[0-9a-fA-F]{32}")) && expiresAt != null && expiresAt.isAfter(Instant.now())
        ) {
            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
                .setConnectable(false).build()
            val data = AdvertiseData.Builder()
                .addServiceUuid(PUM_MESH_UUID)
                .addServiceData(PUM_MESH_UUID, token.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
                .setIncludeDeviceName(false).build()
            activeAdvertiseCallback = object : AdvertiseCallback() {
                override fun onStartFailure(errorCode: Int) { stopSelf() }
            }
            advertiser?.startAdvertising(settings, data, activeAdvertiseCallback)
            val remaining = (expiresAt.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0L)
            mainHandler.postDelayed(stopAdvertisement, remaining)
        }

        val filter = ScanFilter.Builder().setServiceUuid(PUM_MESH_UUID).build()
        val scanSettings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
        activeScanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val bytes = result.scanRecord?.getServiceData(PUM_MESH_UUID) ?: return
                if (bytes.size != 16) return
                val lostToken = bytes.joinToString("") { "%02x".format(it) }
                val request = OneTimeWorkRequestBuilder<SightingUploader>()
                    .setInputData(workDataOf("lost_token" to lostToken, "rssi" to result.rssi))
                    .build()
                WorkManager.getInstance(this@OfflineMeshService)
                    .enqueueUniqueWork("pum-relay-$lostToken", ExistingWorkPolicy.KEEP, request)
            }
        }
        scanner?.startScan(listOf(filter), scanSettings, activeScanCallback)
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun stopRadio() {
        mainHandler.removeCallbacks(stopAdvertisement)
        activeAdvertiseCallback?.let { runCatching { advertiser?.stopAdvertising(it) } }
        activeScanCallback?.let { runCatching { scanner?.stopScan(it) } }
        activeAdvertiseCallback = null
        activeScanCallback = null
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "PUM-GUARD recovery mesh", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onDestroy() { stopRadio(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
