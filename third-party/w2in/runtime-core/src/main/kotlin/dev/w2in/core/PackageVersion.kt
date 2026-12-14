package dev.w2in.core

/** SemVer comparison and update classification shared by runtimes. */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String> = emptyList(),
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        compareValues(major, other.major).let { if (it != 0) return it }
        compareValues(minor, other.minor).let { if (it != 0) return it }
        compareValues(patch, other.patch).let { if (it != 0) return it }
        if (preRelease.isEmpty() && other.preRelease.isNotEmpty()) return 1
        if (preRelease.isNotEmpty() && other.preRelease.isEmpty()) return -1
        val count = minOf(preRelease.size, other.preRelease.size)
        for (i in 0 until count) {
            val a = preRelease[i]
            val b = other.preRelease[i]
            val aNumeric = a.all { it.isDigit() }
            val bNumeric = b.all { it.isDigit() }
            val result = when {
                aNumeric && bNumeric -> compareNumeric(a, b)
                aNumeric -> -1
                bNumeric -> 1
                else -> a.compareTo(b)
            }
            if (result != 0) return result
        }
        return preRelease.size.compareTo(other.preRelease.size)
    }
}

private fun compareNumeric(a: String, b: String): Int {
    if (a.length != b.length) return a.length.compareTo(b.length)
    return a.compareTo(b)
}

enum class PackageUpdateKind {
    NEW_INSTALL,
    SAME_VERSION_SAME_HASH,
    SAME_VERSION_DIFFERENT_HASH,
    UPGRADE,
    DOWNGRADE,
    INVALID_VERSION,
}

enum class PackageTrustRelation {
    SAME_SIGNER,
    SIGNER_CHANGED,
    SIGNATURE_REMOVED,
    SIGNATURE_ADDED,
    UNSIGNED_TO_UNSIGNED,

    /** Both packages are unsigned but belong to different install IDs. */
    UNSIGNED_INSTALL_CHANGED,
}

object PackageVersion {
    /**
     * MAJOR, MINOR and PATCH are limited to [Int.MAX_VALUE] (2147483647) because
     * they are stored as Int. Pre-release numeric identifiers have no such limit;
     * they are compared by length and then digits.
     */
    const val MAX_CORE_NUMBER: Int = Int.MAX_VALUE

    private val pattern = Regex(
        "^([0-9]+)\\.([0-9]+)\\.([0-9]+)(?:-([0-9A-Za-z.-]+))?(?:\\+([0-9A-Za-z.-]+))?$",
    )

    fun parse(value: String): SemVer? {
        val match = pattern.matchEntire(value.trim()) ?: return null
        fun core(group: String): Int? {
            if (group.length > 1 && group.startsWith('0')) return null
            return group.toIntOrNull()
        }
        val major = core(match.groupValues[1]) ?: return null
        val minor = core(match.groupValues[2]) ?: return null
        val patch = core(match.groupValues[3]) ?: return null
        val pre = match.groupValues[4].takeIf { it.isNotEmpty() }
            ?.split('.') ?: emptyList()
        if (pre.any { it.isEmpty() }) return null
        if (pre.any { identifier ->
                identifier.all { it.isDigit() } &&
                    identifier.length > 1 &&
                    identifier.startsWith('0')
            }
        ) {
            return null
        }
        val build = match.groupValues[5].takeIf { it.isNotEmpty() }
        if (build != null && build.split('.').any { it.isEmpty() }) return null
        return SemVer(major, minor, patch, pre)
    }

    fun classify(
        currentVersion: String?,
        currentHash: String?,
        nextVersion: String,
        nextHash: String,
    ): PackageUpdateKind {
        if (currentVersion == null) return PackageUpdateKind.NEW_INSTALL
        val current = parse(currentVersion) ?: return PackageUpdateKind.INVALID_VERSION
        val next = parse(nextVersion) ?: return PackageUpdateKind.INVALID_VERSION
        val comparison = next.compareTo(current)
        return when {
            comparison == 0 -> if (currentHash == nextHash) {
                PackageUpdateKind.SAME_VERSION_SAME_HASH
            } else {
                PackageUpdateKind.SAME_VERSION_DIFFERENT_HASH
            }
            comparison > 0 -> PackageUpdateKind.UPGRADE
            else -> PackageUpdateKind.DOWNGRADE
        }
    }

    fun trustRelation(currentSigner: String?, nextSigner: String?): PackageTrustRelation =
        when {
            currentSigner == nextSigner && currentSigner == null -> PackageTrustRelation.UNSIGNED_TO_UNSIGNED
            currentSigner == nextSigner -> PackageTrustRelation.SAME_SIGNER
            currentSigner == null -> PackageTrustRelation.SIGNATURE_ADDED
            nextSigner == null -> PackageTrustRelation.SIGNATURE_REMOVED
            else -> PackageTrustRelation.SIGNER_CHANGED
        }

    fun sameTrustIdentity(
        currentSigner: String?,
        currentInstallId: String,
        nextSigner: String?,
        nextInstallId: String,
    ): Boolean = when {
        currentSigner != null && nextSigner != null -> currentSigner == nextSigner
        currentSigner == null && nextSigner == null -> currentInstallId == nextInstallId
        else -> false
    }

    fun trustRelation(
        currentSigner: String?,
        currentInstallId: String,
        nextSigner: String?,
        nextInstallId: String,
    ): PackageTrustRelation = when {
        currentSigner == null && nextSigner == null && currentInstallId != nextInstallId ->
            PackageTrustRelation.UNSIGNED_INSTALL_CHANGED
        else -> trustRelation(currentSigner, nextSigner)
    }
}
