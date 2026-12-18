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
}
