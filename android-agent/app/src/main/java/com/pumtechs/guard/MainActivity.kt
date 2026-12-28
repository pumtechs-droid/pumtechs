package com.pumtechs.guard

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.pumtechs.guard.admin.GuardDeviceAdminReceiver
import com.pumtechs.guard.ble.OfflineMeshService
import com.pumtechs.guard.secure.PumGuardSecureStore
import com.pumtechs.guard.sync.CommandPoller
import com.pumtechs.guard.sync.SightingUploader
import com.pumtechs.guard.sync.SupabaseProjectClient
import kotlinx.coroutines.launch
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.util.concurrent.TimeUnit

private val PumGuardBrandColors = androidx.compose.material3.lightColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFF0D4FEA),
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFEAF5FF),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF0B164D),
    secondary = androidx.compose.ui.graphics.Color(0xFF08B9EC),
    tertiary = androidx.compose.ui.graphics.Color(0xFFE12536),
    background = androidx.compose.ui.graphics.Color(0xFFF4F9FF),
    surface = androidx.compose.ui.graphics.Color.White,
)
class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    private val backgroundLocationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = PumGuardBrandColors) { Surface(Modifier.fillMaxSize()) {
            GuardScreen(::requestPermissions, ::requestBackgroundLocation, ::grantDeviceAdmin, ::startMesh,
                { stopService(Intent(this, OfflineMeshService::class.java)) }, ::startSync)
        } } }
    }
    private fun requestPermissions() {
        val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.RECEIVE_SMS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) permissions += listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permissions += Manifest.permission.POST_NOTIFICATIONS
        permissionLauncher.launch(permissions.toTypedArray())
    }
    private fun requestBackgroundLocation() { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
    private fun grantDeviceAdmin() {
        val component = ComponentName(this, GuardDeviceAdminReceiver::class.java)
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (dpm.isAdminActive(component)) return
        startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "PUM-GUARD uses Device Admin only to lock this device after an owner-authorized command.")
        })
    }
    private fun startMesh() {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT) else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (required.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) { requestPermissions(); return }
        ContextCompat.startForegroundService(this, Intent(this, OfflineMeshService::class.java))
    }
    private fun startSync() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("pum-self-sighting", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<SightingUploader>(15, TimeUnit.MINUTES).setConstraints(constraints).build())
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("pum-command-poll", ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CommandPoller>(15, TimeUnit.MINUTES).setConstraints(constraints).build())
    }
}

@Composable
private fun GuardScreen(onRequestPermissions: () -> Unit, onRequestBackgroundLocation: () -> Unit,
    onGrantDeviceAdmin: () -> Unit, onStartMesh: () -> Unit, onStopMesh: () -> Unit, onStartSync: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val secureStore = remember { PumGuardSecureStore.from(context) }
    val scope = rememberCoroutineScope()
    var apiUrl by remember { mutableStateOf(secureStore.apiUrl().orEmpty().ifBlank { "https://fobftebisnjjtjyjxrlm.supabase.co" }) }
    var apiKey by remember { mutableStateOf(secureStore.apiKey().orEmpty()) }
    var email by remember { mutableStateOf("pumtechs@gmail.com") }
    var password by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf(android.os.Build.MODEL.take(100)) }
    var deviceType by remember { mutableStateOf("PHONE") }
    var deviceId by remember { mutableStateOf(secureStore.deviceId().orEmpty()) }
    var smsSecret by remember { mutableStateOf(secureStore.ensureSmsSecret()) }
    var smsCommand by remember { mutableStateOf("") }
    var lostMode by remember { mutableStateOf(secureStore.isLostMode()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf(if (secureStore.accessToken() == null) "Sign in to your owner account." else "Owner session is stored securely on this device.") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Image(painter = painterResource(id = R.drawable.pumtechs_mark), contentDescription = "PUM TECHS logo", modifier = Modifier.size(68.dp))
        Text("PUM TECHS", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
        Text("SOFTWARE + ENGINEERING + INNOVATION", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        Text("PUM-GUARD device protection", style = MaterialTheme.typography.bodySmall)
        Text("Project connection")
        OutlinedTextField(apiUrl, { apiUrl = it }, Modifier.fillMaxWidth(), label = { Text("Supabase project URL") }, singleLine = true)
        OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("Public anon key") }, singleLine = true)
        Text("The anon key is public project configuration. Owner access uses your account session.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("Owner email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Button(enabled = !busy, onClick = { busy = true; scope.launch {
            try { secureStore.setApiConfig(apiUrl, apiKey, deviceId); message = SupabaseProjectClient.signIn(apiUrl, apiKey, email, password, secureStore) }
            catch (error: Exception) { message = error.message ?: "Sign-in failed." }; busy = false
        } }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Please wait." else "Sign in") }
        Button(enabled = !busy, onClick = { busy = true; scope.launch {
            try { message = SupabaseProjectClient.signUp(apiUrl, apiKey, email, password) }
            catch (error: Exception) { message = error.message ?: "Account creation failed." }; busy = false
        } }, modifier = Modifier.fillMaxWidth()) { Text("Create owner account") }
        Text(message, style = MaterialTheme.typography.bodySmall)
        Text("Register this device")
        OutlinedTextField(deviceName, { deviceName = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Device name") }, singleLine = true)
        OutlinedTextField(deviceType, { deviceType = it.uppercase().take(6) }, Modifier.fillMaxWidth(), label = { Text("Type: PHONE, LAPTOP, or WATCH") }, singleLine = true)
        Button(enabled = !busy && secureStore.accessToken() != null, onClick = { busy = true; scope.launch {
            try { secureStore.setApiConfig(apiUrl, apiKey, deviceId); deviceId = SupabaseProjectClient.registerDevice(secureStore, deviceName, deviceType); message = "Device registered: $deviceId"; onStartSync(); onStartMesh() }
            catch (error: Exception) { message = error.message ?: "Registration failed." }; busy = false
        } }, modifier = Modifier.fillMaxWidth()) { Text("Register and start online protection") }
        OutlinedTextField(deviceId, { deviceId = it }, Modifier.fillMaxWidth(), label = { Text("Registered device UUID") }, singleLine = true)
        Button(onClick = { secureStore.setApiConfig(apiUrl, apiKey, deviceId); onRequestPermissions() }, modifier = Modifier.fillMaxWidth()) { Text("Review SMS, location, and Bluetooth permissions") }
        Button(onClick = onRequestBackgroundLocation, Modifier.fillMaxWidth()) { Text("Allow background location (optional)") }
        Text("Background location supports sightings while the app is closed. Android shows a separate consent screen.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = onGrantDeviceAdmin, Modifier.fillMaxWidth()) { Text("Enable Device Admin for owner-authorized locking") }
        Text("Offline SMS lock secret")
        OutlinedTextField(smsSecret, {}, Modifier.fillMaxWidth(), readOnly = true)
        Text("Share this secret only with a trusted owner-controlled sender. SMS accepts LOCK only.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = { smsCommand = signedSmsCommand(smsSecret, System.currentTimeMillis() / 1000) }, modifier = Modifier.fillMaxWidth()) { Text("Generate signed SMS lock command") }
        OutlinedTextField(smsCommand, {}, Modifier.fillMaxWidth(), readOnly = true, label = { Text("Copy into an owner-controlled SMS") })
        Text("Lost mode")
        Switch(checked = lostMode, onCheckedChange = { enabled ->
            if (secureStore.deviceId().isNullOrBlank() || secureStore.accessToken().isNullOrBlank()) message = "Register this device and sign in before changing lost mode."
            else { busy = true; scope.launch {
                try {
                    val token = if (enabled) ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) } else null
                    val expiresAt = if (enabled) java.time.Instant.now().plusSeconds(6 * 60 * 60).toString() else null
                    SupabaseProjectClient.setLostMode(secureStore, enabled, token, expiresAt)
                    secureStore.setLostToken(token, expiresAt); secureStore.setLostMode(enabled); lostMode = enabled
                    if (enabled) onStartMesh() else onStopMesh()
                    message = if (enabled) "Lost mode enabled. The beacon token expires in six hours." else "Lost mode disabled."
                } catch (error: Exception) { message = error.message ?: "Could not change lost mode." }; busy = false
            } }
        })
        Text("Lost mode broadcasts a random time-limited BLE token. Nearby opted-in peers may report their own location.", style = MaterialTheme.typography.bodySmall)
    }
}

private fun signedSmsCommand(secret: String, timestamp: Long): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    val signature = mac.doFinal("PUM-GUARD|LOCK|$timestamp".toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return "PUM#LOCK#$timestamp#$signature"
}





