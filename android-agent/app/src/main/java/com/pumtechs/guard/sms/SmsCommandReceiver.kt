package com.pumtechs.guard.sms

import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.pumtechs.guard.admin.GuardDeviceAdminReceiver
import com.pumtechs.guard.secure.PumGuardSecureStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class SmsCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val store = PumGuardSecureStore.from(context)
        val secret = store.smsSecret() ?: return
        for (sms in Telephony.Sms.Intents.getMessagesFromIntent(intent)) {
            val parts = sms.messageBody.trim().split("#")
            if (parts.size != 4 || parts[0] != "PUM" || parts[1] != "LOCK") continue
            val timestamp = parts[2].toLongOrNull() ?: continue
            val age = kotlin.math.abs(System.currentTimeMillis() / 1000 - timestamp)
            if (age > TimeUnit.MINUTES.toSeconds(10)) continue
            if (!verifyHmac(timestamp.toString(), parts[3], secret)) continue
            if (store.consumeSmsTimestamp(timestamp)) lockDevice(context, store)
            abortBroadcast()
        }
    }

    private fun lockDevice(context: Context, store: PumGuardSecureStore) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val component = ComponentName(context, GuardDeviceAdminReceiver::class.java)
        if (!dpm.isAdminActive(component)) return
        try {
            dpm.lockNow()
            store.setLostMode(true)
        } catch (_: SecurityException) { }
    }

    private fun verifyHmac(timestamp: String, supplied: String, secret: String): Boolean {
        if (!supplied.matches(Regex("[0-9a-fA-F]{64}"))) return false
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val expected = mac.doFinal("PUM-GUARD|LOCK|$timestamp".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(expected.toByteArray(Charsets.US_ASCII), supplied.lowercase().toByteArray(Charsets.US_ASCII))
    }
}
