package dev.w2in.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebOriginPolicyTest {

    private val keyA = "a".repeat(64)
    private val keyB = "b".repeat(64)
    private val installA = "install-a"
    private val installB = "install-b"

    @Test
    fun packageOriginsIncludeSignerIdentity() {
        val vnA = WebOriginPolicy.packageHost("dev.w2in.vn", keyA, installA)
        val vnB = WebOriginPolicy.packageHost("dev.w2in.vn", keyB, installA)
        val vnUnsigned = WebOriginPolicy.packageHost("dev.w2in.vn", null, installA)
        val fxA = WebOriginPolicy.packageHost("dev.w2in.fx", keyA, installA)
        assertNotEquals(vnA, vnB)
        assertNotEquals(vnA, vnUnsigned)
        assertNotEquals(vnA, fxA)
        assertTrue(vnA.endsWith(".w2in.local"))
        assertTrue(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", keyA, installA, "https", vnA))
    }

    @Test
    fun unsignedOriginsIncludeInstallIdentity() {
        val first = WebOriginPolicy.packageHost("dev.w2in.vn", null, installA)
        val second = WebOriginPolicy.packageHost("dev.w2in.vn", null, installB)
        assertNotEquals(first, second)
        assertTrue(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", null, installA, "https", first))
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", null, installB, "https", first))
    }

    @Test
    fun sameSignerKeepsOriginAcrossUpdates() {
        assertTrue(
            WebOriginPolicy.packageHost("dev.w2in.vn", keyA, installA) ==
                WebOriginPolicy.packageHost("dev.w2in.vn", keyA, installB),
        )
        assertNotEquals(
            WebOriginPolicy.legacyPackageHost("dev.w2in.vn"),
            WebOriginPolicy.packageHost("dev.w2in.vn", keyA, installA),
        )
    }

    @Test
    fun rejectsExternalAndNonHttpsOrigins() {
        val host = WebOriginPolicy.packageHost("dev.w2in.vn", keyA, installA)
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", keyA, installA, "http", host))
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", keyA, installA, "https", "example.com"))
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", keyA, installA, "file", null))
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", keyA, installA, "https", null))
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.fx", keyA, installA, "https", host))
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", keyB, installA, "https", host))
        assertFalse(WebOriginPolicy.isAllowedRequest("dev.w2in.vn", null, installA, "https", host))
    }

    @Test
    fun reservesRuntimeMetadataAndSdkPaths() {
        assertTrue(WebOriginPolicy.isReservedPath(".w2in/manifest.json"))
        assertTrue(WebOriginPolicy.isReservedPath("META-INF/publisher.sig"))
        assertTrue(WebOriginPolicy.isReservedPath("__w2in/sdk.js"))
        assertTrue(WebOriginPolicy.isReservedPath("manifest.json"))
        assertTrue(WebOriginPolicy.isReservedPath("source.txt"))
        assertFalse(WebOriginPolicy.isReservedPath("content/index.html"))
        assertFalse(WebOriginPolicy.isReservedPath("index.html"))
        assertFalse(WebOriginPolicy.isReservedPath("ui/pad.js"))
    }
}
