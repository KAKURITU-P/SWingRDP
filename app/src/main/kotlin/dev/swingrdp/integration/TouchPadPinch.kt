// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * Decides whether a two-finger trackpad movement is a pinch or the existing
 * two-finger scroll. The decision is made once per gesture: a span change that
 * clearly dominates the centroid movement starts zoom; otherwise scrolling is
 * kept.
 */
internal object TouchPadPinch {
    enum class Decision { PENDING, SCROLL, PINCH }

    fun decide(
        enabled: Boolean,
        spanDelta: Float,
        centroidDelta: Float,
        startThreshold: Float,
    ): Decision {
        if (!enabled) return Decision.SCROLL
        val softThreshold = startThreshold / 2f
        if (maxOf(spanDelta, centroidDelta) < softThreshold) return Decision.PENDING
        val clearPinch = spanDelta >= startThreshold && spanDelta > centroidDelta * 1.2f
        val strongPinch = spanDelta >= softThreshold && spanDelta > centroidDelta * 2.5f
        return if (clearPinch || strongPinch) Decision.PINCH else Decision.SCROLL
    }
}
