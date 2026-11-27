// Autor: Diego Arriagada
package com.example.myapplication

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

enum class UserRole { ADMIN, STANDARD }

class SecurityManager(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "access_control_vault",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    companion object {
        private const val SALT = "INACAP_ISO27400_SALT"
        private const val AES_KEY = "ClaveSecreta1234"
        private const val KEY_ADMIN_HASH = "hash_admin"
        private const val KEY_USER_HASH = "hash_user"
        private const val KEY_DOOR_PIN_HASH = "hash_door_pin"
        private const val KEY_ALERTS = "alert_history"
        private const val KEY_ATTEMPTS = "failed_attempts"
        private const val MAX_ATTEMPTS = 3
    }

    init {
        if (!prefs.contains(KEY_ADMIN_HASH)) {
            prefs.edit()
                .putString(KEY_ADMIN_HASH, sha256("admin123"))
                .putString(KEY_USER_HASH, sha256("user123"))
                .putString(KEY_DOOR_PIN_HASH, sha256("4321"))
                .putInt(KEY_ATTEMPTS, 0)
                .apply()
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest((input + SALT).toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun isAccountLocked(): Boolean = prefs.getInt(KEY_ATTEMPTS, 0) >= MAX_ATTEMPTS

    fun getRemainingAttempts(): Int = (MAX_ATTEMPTS - prefs.getInt(KEY_ATTEMPTS, 0)).coerceAtLeast(0)

    fun authenticate(username: String, password: String): UserRole? {
        if (isAccountLocked()) return null
        val inputHash = sha256(password)
        val role = when {
            username == "admin" && inputHash == prefs.getString(KEY_ADMIN_HASH, "") -> UserRole.ADMIN
            username == "usuario" && inputHash == prefs.getString(KEY_USER_HASH, "") -> UserRole.STANDARD
            else -> null
        }

        if (role != null) {
            prefs.edit().putInt(KEY_ATTEMPTS, 0).apply()
        } else {
            val attempts = prefs.getInt(KEY_ATTEMPTS, 0) + 1
            prefs.edit().putInt(KEY_ATTEMPTS, attempts).apply()
        }
        return role
    }

    fun updateDoorPin(newPin: String) {
        prefs.edit().putString(KEY_DOOR_PIN_HASH, sha256(newPin)).apply()
    }

    fun verifyDoorPin(pin: String): Boolean = sha256(pin) == prefs.getString(KEY_DOOR_PIN_HASH, "")

    fun addAlertLog(event: String) {
        val current = prefs.getString(KEY_ALERTS, "") ?: ""
        val updated = "$event\n$current".take(2000)
        prefs.edit().putString(KEY_ALERTS, updated).apply()
    }

    fun getAlertLogs(): String = prefs.getString(KEY_ALERTS, "Sin alertas registradas.") ?: ""

    fun encryptPayload(jsonPlain: String): String {
        val keySpec = SecretKeySpec(AES_KEY.toByteArray(Charsets.UTF_8), "AES")
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec)
        val encrypted = cipher.doFinal(jsonPlain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    fun decryptPayload(base64Cipher: String): String {
        val keySpec = SecretKeySpec(AES_KEY.toByteArray(Charsets.UTF_8), "AES")
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, keySpec)
        val decoded = Base64.decode(base64Cipher, Base64.NO_WRAP)
        return String(cipher.doFinal(decoded), Charsets.UTF_8)
    }
}