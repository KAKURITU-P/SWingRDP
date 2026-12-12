/*
 * Profile model and port/resolution handling adapted from WingRDP ProfileStore.kt
 * (KAKURITU-P/WingRDP, f2656aa0c01b873eceffe755f3270c03134f9019).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object ProfileStore {
    const val DEFAULT_PORT = 3389
    const val DEFAULT_RESOLUTION = "auto"
    private const val KEY_ALIAS = "sw-rdp-profile-v1"
    private const val IV_SIZE = 12

    data class Profile(
        val name: String,
        val host: String,
        val user: String,
        val password: String = "",
        val port: Int = DEFAULT_PORT,
        val domain: String = "",
        val resolution: String = DEFAULT_RESOLUTION,
        val fingerprint: String = "",
    ) {
        fun address() = RdpController.Address(host, port, user, domain, fingerprint)
    }

    fun normalizePort(value: Int): Int = value.coerceIn(1, 65535)

    fun normalizeResolution(value: String): String {
        val parts = value.trim().split('x', 'X')
        val width = parts.getOrNull(0)?.trim()?.toIntOrNull()
        val height = parts.getOrNull(1)?.trim()?.toIntOrNull()
        return if (parts.size == 2 && width != null && height != null &&
            width in 640..3840 && height in 480..2160) "${width}x$height" else DEFAULT_RESOLUTION
    }

    fun normalizeFingerprint(input: String): String? {
        if (input.isBlank()) return ""
        val fingerprint = input.trim().replace(":", "").lowercase()
        return fingerprint.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' } }
    }

    fun load(context: Context): MutableList<Profile> {
        val value = preferences(context).getString("encrypted_profiles", null) ?: return mutableListOf()
        val data = Base64.decode(value, Base64.NO_WRAP)
        require(data.size > IV_SIZE + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, data, 0, IV_SIZE))
        val plain = cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE)
        try {
            val list = JSONArray(plain.toString(Charsets.UTF_8))
            return MutableList(list.length()) { index ->
                val obj = list.getJSONObject(index)
                Profile(obj.getString("name"), obj.getString("host"), obj.getString("user"),
                    obj.optString("password"), normalizePort(obj.optInt("port", DEFAULT_PORT)),
                    obj.optString("domain"), normalizeResolution(obj.optString("resolution")),
                    normalizeFingerprint(obj.optString("fingerprint")) ?: error("Invalid pin in storage"))
            }
        } finally { plain.fill(0) }
    }

    fun save(context: Context, profiles: List<Profile>) {
        val list = JSONArray()
        profiles.forEach { profile ->
            list.put(JSONObject().put("name", profile.name).put("host", profile.host)
                .put("port", profile.port).put("user", profile.user).put("domain", profile.domain)
                .put("password", profile.password).put("resolution", profile.resolution)
                .put("fingerprint", profile.fingerprint))
        }
        val plain = list.toString().toByteArray(Charsets.UTF_8)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
            val ciphertext = cipher.doFinal(plain)
            check(cipher.iv.size == IV_SIZE)
            check(preferences(context).edit()
                .putString("encrypted_profiles", Base64.encodeToString(cipher.iv + ciphertext, Base64.NO_WRAP))
                .commit()) { "Could not save connection profiles" }
        } finally { plain.fill(0) }
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences("profiles_secure", Context.MODE_PRIVATE)

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create) { "Connection profile key unavailable" }
        val parameters = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(parameters) }.generateKey()
    }
}
