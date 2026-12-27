package com.pumtechs.guard.sync

import com.pumtechs.guard.secure.PumGuardSecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object SupabaseProjectClient {
    data class Response(val status: Int, val body: String)

    suspend fun signIn(apiUrl: String, anonKey: String, email: String, password: String, store: PumGuardSecureStore): String = withContext(Dispatchers.IO) {
        val response = request("POST", "${apiUrl.trimEnd('/')}/auth/v1/token?grant_type=password", anonKey,
            body = JSONObject().put("email", email).put("password", password))
        if (response.status !in 200..299) error("Sign-in failed (${response.status}): ${safeMessage(response.body)}")
        val json = JSONObject(response.body)
        val access = json.optString("access_token")
        if (access.isBlank()) error("Supabase did not return a session. Check email confirmation settings.")
        store.setSession(access, json.optString("refresh_token").takeIf { it.isNotBlank() })
        "Signed in"
    }

    suspend fun signUp(apiUrl: String, anonKey: String, email: String, password: String): String = withContext(Dispatchers.IO) {
        val response = request("POST", "${apiUrl.trimEnd('/')}/auth/v1/signup", anonKey,
            body = JSONObject().put("email", email).put("password", password))
        if (response.status !in 200..299) error("Account creation failed (${response.status}): ${safeMessage(response.body)}")
        if (JSONObject(response.body).optString("access_token").isBlank()) "Account created. Confirm your email, then sign in."
        else "Account created. Sign in to continue."
    }

    suspend fun registerDevice(store: PumGuardSecureStore, name: String, kind: String): String = withContext(Dispatchers.IO) {
        val response = authorizedRequest(store, "POST", "/rest/v1/devices?select=id",
            JSONObject().put("device_name", name.trim()).put("device_type", kind))
        if (response.status !in 200..299) error("Device registration failed (${response.status}): ${safeMessage(response.body)}")
        val rows = org.json.JSONArray(response.body)
        if (rows.length() == 0) error("The server did not return a device ID.")
        rows.getJSONObject(0).getString("id").also { store.setApiConfig(store.apiUrl().orEmpty(), store.apiKey().orEmpty(), it) }
    }

    suspend fun setLostMode(store: PumGuardSecureStore, enabled: Boolean, newToken: String?, expiresAt: String? = null) = withContext(Dispatchers.IO) {
        val deviceId = store.deviceId() ?: error("Register this device first.")
        val status = if (enabled) "LOST" else "ACTIVE"
        val update = authorizedRequest(store, "PATCH", "/rest/v1/devices?id=eq.${enc(deviceId)}", JSONObject().put("status", status))
        if (update.status !in 200..299) error("Could not update lost mode (${update.status}): ${safeMessage(update.body)}")
        val deleted = authorizedRequest(store, "DELETE", "/rest/v1/ble_tokens?device_id=eq.${enc(deviceId)}")
        if (deleted.status !in 200..299) error("Could not rotate the previous beacon token.")
        if (enabled && newToken != null) {
            val digest = sha256(newToken)
            val expires = expiresAt ?: java.time.Instant.now().plusSeconds(6 * 60 * 60).toString()
            val inserted = authorizedRequest(store, "POST", "/rest/v1/ble_tokens",
                JSONObject().put("device_id", deviceId).put("token_hash", digest).put("expires_at", expires))
            if (inserted.status !in 200..299) error("Could not register beacon token (${inserted.status}): ${safeMessage(inserted.body)}")
        }
    }

    suspend fun authorizedRequest(store: PumGuardSecureStore, method: String, path: String, body: JSONObject? = null): Response = withContext(Dispatchers.IO) {
        val base = store.apiUrl()?.trimEnd('/') ?: error("Set the Supabase project URL first.")
        val key = store.apiKey() ?: error("Set the Supabase anon key first.")
        var token = store.accessToken() ?: error("Sign in before using this feature.")
        var response = request(method, "$base$path", key, token, body)
        if (response.status == 401 && store.refreshToken() != null) {
            val refresh = request("POST", "$base/auth/v1/token?grant_type=refresh_token", key,
                body = JSONObject().put("refresh_token", store.refreshToken()))
            if (refresh.status in 200..299) {
                val session = JSONObject(refresh.body)
                token = session.optString("access_token")
                store.setSession(token, session.optString("refresh_token").takeIf { it.isNotBlank() })
                response = request(method, "$base$path", key, token, body)
            }
        }
        response
    }

    private fun request(method: String, address: String, anonKey: String, accessToken: String? = null, body: JSONObject? = null): Response {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("apikey", anonKey)
            accessToken?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("Prefer", "return=representation")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            return Response(status, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally { connection.disconnect() }
    }
    private fun sha256(value: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun enc(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
    private fun safeMessage(body: String) = try { JSONObject(body).optString("message", "Request rejected").take(180) } catch (_: Exception) { "Request rejected" }
}


