// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

import dev.swingrdp.w2in.W2inPackageStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * One extension session bound to one WebView generation and one installed
 * package snapshot. The bridge closes it when the Input is replaced or stops.
 */
internal class SWingExtensionSession(
    private val installed: W2inPackageStore.Installed,
    private val declaration: SWingExtensionManifest,
    private val approvals: SWingExtensionApprovals,
    private val display: SWingDisplayExtension,
    private val generation: Long,
    private val currentGeneration: () -> Long,
    private val standardSessionActive: () -> Boolean,
    private val runOnUiThread: (Runnable) -> Unit,
    private val openInputMenu: () -> Boolean,
    private val sendEvent: (String) -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val rateLimiter: SWingExtensionRateLimiter = SWingExtensionRateLimiter(),
) {
    private val closed = AtomicBoolean(false)
    private val pending = AtomicInteger(0)
    @Volatile
    private var epoch = 0L
    private val layoutRegistration: AutoCloseable = display.addExtensionLayoutListener {
        sendEvent(
            JSONObject().put("type", "layout")
                .put("state", overlayStateJson(display.extensionOverlayState()))
                .toString(),
        )
    }

    fun close() {
        closed.set(true)
        layoutRegistration.close()
    }

    fun declaresPermission(permission: String): Boolean =
        permission in declaration.permissionIds

    fun isPermissionApproved(permission: String): Boolean =
        permission in approvals.approved(installed, declaration)

    /** Drops queued work across pause/resume, menus, permission changes or Input changes. */
    fun invalidatePending() {
        epoch++
    }

    fun handle(message: String): String {
        val requestEpoch = epoch
        val requestTarget = display.extensionTargetGeneration()
        if (message.toByteArray(Charsets.UTF_8).size > SWingExtensionRegistry.MAX_MESSAGE_BYTES) {
            return error(null, "INVALID_ARGUMENT", message = "message is too large")
        }
        val root = try {
            SWingJson.parse(message)
        } catch (error: SWingJson.Invalid) {
            return error(null, "INVALID_ARGUMENT", message = error.message)
        }
        val requestId = (root["requestId"] as? String)
            ?.takeIf { it.isNotEmpty() && it.length <= SWingExtensionRegistry.MAX_REQUEST_ID }
        val methodName = root["method"] as? String
        val unknown = root.keys - setOf("v", "method", "requestId", "params")
        if (unknown.isNotEmpty()) {
            return error(requestId, "INVALID_ARGUMENT", message = "unknown field")
        }
        if (root["v"] != SWingExtensionRegistry.CONTRACT_VERSION) {
            return error(requestId, "NOT_SUPPORTED", message = "unsupported contract version")
        }
        if (methodName == null) {
            return error(requestId, "INVALID_ARGUMENT", message = "method is required")
        }
        if (requestId == null) {
            return error(null, "INVALID_ARGUMENT", message = "requestId must be 1..64 characters")
        }
        val params = when (val raw = root["params"]) {
            null -> emptyMap()
            is Map<*, *> -> raw.entries.associate { it.key.toString() to it.value }
            else -> return error(requestId, "INVALID_ARGUMENT", message = "params must be an object")
        }
        if (closed.get() || currentGeneration() != generation) {
            return error(requestId, "STALE_SESSION", message = "extension session is no longer current")
        }
        if (!standardSessionActive() || !display.extensionDisplayAvailable()) {
            return error(requestId, "NOT_ACTIVE", message = "W2IN session is not active")
        }
        if (!rateLimiter.allow(nowMs())) {
            return error(requestId, "RATE_LIMITED", message = "too many calls")
        }
        val method = SWingExtensionRegistry.find(methodName)
            ?: return error(requestId, "NOT_SUPPORTED", message = "unknown method")
        val approved = approvals.approved(installed, declaration)
        if (method.permission != null) {
            if (method.permission !in declaration.permissionIds) {
                return error(
                    requestId, "PERMISSION_NOT_DECLARED",
                    permission = method.permission,
                )
            }
            if (method.permission !in approved) {
                return error(requestId, "PERMISSION_DENIED", permission = method.permission)
            }
        }
        val validated = try {
            method.validate(params)
        } catch (error: SWingExtensionRegistry.InvalidArgument) {
            return error(requestId, "INVALID_ARGUMENT", message = error.message)
        }

        if (methodName == "describe") {
            return success(requestId, describe(approved))
        }
        if (methodName == "display.getState") {
            return success(requestId, stateJson(display.extensionDisplayState()))
        }
        if (methodName == "display.overlay.getState") {
            return success(requestId, overlayStateJson(display.extensionOverlayState()))
        }

        val queued = pending.incrementAndGet()
        if (queued > SWingExtensionRegistry.MAX_PENDING) {
            pending.decrementAndGet()
            return error(requestId, "RATE_LIMITED", message = "too many pending requests")
        }
        if (epoch != requestEpoch || display.extensionTargetGeneration() != requestTarget) {
            pending.decrementAndGet()
            return error(requestId, "STALE_SESSION", message = "the session changed during the request")
        }
        try {
            runOnUiThread {
                try {
                    if (epoch != requestEpoch) return@runOnUiThread
                    if (display.extensionTargetGeneration() != requestTarget) return@runOnUiThread
                    if (!authorizedNow()) return@runOnUiThread
                    if (method.permission != null &&
                        method.permission !in approvals.approved(installed, declaration)
                    ) {
                        return@runOnUiThread
                    }
                    when (methodName) {
                        "display.zoomBy" ->
                            display.applyExtensionZoom(validated.getValue("factor") as Float)
                        "display.panBy" -> display.applyExtensionPan(
                            validated.getValue("dxRatio") as Float,
                            validated.getValue("dyRatio") as Float,
                        )
                        "display.reset" -> display.resetExtensionZoom()
                        "menu.open" -> openInputMenu()
                        "display.overlay.requestLayout" -> display.extensionRequestOverlay(
                            validated.getValue("mode") as String,
                            validated["preferredInsetsCss"] as SWingOverlayInsetsCss?,
                            validated.getValue("devicePixelRatio") as Float,
                        )
                        "display.overlay.release" -> display.extensionRequestOverlay(
                            "split", null, 0f,
                        )
                    }
                } finally {
                    pending.decrementAndGet()
                }
            }
        } catch (_: Exception) {
            pending.decrementAndGet()
            return error(requestId, "STALE_SESSION", message = "the UI is no longer available")
        }
        return success(requestId, JSONObject().put("status", "accepted"))
    }

    private fun authorizedNow(): Boolean =
        !closed.get() && currentGeneration() == generation && standardSessionActive() &&
            display.extensionDisplayAvailable()

    private fun describe(approved: Set<String>): JSONObject {
        val state = display.extensionDisplayState()
        return JSONObject()
            .put("runtime", "SWingRDP")
            .put("contractVersion", SWingExtensionRegistry.CONTRACT_VERSION)
            .put("apiVersion", declaration.apiVersion)
            .put("methods", JSONArray(SWingExtensionRegistry.methods.map { it.name }))
            .put(
                "permissions",
                JSONObject()
                    .put("declared", JSONArray(declaration.permissionIds.sorted()))
                    .put("approved", JSONArray(approved.sorted())),
            )
            .put(
                "capabilities",
                JSONObject()
                    .put("displayZoom", true)
                    .put("menuOpen", true)
                    .put("minScale", state.minScale)
                    .put("maxScale", state.maxScale),
            )
    }

    private fun stateJson(state: SWingDisplayState): JSONObject = JSONObject()
        .put("scale", state.scale)
        .put("minScale", state.minScale)
        .put("maxScale", state.maxScale)
        .put("atDefault", state.atDefault)
        .put(
            "visibleRect",
            JSONObject()
                .put("left", state.visibleLeft)
                .put("top", state.visibleTop)
                .put("width", state.visibleWidth)
                .put("height", state.visibleHeight),
        )

    private fun overlayStateJson(state: SWingOverlayState): JSONObject = JSONObject()
        .put("revision", state.revision)
        .put("mode", state.mode)
        .put("active", state.active)
        .put("userEnabled", state.userEnabled)
        .put("hostAvailable", state.hostAvailable)
        .put("reason", state.reason ?: JSONObject.NULL)
        .put("hostWidth", state.hostWidth)
        .put("hostHeight", state.hostHeight)
        .put("density", state.density)
        .put("orientation", state.orientation)
        .put("hinge", state.hinge)
        .put("displayBoundsPx", rectJson(state.display))
        .put("inputBoundsPx", rectJson(state.input))
        .put("videoBoundsPx", rectJson(state.video))

    private fun rectJson(rect: SWingRectPx): JSONObject = JSONObject()
        .put("left", rect.left)
        .put("top", rect.top)
        .put("right", rect.right)
        .put("bottom", rect.bottom)
        .put("width", rect.width)
        .put("height", rect.height)

    private fun success(requestId: String, result: JSONObject): String =
        JSONObject()
            .put("ok", true)
            .put("requestId", requestId)
            .put("result", result)
            .toString()

    private fun error(
        requestId: String?,
        code: String,
        permission: String? = null,
        message: String? = null,
    ): String = JSONObject().apply {
        put("ok", false)
        if (requestId != null) put("requestId", requestId)
        put(
            "error",
            JSONObject().apply {
                put("code", code)
                if (permission != null) put("permission", permission)
                if (message != null) put("message", message)
            },
        )
    }.toString()
}
