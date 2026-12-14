package dev.w2in.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PackageVersionTest {
    @Test
    fun comparesSemVerNotLexicographically() {
        assertEquals(PackageUpdateKind.UPGRADE, PackageVersion.classify("1.9.0", "a", "1.10.0", "b"))
        assertEquals(PackageUpdateKind.DOWNGRADE, PackageVersion.classify("2.0.0", "a", "1.99.0", "b"))
        assertEquals(PackageUpdateKind.UPGRADE, PackageVersion.classify("1.0.0-beta", "a", "1.0.0", "b"))
        assertEquals(PackageUpdateKind.DOWNGRADE, PackageVersion.classify("1.0.0", "a", "1.0.0-rc.1", "b"))
    }

    @Test
    fun distinguishesSameVersionHashesAndNewInstall() {
        assertEquals(PackageUpdateKind.NEW_INSTALL, PackageVersion.classify(null, null, "1.0.0", "a"))
        assertEquals(
            PackageUpdateKind.SAME_VERSION_SAME_HASH,
            PackageVersion.classify("1.0.0", "a", "1.0.0", "a"),
        )
        assertEquals(
            PackageUpdateKind.SAME_VERSION_DIFFERENT_HASH,
            PackageVersion.classify("1.0.0", "a", "1.0.0", "b"),
        )
    }

    @Test
    fun buildMetadataDoesNotCreateADowngrade() {
        assertEquals(
            PackageUpdateKind.SAME_VERSION_DIFFERENT_HASH,
            PackageVersion.classify("1.0.0+a", "h1", "1.0.0+b", "h2"),
        )
        assertEquals(
            PackageUpdateKind.INVALID_VERSION,
            PackageVersion.classify("1.0", "h1", "1.0.1", "h2"),
        )
    }

    @Test
    fun rejectsLeadingZerosAndComparesLargePrereleaseNumbers() {
        assertEquals(null, PackageVersion.parse("01.0.0"))
        assertEquals(null, PackageVersion.parse("1.0.0-01"))
        val a = PackageVersion.parse("1.0.0-99999999999999999999")!!
        val b = PackageVersion.parse("1.0.0-100000000000000000000")!!
        assertEquals(-1, a.compareTo(b))
    }

    @Test
    fun rejectsEmptyBuildMetadataAndOversizedCoreNumbers() {
        assertEquals(null, PackageVersion.parse("1.0.0+a..b"))
        assertEquals(null, PackageVersion.parse("1.0.0+"))
        assertEquals(null, PackageVersion.parse("2147483648.0.0"))
        assertEquals(2147483647, PackageVersion.parse("2147483647.0.0")!!.major)
    }

    @Test
    fun classifiesTrustChanges() {
        assertEquals(PackageTrustRelation.SAME_SIGNER, PackageVersion.trustRelation("a", "a"))
        assertEquals(PackageTrustRelation.SIGNER_CHANGED, PackageVersion.trustRelation("a", "b"))
        assertEquals(PackageTrustRelation.SIGNATURE_REMOVED, PackageVersion.trustRelation("a", null))
        assertEquals(PackageTrustRelation.SIGNATURE_ADDED, PackageVersion.trustRelation(null, "b"))
        assertEquals(PackageTrustRelation.UNSIGNED_TO_UNSIGNED, PackageVersion.trustRelation(null, null))
    }
}
