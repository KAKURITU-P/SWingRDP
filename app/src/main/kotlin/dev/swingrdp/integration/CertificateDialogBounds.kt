/*
 * Pure sizing rules for the certificate review dialog, adapted from
 * WingRDP CertificateDialogBounds.kt (KAKURITU-P/WingRDP v1.5.2).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

/**
 * The certificate dialog must never grow beyond the visible window (landscape,
 * small multi-window, or an open IME). The scroll area additionally reserves
 * room for the title and the fixed button panel.
 */
internal object CertificateDialogBounds {
    data class Size(val width: Int, val height: Int)

    private const val MAX_WIDTH_DP = 640f
    private const val MAX_HEIGHT_DP = 680f
    private const val MARGIN_DP = 16f
    private const val HEIGHT_FRACTION = 0.92f
    private const val RESERVED_DP = 132f

    fun dialog(frameWidth: Int, frameHeight: Int, density: Float, stableHeight: Int = frameHeight): Size {
        if (frameWidth <= 0 || frameHeight <= 0 || density <= 0f) return Size(0, 0)
        val margin = (MARGIN_DP * density).toInt()
        val width = (frameWidth - margin * 2)
            .coerceAtLeast(1)
            .coerceAtMost((MAX_WIDTH_DP * density).toInt())
            .coerceAtMost(frameWidth)
        // Do not feed the IME-resized dialog height back into Window.setLayout.
        val windowHeight = stableHeight.takeIf { it > 0 } ?: frameHeight
        val height = (windowHeight * HEIGHT_FRACTION).toInt()
            .coerceAtLeast(1)
            .coerceAtMost((MAX_HEIGHT_DP * density).toInt())
            .coerceAtMost(windowHeight)
        return Size(width, height)
    }

    /**
     * Height available to the scrolling certificate content. The reserved
     * title/button space grows with the system font scale so large text does
     * not push the buttons out of the window.
     */
    fun scroll(frameHeight: Int, density: Float, fontScale: Float = 1f): Int {
        if (frameHeight <= 0 || density <= 0f) return 0
        val scale = fontScale.coerceAtLeast(1f)
        val reserved = (RESERVED_DP * scale * density).toInt()
        return (frameHeight - reserved).coerceIn(1, frameHeight)
    }
}
