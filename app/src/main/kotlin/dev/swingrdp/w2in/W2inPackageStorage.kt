// SPDX-License-Identifier: Apache-2.0
// Adapted from KAKURITU-P/W2In app/src/main/java/dev/w2in/reference/PrefsPackageStorage.kt
// at de9ecd26a6b9dea84ca8c585585655af4e243904. Copyright W2IN contributors.
package dev.swingrdp.w2in

import android.content.Context
import dev.w2in.core.PackageStorage
import dev.w2in.core.W2in
import java.nio.charset.StandardCharsets

/**
 * パッケージ専用の永続ストレージ。
 *
 * 名前空間はパッケージIDだけでなく署名鍵指紋も含む。同一署名鍵の更新では保存領域を
 * 維持し、別鍵・未署名とは共有しない。Runtimeは値の中身を解釈しない。
 */
class W2inPackageStorage(
    context: Context,
    packageId: String,
    signerFingerprint: String?,
    installId: String?,
) : PackageStorage {
    private val prefs = context.getSharedPreferences(
        namespace(packageId, signerFingerprint, installId),
        Context.MODE_PRIVATE,
    )
    private val lock = Any()
    private val cache = LinkedHashMap<String, String>()

    init {
        for ((key, value) in prefs.all) if (value is String) cache[key] = value
    }

    override fun get(key: String): String? = synchronized(lock) { cache[key] }

    override fun put(key: String, value: String): Boolean = synchronized(lock) {
        val valueBytes = value.toByteArray(StandardCharsets.UTF_8).size
        if (valueBytes > W2in.MAX_STORAGE_VALUE) return false
        val total = cache.entries
            .filter { it.key != key }
            .sumOf { it.value.toByteArray(StandardCharsets.UTF_8).size } + valueBytes
        if (total > W2in.MAX_STORAGE_TOTAL) return false
        cache[key] = value
        prefs.edit().putString(key, value).apply()
        true
    }

    override fun remove(key: String) {
        synchronized(lock) {
            cache.remove(key)
            prefs.edit().remove(key).apply()
        }
    }

    override fun snapshot(): Map<String, String> = synchronized(lock) { cache.toMap() }

    companion object {
        private fun safe(packageId: String): String =
            packageId.replace(Regex("[^a-z0-9._-]"), "_")

        fun namespace(packageId: String, signerFingerprint: String?, installId: String?): String {
            val base = "w2in_storage_" + safe(packageId)
            return if (signerFingerprint != null) {
                base + "_key_" + signerFingerprint.lowercase().take(32)
            } else {
                base + "_unsigned_" + safe(installId ?: "legacy").take(32)
            }
        }

        fun hasData(
            context: Context,
            packageId: String,
            signerFingerprint: String?,
            installId: String?,
        ): Boolean = context.getSharedPreferences(
            namespace(packageId, signerFingerprint, installId),
            Context.MODE_PRIVATE,
        ).all.isNotEmpty()

        /** Explicit user choice when deleting an Input. */
        fun delete(
            context: Context,
            packageId: String,
            signerFingerprint: String?,
            installId: String?,
        ): Boolean = context.getSharedPreferences(
            namespace(packageId, signerFingerprint, installId),
            Context.MODE_PRIVATE,
        ).edit().clear().commit()
    }
}
