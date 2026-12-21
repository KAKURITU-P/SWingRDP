// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.w2in.core.sha256Hex
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

internal data class SWingPermissionRequest(
    val id: String,
    val reason: String,
    val required: Boolean,
)

/**
 * `content/extensions/SWingAPI.json` as defined by SWingRDP.
 *
 * This is not a W2IN manifest. It is an ordinary package content file, read
 * only after the W2IN runtime has verified the package.
 */
internal data class SWingExtensionManifest(
    val apiVersion: String,
    val permissions: List<SWingPermissionRequest>,
    val declarationSha256: String,
) {
    val permissionIds: Set<String> get() = permissions.map { it.id }.toSet()

    class Invalid(message: String) : Exception(message)

    companion object {
        const val RELATIVE_PATH = "content/extensions/SWingAPI.json"
        const val MAX_BYTES = 16 * 1024
        const val API_VERSION = "1.0"
        const val MAX_PERMISSIONS = 16
        const val MAX_REASON = 280
        const val ZOOM_PERMISSION = "swingrdp.display.zoom"
        const val MENU_OPEN_PERMISSION = "swingrdp.menu.open"
        const val OVERLAY_PERMISSION = "swingrdp.display.overlay"
        val KNOWN_PERMISSIONS = setOf(ZOOM_PERMISSION, MENU_OPEN_PERMISSION, OVERLAY_PERMISSION)

        fun read(directory: File): SWingExtensionManifest? {
            val root = directory.canonicalFile
            val file = File(root, RELATIVE_PATH).canonicalFile
            if (!file.path.startsWith(root.path + File.separator)) {
                throw Invalid("extension declaration escapes the package")
            }
            if (!file.isFile) return null
            if (file.length() > MAX_BYTES) throw Invalid("extension declaration is too large")
            return parse(file.readBytes())
        }

        fun parse(bytes: ByteArray): SWingExtensionManifest {
            if (bytes.isEmpty()) throw Invalid("extension declaration is empty")
            if (bytes.size > MAX_BYTES) throw Invalid("extension declaration is too large")
            val text = try {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                decoder.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) {
                throw Invalid("extension declaration is not valid UTF-8")
            }
            val root = try {
                SWingJson.parse(text)
            } catch (error: SWingJson.Invalid) {
                throw Invalid(error.message ?: "invalid JSON")
            }
            val unknown = root.keys - setOf("apiVersion", "permissions")
            if (unknown.isNotEmpty()) throw Invalid("unknown field: ${unknown.first()}")
            val apiVersion = root["apiVersion"] as? String
                ?: throw Invalid("apiVersion must be a string")
            if (apiVersion != API_VERSION) throw Invalid("unsupported apiVersion: $apiVersion")
            val permissions = root["permissions"] as? Map<*, *>
                ?: throw Invalid("permissions must be an object")
            val unknownPermissions = permissions.keys.map { it.toString() }.toSet() -
                setOf("required", "optional")
            if (unknownPermissions.isNotEmpty()) {
                throw Invalid("unknown permissions field: ${unknownPermissions.first()}")
            }
            val required = permissionList(permissions, "required", required = true)
            val optional = permissionList(permissions, "optional", required = false)
            val all = required + optional
            if (all.size > MAX_PERMISSIONS) throw Invalid("too many permissions")
            val duplicate = all.groupBy { it.id }.entries.firstOrNull { it.value.size > 1 }
            if (duplicate != null) throw Invalid("duplicate permission: ${duplicate.key}")
            return SWingExtensionManifest(apiVersion, all, sha256Hex(bytes))
        }

        private fun permissionList(
            parent: Map<*, *>,
            key: String,
            required: Boolean,
        ): List<SWingPermissionRequest> {
            if (!parent.containsKey(key)) return emptyList()
            val value = parent[key]
                ?: throw Invalid("permissions.$key must be an array")
            val list = value as? List<*> ?: throw Invalid("permissions must be arrays")
            return list.mapIndexed { index, item ->
                val entry = item as? Map<*, *>
                    ?: throw Invalid("permission $index must be an object")
                val unknown = entry.keys.map { it.toString() }.toSet() - setOf("id", "reason")
                if (unknown.isNotEmpty()) {
                    throw Invalid("unknown permission field: ${unknown.first()}")
                }
                val id = entry["id"] as? String
                    ?: throw Invalid("permission id must be a string")
                if (id !in KNOWN_PERMISSIONS) throw Invalid("unknown permission: $id")
                val reason = if (entry.containsKey("reason")) {
                    entry["reason"] as? String
                        ?: throw Invalid("permission reason must be a string")
                } else {
                    ""
                }
                if (reason.length > MAX_REASON) throw Invalid("permission reason is too long")
                SWingPermissionRequest(id, reason, required)
            }
        }
    }
}
