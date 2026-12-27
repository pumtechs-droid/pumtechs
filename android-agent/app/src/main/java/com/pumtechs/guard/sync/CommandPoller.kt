package com.pumtechs.guard.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.pumtechs.guard.admin.GuardDeviceAdminReceiver
import com.pumtechs.guard.secure.PumGuardSecureStore
import org.json.JSONArray
import org.json.JSONObject

class CommandPoller(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = PumGuardSecureStore.from(applicationContext)
        val deviceId = store.deviceId() ?: return Result.failure()
        return try {
            val response = SupabaseProjectClient.authorizedRequest(
                store, "GET",
                "/rest/v1/commands?device_id=eq.$deviceId&executed=eq.false&select=id,command_type,payload&order=issued_at.asc"
            )
            if (response.status !in 200..299) return if (response.status == 401 || response.status >= 500) Result.retry() else Result.failure()
            val seen = SupabaseProjectClient.authorizedRequest(
                store, "PATCH", "/rest/v1/devices?id=eq.$deviceId",
                JSONObject().put("last_seen_at", java.time.Instant.now().toString())
            )
            if (seen.status !in 200..299) return Result.retry()
            val commands = JSONArray(response.body)
            for (index in 0 until commands.length()) {
                val command = commands.getJSONObject(index)
                if (!execute(command, store)) continue
                if (command.optString("command_type") == "LOCK") {
                    val status = SupabaseProjectClient.authorizedRequest(
                        store, "PATCH", "/rest/v1/devices?id=eq.$deviceId",
                        JSONObject().put("status", "LOCKED")
                    )
                    if (status.status !in 200..299) return Result.retry()
                }
                val ack = SupabaseProjectClient.authorizedRequest(
                    store, "PATCH", "/rest/v1/commands?id=eq.${command.getString("id")}&device_id=eq.$deviceId&executed=eq.false",
                    JSONObject().put("executed", true).put("executed_at", java.time.Instant.now().toString())
                )
                if (ack.status !in 200..299) return Result.retry()
            }
            Result.success()
        } catch (_: Exception) { Result.retry() }
    }

    private fun execute(command: JSONObject, store: PumGuardSecureStore): Boolean {
        return when (command.optString("command_type")) {
        "LOCK" -> {
            val dpm = applicationContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val component = ComponentName(applicationContext, GuardDeviceAdminReceiver::class.java)
            if (!dpm.isAdminActive(component)) false else try {
                dpm.lockNow()
                true
            } catch (_: SecurityException) { false }
        }
        "SOUND_ALARM" -> try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val ringtone = RingtoneManager.getRingtone(applicationContext, uri) ?: return false
            ringtone.play()
            true
        } catch (_: Exception) { false }
        "LOST_MESSAGE" -> {
            val payload = command.optJSONObject("payload")
            val token = payload?.optString("lost_token").orEmpty()
            if (token.matches(Regex("[0-9a-fA-F]{32}"))) {
                val expiresAt = payload?.optString("lost_token_expires_at")?.takeIf { it.isNotBlank() } ?: java.time.Instant.now().plusSeconds(6 * 60 * 60).toString()
                store.setLostToken(token.lowercase(), expiresAt)
                store.setLostMode(true)
                try {
                    androidx.core.content.ContextCompat.startForegroundService(
                        applicationContext,
                        android.content.Intent(applicationContext, com.pumtechs.guard.ble.OfflineMeshService::class.java)
                    )
                } catch (_: Exception) { return false }
            }
            postLostMessage(payload?.optString("message").orEmpty())
        }
        else -> false
    }
    }
    private fun postLostMessage(value: String): Boolean = try {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        val channelId = "pum_guard_owner_commands"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "PUM-GUARD owner actions", NotificationManager.IMPORTANCE_HIGH))
        }
        val message = value.trim().take(240).ifBlank { "This device has been marked lost by its owner." }
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("PUM-GUARD lost-device message")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        manager.notify(4201, notification)
        true
    } catch (_: Exception) { false }
}









