// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CertificateTrustMigrationTest {
    private class FakeStore(
        var value: String? = null,
        var writable: Boolean = true,
    ) : CertificateTrust.Store {
        override fun read(): String? = value
        override fun write(value: String): Boolean {
            if (!writable) return false
            this.value = value
            return true
        }
    }

    private val pinA = "a".repeat(64)
    private val pinB = "b".repeat(64)

    private fun profile(host: String, port: Int = 3389, fingerprint: String) =
        ProfileStore.Profile(
            name = "preset",
            host = host,
            user = "user",
            port = port,
            fingerprint = fingerprint,
        )

    @Test
    fun importsPresetPinIntoTheEndpointStore() {
        val store = FakeStore()
        val result = CertificateTrustMigration.migrate(
            store,
            listOf(profile("Server.Example.", fingerprint = pinA)),
        )
        assertTrue(result.complete)
        assertEquals(1, result.imported)
        assertEquals(pinA, CertificateTrust.fingerprintFor(store, "server.example", 3389))
    }

    @Test
    fun sameEndpointWithTheSamePinImportsOnce() {
        val store = FakeStore()
        val result = CertificateTrustMigration.migrate(
            store,
            listOf(
                profile("server.example", fingerprint = pinA),
                profile("SERVER.EXAMPLE", fingerprint = pinA.uppercase()),
            ),
        )
        assertEquals(1, result.imported)
        assertEquals(1, CertificateTrust.snapshot(store).entries.size)
    }

    @Test
    fun sameEndpointWithDifferentPinsImportsNothing() {
        val store = FakeStore()
        val result = CertificateTrustMigration.migrate(
            store,
            listOf(
                profile("server.example", fingerprint = pinA),
                profile("server.example", fingerprint = pinB),
            ),
        )
        assertEquals(1, result.ambiguousEndpoints)
        assertNull(CertificateTrust.fingerprintFor(store, "server.example", 3389))
    }

    @Test
    fun anExistingEndpointEntryIsNeverReplacedByAnOldPresetPin() {
        val store = FakeStore()
        assertTrue(CertificateTrust.record(store, "server.example", 3389, pinB))
        val result = CertificateTrustMigration.migrate(
            store,
            listOf(profile("server.example", fingerprint = pinA)),
        )
        assertEquals(1, result.conflictingEndpoints)
        assertEquals(pinB, CertificateTrust.fingerprintFor(store, "server.example", 3389))
    }

    @Test
    fun anExistingIdenticalEntryIsKept() {
        val store = FakeStore()
        assertTrue(CertificateTrust.record(store, "server.example", 3389, pinA))
        val result = CertificateTrustMigration.migrate(
            store,
            listOf(profile("server.example", fingerprint = pinA)),
        )
        assertEquals(1, result.alreadyPresent)
        assertEquals(pinA, CertificateTrust.fingerprintFor(store, "server.example", 3389))
    }

    @Test
    fun writeFailureIsRetriedInsteadOfBeingMarkedComplete() {
        val store = FakeStore(writable = false)
        val result = CertificateTrustMigration.migrate(
            store,
            listOf(profile("server.example", fingerprint = pinA)),
        )
        assertEquals(1, result.failed)
        assertFalse(result.complete)
    }

    @Test
    fun invalidPinsHostsAndPortsAreSkipped() {
        val store = FakeStore()
        val result = CertificateTrustMigration.migrate(
            store,
            listOf(
                profile("server.example", fingerprint = "not-a-pin"),
                profile("", fingerprint = pinA),
                profile("server.example", port = 0, fingerprint = pinA),
            ),
        )
        assertTrue(result.complete)
        assertEquals(0, result.imported)
        assertNull(store.value)
    }
}
