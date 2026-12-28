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
class WatchActivity : ComponentActivity() {
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = PumGuardBrandColors) { Surface(Modifier.fillMaxSize()) { WatchScreen(::requestPermissions, ::enableAdmin, ::startMesh, ::stopMesh, ::scheduleSync) } } }
    }
    private fun requestPermissions() {
        val requested = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) requested += listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) requested += Manifest.permission.POST_NOTIFICATIONS
        permissions.launch(requested.toTypedArray())
    }
    private fun enableAdmin() {
        val component = ComponentName(this, GuardDeviceAdminReceiver::class.java)
        val manager = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!manager.isAdminActive(component)) startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "PUM-GUARD uses Device Admin only to lock this owner-managed watch after an authorized command.")
        })
    }
    private fun startMesh() {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT) else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (required.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) { requestPermissions(); return }
        ContextCompat.startForegroundService(this, Intent(this, OfflineMeshService::class.java))
    }
    private fun stopMesh() { stopService(Intent(this, OfflineMeshService::class.java)) }
    private fun scheduleSync() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("pum-watch-self-sighting", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<SightingUploader>(15, TimeUnit.MINUTES).setConstraints(constraints).build())
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("pum-watch-command-poll", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<CommandPoller>(15, TimeUnit.MINUTES).setConstraints(constraints).build())
    }
}

@Composable
private fun WatchScreen(onPermissions: () -> Unit, onAdmin: () -> Unit, onMesh: () -> Unit, onStopMesh: () -> Unit, onSync: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { PumGuardSecureStore.from(context) }
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(store.apiUrl().orEmpty().ifBlank { "https://fobftebisnjjtjyjxrlm.supabase.co" }) }
    var key by remember { mutableStateOf(store.apiKey().orEmpty()) }
    var email by remember { mutableStateOf("pumtechs@gmail.com") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(android.os.Build.MODEL.take(80)) }
    var id by remember { mutableStateOf(store.deviceId().orEmpty()) }
    var lost by remember { mutableStateOf(store.isLostMode()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Sign in to your owner account.") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Image(painter = painterResource(id = R.drawable.pumtechs_mark), contentDescription = "PUM TECHS logo", modifier = Modifier.size(48.dp))
        Text("PUM TECHS", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Text("SOFTWARE + ENGINEERING + INNOVATION", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        Text("PUM-GUARD", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(url, { url=it }, Modifier.fillMaxWidth(), label={Text("Project URL")}, singleLine=true)
        OutlinedTextField(key, { key=it }, Modifier.fillMaxWidth(), label={Text("Public anon key")}, singleLine=true)
        OutlinedTextField(email, { email=it }, Modifier.fillMaxWidth(), label={Text("Owner email")}, singleLine=true, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email))
        OutlinedTextField(password, { password=it }, Modifier.fillMaxWidth(), label={Text("Password")}, singleLine=true, visualTransformation=PasswordVisualTransformation())
        Button(enabled=!busy, onClick={ busy=true; scope.launch { try { store.setApiConfig(url,key,id); message=SupabaseProjectClient.signIn(url,key,email,password,store) } catch(e:Exception) { message=e.message?:"Sign-in failed." }; busy=false } }, modifier = Modifier.fillMaxWidth()) { Text("Sign in") }
        OutlinedTextField(name, { name=it.take(80) }, Modifier.fillMaxWidth(), label={Text("Watch name")}, singleLine=true)
        Button(enabled=!busy && store.accessToken()!=null, onClick={ busy=true; scope.launch { try { store.setApiConfig(url,key,id); id=SupabaseProjectClient.registerDevice(store,name,"WATCH"); message="Watch registered."; onPermissions(); onSync(); onMesh() } catch(e:Exception) { message=e.message?:"Registration failed." }; busy=false } }, modifier = Modifier.fillMaxWidth()) { Text("Register watch") }
        Button(onClick=onAdmin, modifier=Modifier.fillMaxWidth()) { Text("Allow owner-authorized locking") }
        Text("Lost mode")
        Switch(checked=lost, onCheckedChange={ enabled -> if (store.accessToken()==null || id.isBlank()) message="Sign in and register this watch first." else { busy=true; scope.launch { try { val token=if(enabled) ByteArray(16).also{SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)} else null; val expiresAt=if(enabled) java.time.Instant.now().plusSeconds(6*60*60).toString() else null; SupabaseProjectClient.setLostMode(store,enabled,token,expiresAt); store.setLostToken(token,expiresAt); store.setLostMode(enabled); lost=enabled; if(enabled)onMesh() else onStopMesh(); message=if(enabled)"Lost beacon enabled." else "Lost mode disabled." } catch(e:Exception) { message=e.message?:"Could not update lost mode." }; busy=false } } })
        Text("A random time-limited BLE token is broadcast in lost mode. Nearby opted-in devices can relay their own location.", style=MaterialTheme.typography.bodySmall)
        Button(onClick=onPermissions, modifier=Modifier.fillMaxWidth()) { Text("Review permissions") }
        Text(message, style=MaterialTheme.typography.bodySmall)
    }
}


