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
        if (maxOf(spanDelta, centroidDelta) < startThreshold) return Decision.PENDING
        return if (spanDelta > centroidDelta * 1.2f) Decision.PINCH else Decision.SCROLL
    }
}
