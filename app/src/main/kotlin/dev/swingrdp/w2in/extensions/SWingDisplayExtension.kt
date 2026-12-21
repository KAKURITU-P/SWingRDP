// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

/**
 * Normalized visible image rectangle (0..1) plus the current local zoom state.
 * It contains no remote host name, credentials, image data or other Input state.
 */
data class SWingDisplayState(
    val scale: Float,
    val minScale: Float,
    val maxScale: Float,
    val atDefault: Boolean,
    val visibleLeft: Float,
    val visibleTop: Float,
    val visibleWidth: Float,
    val visibleHeight: Float,
)

data class SWingRectPx(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class SWingOverlayInsetsCss(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class SWingOverlayState(
    val revision: Long,
    val mode: String,
    val active: Boolean,
    val userEnabled: Boolean,
    val hostAvailable: Boolean,
    val reason: String?,
    val hostWidth: Int,
    val hostHeight: Int,
    val display: SWingRectPx,
    val input: SWingRectPx,
    val video: SWingRectPx,
    val density: Float,
    val orientation: String,
    val hinge: Boolean,
)

data class SWingOverlayDecision(
    val accepted: Boolean,
    val reason: String?,
    val state: SWingOverlayState,
)

/** The host-side Display surface exposed to authorized extension calls. */
interface SWingDisplayExtension {
    /** Incremented whenever the RDP display target is replaced or reconnected. */
    fun extensionTargetGeneration(): Long
    /** True only while the real RDP display is active and visible. */
    fun extensionDisplayAvailable(): Boolean
    fun applyExtensionZoom(factor: Float)
    fun applyExtensionPan(dxRatio: Float, dyRatio: Float)
    fun resetExtensionZoom()
    fun extensionDisplayState(): SWingDisplayState
    fun extensionOverlayState(): SWingOverlayState
    fun extensionRequestOverlay(
        mode: String,
        insetsCss: SWingOverlayInsetsCss?,
        devicePixelRatio: Float,
    ): SWingOverlayDecision
    fun addExtensionLayoutListener(listener: () -> Unit): AutoCloseable
}
