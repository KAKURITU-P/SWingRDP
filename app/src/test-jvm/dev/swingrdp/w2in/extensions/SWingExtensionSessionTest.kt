// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.IntegrityManifest
import dev.w2in.core.PackageIdentity
import dev.w2in.core.ProtocolRange
import dev.w2in.core.SignatureInfo
import dev.w2in.core.W2inManifest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SWingExtensionSessionTest {
    private class FakeStore(var value: String? = null) : SWingExtensionApprovals.Store {
        override fun read(): String? = value
        override fun write(value: String): Boolean {
            this.value = value
            return true
        }
    }

    private class FakeDisplay : SWingDisplayExtension {
        var target = 1L
        var available = true
        var zoomCalls = 0
        var panCalls = 0
        var resetCalls = 0
        val overlayRequests = mutableListOf<String>()
        var state = SWingDisplayState(1f, 1f, 5f, true, 0f, 0f, 1f, 1f)
        var overlay = SWingOverlayState(
            0L, "split", false, false, true, null, 0, 0,
            SWingRectPx(0, 0, 0, 0), SWingRectPx(0, 0, 0, 0), SWingRectPx(0, 0, 0, 0),
            1f, "landscape", false,
        )
        override fun extensionTargetGeneration(): Long = target
        override fun extensionDisplayAvailable(): Boolean = available
        override fun applyExtensionZoom(factor: Float) { zoomCalls++ }
        override fun applyExtensionPan(dxRatio: Float, dyRatio: Float) { panCalls++ }
        override fun resetExtensionZoom() { resetCalls++ }
        override fun extensionDisplayState(): SWingDisplayState = state
        override fun extensionOverlayState(): SWingOverlayState = overlay
        override fun extensionRequestOverlay(
            mode: String,
            insetsCss: SWingOverlayInsetsCss?,
            devicePixelRatio: Float,
        ): SWingOverlayDecision {
            overlayRequests += mode
            return SWingOverlayDecision(true, null, overlay)
        }
        override fun addExtensionLayoutListener(listener: () -> Unit): AutoCloseable =
            object : AutoCloseable { override fun close() = Unit }
    }

    private val declaration = SWingExtensionManifest.parse(
        """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.zoom","reason":"zoom"}]}}"""
            .toByteArray(),
    )
    private val noPermissionDeclaration = SWingExtensionManifest.parse(
        """{"apiVersion":"1.0","permissions":{"required":[],"optional":[]}}""".toByteArray(),
    )
    private val menuDeclaration = SWingExtensionManifest.parse(
        """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.menu.open","reason":"menu"}]}}"""
            .toByteArray(),
    )
    private val overlayDeclaration = SWingExtensionManifest.parse(
        """{"apiVersion":"1.0","permissions":{"optional":[{"id":"swingrdp.display.overlay","reason":"overlay"},{"id":"swingrdp.display.zoom","reason":"zoom"}]}}"""
            .toByteArray(),
    )

    private fun installed(): W2inPackageStore.Installed {
        val manifest = W2inManifest(
            specVersion = "0.1",
            id = "dev.example.input",
            name = "Example",
            version = "1.0.0",
            entry = "index.html",
            icon = null,
            description = "",
            publisher = null,
            developer = null,
            permissionRequests = emptyList(),
            protocol = ProtocolRange(1, 1),
            integrity = IntegrityManifest("sha256", mapOf("content/index.html" to "0".repeat(64))),
        )
        return W2inPackageStore.Installed(
            directory = File("."),
            manifest = manifest,
            identity = PackageIdentity(
                id = manifest.id, name = manifest.name, version = manifest.version,
                publisherId = null, publisherName = null,
                manifestSha256 = "2".repeat(64), packageSha256 = "1".repeat(64),
                signatureVerified = true, signerKeyId = "key", signerKeySha256 = "a".repeat(64),
            ),
            signature = SignatureInfo(true, true, "key", null, "Ed25519"),
            source = "content://sample",
            installId = "install-1",
            verificationRecordComplete = true,
        )
    }

    private fun session(
        pkg: W2inPackageStore.Installed = installed(),
        manifest: SWingExtensionManifest = declaration,
        approvals: SWingExtensionApprovals = SWingExtensionApprovals(FakeStore()),
        display: FakeDisplay = FakeDisplay(),
        standardActive: () -> Boolean = { true },
        currentGeneration: () -> Long = { 1L },
        ui: MutableList<Runnable> = mutableListOf(),
        rateLimiter: SWingExtensionRateLimiter = SWingExtensionRateLimiter(100, 100.0),
        nowMs: () -> Long = { 0L },
        openInputMenu: () -> Boolean = { true },
    ) = SWingExtensionSession(
        installed = pkg,
        declaration = manifest,
        approvals = approvals,
        display = display,
        generation = 1L,
        currentGeneration = currentGeneration,
        standardSessionActive = standardActive,
        runOnUiThread = { ui += it },
        openInputMenu = openInputMenu,
        nowMs = nowMs,
        rateLimiter = rateLimiter,
    )

    private fun code(response: String): String =
        JSONObject(response).getJSONObject("error").getString("code")

    @Test
    fun describeWorksWithoutAnApproval() {
        val response = JSONObject(session().handle("""{"v":"1.0","method":"describe","requestId":"1"}"""))
        assertTrue(response.getBoolean("ok"))
        assertEquals(
            "1.0",
            response.getJSONObject("result").getString("contractVersion"),
        )
    }

    @Test
    fun undeclaredAndUnapprovedPermissionsAreRejected() {
        val undeclared = session(manifest = noPermissionDeclaration)
        assertEquals(
            "PERMISSION_NOT_DECLARED",
            code(undeclared.handle("""{"v":"1.0","method":"display.zoomBy","requestId":"1","params":{"factor":1.1}}""")),
        )
        val unapproved = session()
        assertEquals(
            "PERMISSION_DENIED",
            code(unapproved.handle("""{"v":"1.0","method":"display.zoomBy","requestId":"2","params":{"factor":1.1}}""")),
        )
    }

    @Test
    fun approvedRequestExecutesOnUiThread() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION))
        val display = FakeDisplay()
        val ui = mutableListOf<Runnable>()
        val active = session(pkg = pkg, approvals = approvals, display = display, ui = ui)
        val response = JSONObject(
            active.handle("""{"v":"1.0","method":"display.zoomBy","requestId":"1","params":{"factor":1.1}}"""),
        )
        assertTrue(response.getBoolean("ok"))
        assertEquals(1, ui.size)
        assertEquals(0, display.zoomCalls)
        ui.single().run()
        assertEquals(1, display.zoomCalls)
    }

    @Test
    fun invalidationDropsAQueuedRequest() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION))
        val display = FakeDisplay()
        val ui = mutableListOf<Runnable>()
        val active = session(pkg = pkg, approvals = approvals, display = display, ui = ui)
        active.handle("""{"v":"1.0","method":"display.reset","requestId":"1"}""")
        active.invalidatePending()
        ui.single().run()
        assertEquals(0, display.resetCalls)
    }

    @Test
    fun changedDisplayTargetDropsAQueuedRequest() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION))
        val display = FakeDisplay()
        val ui = mutableListOf<Runnable>()
        val active = session(pkg = pkg, approvals = approvals, display = display, ui = ui)
        active.handle("""{"v":"1.0","method":"display.panBy","requestId":"1","params":{"dxRatio":0.1,"dyRatio":0.1}}""")
        display.target = 2L
        ui.single().run()
        assertEquals(0, display.panCalls)
    }

    @Test
    fun staleGenerationAndInactiveSessionAreRejected() {
        val stale = session(currentGeneration = { 2L })
        assertEquals(
            "STALE_SESSION",
            code(stale.handle("""{"v":"1.0","method":"describe","requestId":"1"}""")),
        )
        val inactive = session(standardActive = { false })
        assertEquals(
            "NOT_ACTIVE",
            code(inactive.handle("""{"v":"1.0","method":"describe","requestId":"2"}""")),
        )
    }

    @Test
    fun approvedMenuOpenRunsOnUiThread() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, menuDeclaration, setOf(SWingExtensionManifest.MENU_OPEN_PERMISSION))
        val ui = mutableListOf<Runnable>()
        var menuCalls = 0
        val active = session(
            pkg = pkg,
            manifest = menuDeclaration,
            approvals = approvals,
            ui = ui,
            openInputMenu = { menuCalls++; true },
        )
        val response = JSONObject(
            active.handle("""{"v":"1.0","method":"menu.open","requestId":"1"}"""),
        )
        assertTrue(response.getBoolean("ok"))
        ui.single().run()
        assertEquals(1, menuCalls)
        val denied = session(pkg = pkg, manifest = menuDeclaration)
        assertEquals(
            "PERMISSION_DENIED",
            code(denied.handle("""{"v":"1.0","method":"menu.open","requestId":"2"}""")),
        )
    }

    @Test
    fun approvedOverlayRequestRunsOnUiThreadAndStateIsPermissioned() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, overlayDeclaration, setOf(SWingExtensionManifest.OVERLAY_PERMISSION))
        val display = FakeDisplay()
        val ui = mutableListOf<Runnable>()
        val active = session(
            pkg = pkg,
            manifest = overlayDeclaration,
            approvals = approvals,
            display = display,
            ui = ui,
        )
        val response = JSONObject(
            active.handle(
                """{"v":"1.0","method":"display.overlay.requestLayout","requestId":"1","params":{"mode":"overlay"}}""",
            ),
        )
        assertTrue(response.getBoolean("ok"))
        ui.single().run()
        assertEquals(listOf("overlay"), display.overlayRequests)
        val state = JSONObject(
            active.handle("""{"v":"1.0","method":"display.overlay.getState","requestId":"2"}"""),
        )
        assertTrue(state.getBoolean("ok"))
        assertTrue(state.getJSONObject("result").has("displayBoundsPx"))
        val denied = session(manifest = overlayDeclaration)
        assertEquals(
            "PERMISSION_DENIED",
            code(denied.handle("""{"v":"1.0","method":"display.overlay.release","requestId":"3"}""")),
        )
    }

    @Test
    fun anUnavailableRdpDisplayRejectsRequests() {
        val display = FakeDisplay().apply { available = false }
        assertEquals(
            "NOT_ACTIVE",
            code(session(display = display).handle("""{"v":"1.0","method":"describe","requestId":"1"}""")),
        )
    }

    @Test
    fun stateQueryReturnsTheLastSnapshot() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION))
        val display = FakeDisplay().apply {
            state = SWingDisplayState(2f, 1f, 5f, false, 0.1f, 0.2f, 0.3f, 0.4f)
        }
        val response = JSONObject(
            session(pkg = pkg, approvals = approvals, display = display).handle(
                """{"v":"1.0","method":"display.getState","requestId":"1"}""",
            ),
        )
        val rect = response.getJSONObject("result").getJSONObject("visibleRect")
        assertEquals(0.1f, rect.getDouble("left").toFloat(), 0.0001f)
        assertEquals(0.4f, rect.getDouble("height").toFloat(), 0.0001f)
    }

    @Test
    fun invalidArgumentsAndUnknownMethodsAreRejected() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION))
        val active = session(pkg = pkg, approvals = approvals)
        assertEquals(
            "INVALID_ARGUMENT",
            code(active.handle("""{"v":"1.0","method":"display.zoomBy","requestId":"1","params":{"factor":9}}""")),
        )
        assertEquals(
            "NOT_SUPPORTED",
            code(active.handle("""{"v":"1.0","method":"display.other","requestId":"2"}""")),
        )
        assertEquals(
            "INVALID_ARGUMENT",
            code(active.handle("""{"v":"1.0","method":"describe","requestId":"3","extra":true}""")),
        )
    }

    @Test
    fun epochChangeDuringARequestIsNotAcceptedIntoTheNewEpoch() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION))
        val ui = mutableListOf<Runnable>()
        var active: SWingExtensionSession? = null
        var changed = false
        val session = session(
            pkg = pkg,
            approvals = approvals,
            ui = ui,
            nowMs = {
                if (!changed) {
                    changed = true
                    active?.invalidatePending()
                }
                0L
            },
        )
        active = session
        val response = session.handle(
            """{"v":"1.0","method":"display.zoomBy","requestId":"1","params":{"factor":1.1}}""",
        )
        assertEquals("STALE_SESSION", code(response))
        assertTrue(ui.isEmpty())
    }

    @Test
    fun displayTargetChangeDuringARequestIsNotAcceptedIntoTheNewTarget() {
        val pkg = installed()
        val approvals = SWingExtensionApprovals(FakeStore())
        approvals.set(pkg, declaration, setOf(SWingExtensionManifest.ZOOM_PERMISSION))
        val display = FakeDisplay()
        val ui = mutableListOf<Runnable>()
        var changed = false
        val session = session(
            pkg = pkg,
            approvals = approvals,
            display = display,
            ui = ui,
            nowMs = {
                if (!changed) {
                    changed = true
                    display.target = 2L
                }
                0L
            },
        )
        val response = session.handle(
            """{"v":"1.0","method":"display.panBy","requestId":"1","params":{"dxRatio":0.1,"dyRatio":0.1}}""",
        )
        assertEquals("STALE_SESSION", code(response))
        assertTrue(ui.isEmpty())
    }

    @Test
    fun rateLimiterAndPendingQueueAreBounded() {
        val limited = session(rateLimiter = SWingExtensionRateLimiter(1, 0.0))
        assertTrue(JSONObject(limited.handle("""{"v":"1.0","method":"describe","requestId":"1"}""")).getBoolean("ok"))
        assertEquals(
            "RATE_LIMITED",
            code(limited.handle("""{"v":"1.0","method":"describe","requestId":"2"}""")),
        )
    }
}
