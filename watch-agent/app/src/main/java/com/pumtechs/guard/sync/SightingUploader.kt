package com.pumtechs.guard.sync

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.android.gms.location.LocationServices
import com.pumtechs.guard.secure.PumGuardSecureStore
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import kotlin.coroutines.resume

class SightingUploader(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val store = PumGuardSecureStore.from(applicationContext)
        val deviceId = store.deviceId() ?: return Result.failure()
        if (store.accessToken().isNullOrBlank() || store.apiKey().isNullOrBlank()) return Result.retry()
        val location = getLastLocation() ?: return Result.retry()
        val battery = applicationContext.registerReceiver(
            null, IntentFilterCompat.batteryChanged()
        )?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)?.coerceIn(0, 100)
            ?.takeIf { it >= 0 }
        val token = inputData.getString("lost_token")
        val rssi = inputData.getInt("rssi", 0)
        val body = if (token.isNullOrBlank()) {
            JSONObject().put("device_id", deviceId)
                .put("reporter_device_id", deviceId)
                .put("reporter_type", "SELF_ONLINE")
                .put("latitude", location.latitude)
                .put("longitude", location.longitude)
                .put("accuracy_meters", location.accuracy)
                .put("battery_level", battery)
        } else {
            JSONObject().put("reporter_device_id", deviceId)
                .put("lost_token", token)
                .put("latitude", location.latitude)
                .put("longitude", location.longitude)
                .put("accuracy_meters", location.accuracy)
                .put("rssi", rssi)
        }
        val path = if (token.isNullOrBlank()) "/rest/v1/sightings" else "/functions/v1/relay-sighting"
        return try {
            val response = SupabaseProjectClient.authorizedRequest(
                store, "POST", path, body
            )
            when (response.status) {
                in 200..299 -> Result.success()
                401, 408, 429, in 500..599 -> Result.retry()
                else -> Result.failure()
            }
        } catch (_: Exception) { Result.retry() }
    }

    @SuppressLint("MissingPermission")
    private suspend fun getLastLocation() = suspendCancellableCoroutine<android.location.Location?> { continuation ->
        val client = LocationServices.getFusedLocationProviderClient(applicationContext)
        client.lastLocation.addOnSuccessListener { location ->
            if (continuation.isActive) continuation.resume(location)
        }.addOnFailureListener { if (continuation.isActive) continuation.resume(null) }
    }
}

private object IntentFilterCompat {
    fun batteryChanged() = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
}
