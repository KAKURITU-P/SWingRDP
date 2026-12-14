package dev.w2in.core

import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

class PackageFormatException(message: String) : Exception(message)

data class PublisherIdentity(val id: String, val name: String)

/** Developer-supplied contact information. It is a claim, not a verified identity. */
data class DeveloperInfo(
    val name: String?,
    val contact: String?,
    val url: String?,
)

/** One permission declaration. `reason` is developer-supplied and may be empty. */
data class PermissionRequest(
    val permission: W2inPermission,
    val required: Boolean,
    val reason: String,
) {
    val id: String get() = permission.wire
}

data class ProtocolRange(val min: Int, val max: Int) {
    fun supports(version: Int): Boolean = version in min..max
}

data class IntegrityManifest(val algorithm: String, val files: Map<String, String>)

data class W2inManifest(
    val specVersion: String,
    val id: String,
    val name: String,
    val version: String,
    val entry: String,
    val icon: String?,
    val description: String,
    val publisher: PublisherIdentity?,
    val developer: DeveloperInfo?,
    val permissionRequests: List<PermissionRequest>,
    val protocol: ProtocolRange,
    /** Optional. A package without integrity can still be installed with explicit approval. */
    val integrity: IntegrityManifest?,
) {
    val permissions: Set<W2inPermission> get() = permissionRequests.map { it.permission }.toSet()
    val requiredPermissions: List<PermissionRequest> get() = permissionRequests.filter { it.required }
    val optionalPermissions: List<PermissionRequest> get() = permissionRequests.filterNot { it.required }

    fun requestFor(permission: W2inPermission): PermissionRequest? =
        permissionRequests.firstOrNull { it.permission == permission }

    fun requestedCapabilities(): List<String> = permissions.map { it.wire }.sorted()
}

data class PackageIdentity(
    val id: String,
    val name: String,
    val version: String,
    val publisherId: String?,
    val publisherName: String?,
    val manifestSha256: String,
    val packageSha256: String = "",
    val signatureVerified: Boolean,
    val signerKeyId: String?,
    /** SHA-256 of the signer public key, or null when unsigned. */
    val signerKeySha256: String? = null,
)

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

object ManifestParser {
    private val idRegex = Regex("^[a-z][a-z0-9]*([._-][a-z0-9]+)*$")
    private val specVersionRegex = Regex("^0\\.1(\\.\\d+)?$")

    fun parse(bytes: ByteArray): W2inManifest {
        return parse(bytes, allowInvalidVersion = false)
    }

    /**
     * Reads a package that is already installed. Older W2IN versions accepted
     * some version strings that are no longer valid SemVer; such an Input stays
     * manageable but is classified as [PackageUpdateKind.INVALID_VERSION] instead
     * of being compared lexicographically.
     */
    fun parseInstalled(bytes: ByteArray): W2inManifest {
        return parse(bytes, allowInvalidVersion = true)
    }

    private fun parse(bytes: ByteArray, allowInvalidVersion: Boolean): W2inManifest {
        if (bytes.size > W2in.MAX_MANIFEST_BYTES) {
            throw PackageFormatException("manifest.json is too large")
        }
        val text = String(bytes, StandardCharsets.UTF_8)
        val json = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw PackageFormatException("manifest.json is not a JSON object")
        }

        val specVersion = json.optString("specVersion")
        if (!specVersionRegex.matches(specVersion)) {
            throw PackageFormatException("unsupported specVersion: $specVersion")
        }
        val id = json.optString("id")
        if (id.length !in 3..64 || !idRegex.matches(id)) {
            throw PackageFormatException("invalid package id")
        }
        val name = json.optString("name").trim()
        if (name.isEmpty() || name.length > 64 || name.any { it.code < 0x20 }) {
            throw PackageFormatException("invalid package name")
        }
        val version = json.optString("version")
        if (PackageVersion.parse(version) == null) {
            if (!allowInvalidVersion || version.isBlank() || version.length > 64) {
                throw PackageFormatException("invalid package version")
            }
        }
        val entry = json.optString("entry")
        if (!isSafeRelativePath(entry) ||
            !entry.endsWith(".html") ||
            entry == "manifest.json" ||
            entry.startsWith("META-INF/") ||
            entry.startsWith(".w2in/") ||
            entry.startsWith("__w2in/")
        ) {
            throw PackageFormatException("entry must be an HTML file inside the package")
        }
        val icon = json.optString("icon", "").takeIf { it.isNotBlank() }
        if (icon != null) {
            val ext = icon.substringAfterLast('.', "").lowercase()
            if (!isSafeRelativePath(icon) ||
                icon == "manifest.json" ||
                icon.startsWith("META-INF/") ||
                icon.startsWith(".w2in/") ||
                icon.startsWith("__w2in/") ||
                ext !in setOf("png", "jpg", "jpeg")
            ) {
                throw PackageFormatException("invalid icon path")
            }
        }
        val description = json.optString("description", "").takeIf { it.isNotBlank() } ?: ""
        if (description.length > 280) throw PackageFormatException("description is too long")

        val publisher = json.optJSONObject("publisher")?.let {
            val pid = it.optString("id")
            if (pid.length !in 3..64 || !idRegex.matches(pid)) {
                throw PackageFormatException("invalid publisher.id")
            }
            val pname = it.optString("name", pid).trim()
            if (pname.isEmpty() || pname.length > 64) {
                throw PackageFormatException("invalid publisher.name")
            }
            PublisherIdentity(pid, pname)
        }

        val developer = if (json.has("developer") && json.get("developer") != JSONObject.NULL) {
            val obj = json.optJSONObject("developer")
                ?: throw PackageFormatException("developer must be an object")
            fun text(name: String, max: Int): String? {
                val value = obj.optString(name, "").trim()
                if (value.isEmpty()) return null
                if (value.length > max || value.any { it.code < 0x20 }) {
                    throw PackageFormatException("invalid developer.$name")
                }
                return value
            }
            DeveloperInfo(
                name = text("name", 64),
                contact = text("contact", 160),
                url = text("url", 200),
            )
        } else {
            null
        }

        val permissionRequests = parsePermissions(json)

        val protocolJson = json.optJSONObject("protocol")
            ?: throw PackageFormatException("missing protocol")
        val min = protocolJson.optInt("min", -1)
        val max = protocolJson.optInt("max", -1)
        if (min < 1 || max < min || max > 100) throw PackageFormatException("invalid protocol range")
        if (!ProtocolRange(min, max).supports(W2in.PROTOCOL_VERSION)) {
            throw PackageFormatException("package does not support protocol ${W2in.PROTOCOL_VERSION}")
        }

        val integrity = if (json.has("integrity") && json.get("integrity") != JSONObject.NULL) {
            val integrityJson = json.optJSONObject("integrity")
                ?: throw PackageFormatException("integrity must be an object")
            val algorithm = integrityJson.optString("algorithm")
            if (algorithm != "sha256") throw PackageFormatException("unsupported integrity algorithm")
            val filesJson = integrityJson.optJSONObject("files")
                ?: throw PackageFormatException("missing integrity.files")
            val files = LinkedHashMap<String, String>()
            val keys = filesJson.keys()
            while (keys.hasNext()) {
                val path = keys.next()
                if (!isSafeRelativePath(path) ||
                    path == "manifest.json" ||
                    path.startsWith("META-INF/") ||
                    path.startsWith(".w2in/") ||
                    path.startsWith("__w2in/")
                ) {
                    throw PackageFormatException("invalid integrity path: $path")
                }
                val hash = filesJson.optString(path)
                if (!Regex("^[0-9a-f]{64}$").matches(hash)) {
                    throw PackageFormatException("invalid sha256 for $path")
                }
                files[path] = hash
            }
            if (!files.containsKey(entry)) {
                throw PackageFormatException("entry is not covered by integrity.files")
            }
            IntegrityManifest(algorithm, files)
        } else {
            null
        }

        return W2inManifest(
            specVersion = specVersion,
            id = id,
            name = name,
            version = version,
            entry = entry,
            icon = icon,
            description = description,
            publisher = publisher,
            developer = developer,
            permissionRequests = permissionRequests,
            protocol = ProtocolRange(min, max),
            integrity = integrity,
        )
    }

    private fun parsePermissions(json: JSONObject): List<PermissionRequest> {
        if (!json.has("permissions") || json.get("permissions") == JSONObject.NULL) return emptyList()
        val result = ArrayList<PermissionRequest>()
        val seen = LinkedHashSet<W2inPermission>()

        fun add(value: Any?, required: Boolean) {
            val permission: W2inPermission
            val reason: String
            when (value) {
                is String -> {
                    permission = W2inPermission.fromWire(value)
                        ?: throw PackageFormatException("unknown permission: $value")
                    reason = ""
                }
                is JSONObject -> {
                    val wire = value.optString("id")
                    permission = W2inPermission.fromWire(wire)
                        ?: throw PackageFormatException("unknown permission: $wire")
                    reason = value.optString("reason", "").trim()
                    if (reason.length > 280 || reason.any { it.code < 0x20 && it != '\t' }) {
                        throw PackageFormatException("invalid permission reason for $wire")
                    }
                }
                else -> throw PackageFormatException("permission entry must be a string or object")
            }
            if (!seen.add(permission)) {
                throw PackageFormatException("duplicate permission: ${permission.wire}")
            }
            result += PermissionRequest(permission, required, reason)
        }

        when (val value = json.get("permissions")) {
            is JSONArray -> {
                if (value.length() > 16) throw PackageFormatException("too many permissions")
                for (i in 0 until value.length()) add(value.opt(i), true)
            }
            is JSONObject -> {
                fun list(name: String, required: Boolean) {
                    if (!value.has(name) || value.get(name) == JSONObject.NULL) return
                    val array = value.optJSONArray(name)
                        ?: throw PackageFormatException("permissions.$name must be an array")
                    for (i in 0 until array.length()) add(array.opt(i), required)
                }
                list("required", true)
                list("optional", false)
                if (result.size > 16) throw PackageFormatException("too many permissions")
            }
            else -> throw PackageFormatException("permissions must be an array or object")
        }
        return result
    }

    fun isSafeRelativePath(path: String): Boolean {
        if (path.isEmpty() || path.length > 180) return false
        if (path.startsWith("/") || path.contains('\\') || path.contains('\u0000')) return false
        if (path.contains(':')) return false
        if (path.endsWith("/")) return false
        return path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }
    }
}
