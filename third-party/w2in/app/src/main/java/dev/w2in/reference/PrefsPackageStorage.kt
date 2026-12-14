package dev.w2in.reference

import android.content.Context
import dev.w2in.core.PackageStorage
import dev.w2in.core.W2in
import java.nio.charset.StandardCharsets

/**
 * 永続ストレージ。名前空間はパッケージ ID だけでなく署名鍵指紋も含む。
 * 同じ鍵の更新では同じ保存領域を維持し、別鍵・未署名とは共有しない。
 * 値は JSON 文字列としてそのまま保存する（Runtime は中身を解釈しない）。
 */
class PrefsPackageStorage(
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
        for ((key, value) in prefs.all) {
            if (value is String) cache[key] = value
        }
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

        fun namespace(
            packageId: String,
            signerFingerprint: String?,
            installId: String?,
        ): String {
            val base = "w2in_storage_" + safe(packageId)
            return if (signerFingerprint != null) {
                base + "_key_" + signerFingerprint.lowercase().take(32)
            } else {
                base + "_unsigned_" + safe(installId ?: "legacy").take(32)
            }
        }

        /** Beta builds before identity binding used only the package id. */
        fun legacyNamespace(packageId: String): String = "w2in_storage_" + safe(packageId)

        fun hasLegacyData(context: Context, packageId: String): Boolean =
            context.getSharedPreferences(legacyNamespace(packageId), Context.MODE_PRIVATE)
                .all.isNotEmpty()

        fun targetHasData(
            context: Context,
            packageId: String,
            signerFingerprint: String?,
            installId: String?,
        ): Boolean =
            context.getSharedPreferences(
                namespace(packageId, signerFingerprint, installId),
                Context.MODE_PRIVATE,
            ).all.isNotEmpty()

        /**
         * Copies legacy id-only storage into the identity-bound namespace.
         * The legacy data is deliberately kept so a wrong decision is reversible.
         */
        fun migrateLegacy(
            context: Context,
            packageId: String,
            signerFingerprint: String?,
            installId: String?,
        ): Int {
            val source = context.getSharedPreferences(legacyNamespace(packageId), Context.MODE_PRIVATE)
            val target = context.getSharedPreferences(
                namespace(packageId, signerFingerprint, installId),
                Context.MODE_PRIVATE,
            )
            val editor = target.edit()
            var count = 0
            for ((key, value) in source.all) {
                if (value is String) {
                    editor.putString(key, value)
                    count++
                }
            }
            editor.apply()
            return count
        }

        /**
         * Copies private storage into another trust identity after explicit
         * approval. The source is kept and an existing target is never overwritten.
         */
        fun copyInto(
            context: Context,
            fromPackageId: String,
            fromSigner: String?,
            fromInstallId: String?,
            toPackageId: String,
            toSigner: String?,
            toInstallId: String?,
        ): Int {
            val from = namespace(fromPackageId, fromSigner, fromInstallId)
            val to = namespace(toPackageId, toSigner, toInstallId)
            if (from == to) return 0
            val source = context.getSharedPreferences(from, Context.MODE_PRIVATE)
            val target = context.getSharedPreferences(to, Context.MODE_PRIVATE)
            check(target.all.isEmpty()) { "target storage already contains data" }
            val editor = target.edit()
            var count = 0
            for ((key, value) in source.all) {
                if (value is String) {
                    editor.putString(key, value)
                    count++
                }
            }
            check(editor.commit()) { "saved data could not be written" }
            return count
        }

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
