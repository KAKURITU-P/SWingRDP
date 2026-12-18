// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Pinch versus two-finger-scroll classification for the standard Input.
 *
 * The decision combines cumulative span change (absolute and relative), the
 * centroid path, and the net centroid displacement. A clear winner confirms
 * immediately; an ambiguous gesture is held for [Config.holdMs] before the
 * stronger candidate is chosen. Once a [TouchPadPinchSession] confirms a mode,
 * it stays fixed until the fingers are released.
 */
internal object TouchPadPinch {
    enum class Decision { PENDING, PINCH, SCROLL }

    data class Config(
        /** Span change that counts as a full pinch on a small trackpad. */
        val absoluteSpanPx: Float,
        /** Span change relative to the starting span (fraction). */
        val relativeSpan: Float = 0.08f,
        /** Centroid movement that counts as a full scroll. */
        val scrollPx: Float,
        /** Maximum ambiguous hold before choosing. */
        val holdMs: Long = 140L,
        /** How much a pinch must dominate to confirm before the hold. */
        val pinchDominance: Float = 1.25f,
        /** How much a scroll must dominate to confirm before the hold. */
        val scrollDominance: Float = 1.4f,
        /** Pinch evidence needed to win at the end of the hold. */
        val minimumPinchEvidence: Float = 0.6f,
    )

    data class Observation(
        val spanDelta: Float,
        val startSpan: Float,
        val centroidPath: Float,
        val centroidNet: Float,
        val elapsedMs: Long,
    )

    /** Higher scores mean stronger evidence for that gesture. */
    fun scores(observation: Observation, config: Config): Pair<Float, Float> {
        val span = abs(observation.spanDelta)
        val relative = if (observation.startSpan > 0f) span / observation.startSpan else 0f
        val pinch = max(
            span / config.absoluteSpanPx.coerceAtLeast(1f),
            relative / config.relativeSpan.coerceAtLeast(0.0001f),
        )
        val scroll = max(
            observation.centroidPath / config.scrollPx.coerceAtLeast(1f),
            observation.centroidNet / config.scrollPx.coerceAtLeast(1f),
        )
        return pinch to scroll
    }

    fun evaluate(
        enabled: Boolean,
        observation: Observation,
        config: Config,
    ): Decision {
        if (!enabled) return Decision.SCROLL
        val (pinch, scroll) = scores(observation, config)
        if (pinch >= 1f && pinch >= scroll * config.pinchDominance) return Decision.PINCH
        if (scroll >= 1f && scroll >= pinch * config.scrollDominance) return Decision.SCROLL
        if (observation.elapsedMs >= config.holdMs) {
            return if (pinch >= config.minimumPinchEvidence && pinch > scroll) {
                Decision.PINCH
            } else {
                Decision.SCROLL
            }
        }
        return Decision.PENDING
    }
}

/**
 * Stateful wrapper that locks the first confirmed decision until [begin] is
 * called for the next gesture. It also accumulates the centroid path.
 */
internal class TouchPadPinchSession(
    private val enabled: Boolean,
    private val config: TouchPadPinch.Config,
) {
    private data class Sample(val span: Float, val x: Float, val y: Float, val time: Long)

    private var start: Sample? = null
    private var last: Sample? = null
    private var path = 0f
    private var maxSpan = 0f
    private var decision = TouchPadPinch.Decision.PENDING

    val mode: TouchPadPinch.Decision get() = decision
    val centroidPath: Float get() = path
    val maxSpanDelta: Float get() = maxSpan
    val startSpan: Float get() = start?.span ?: 0f

    fun begin(span: Float, x: Float, y: Float, time: Long) {
        start = Sample(span, x, y, time)
        last = start
        path = 0f
        maxSpan = 0f
        decision = TouchPadPinch.Decision.PENDING
    }

    fun update(span: Float, x: Float, y: Float, time: Long): TouchPadPinch.Decision {
        val origin = start ?: return TouchPadPinch.Decision.PENDING
        val previous = last ?: origin
        path += hypot(x - previous.x, y - previous.y)
        maxSpan = max(maxSpan, abs(span - origin.span))
        last = Sample(span, x, y, time)
        if (decision == TouchPadPinch.Decision.PENDING) {
            decision = TouchPadPinch.evaluate(
                enabled,
                TouchPadPinch.Observation(
                    spanDelta = span - origin.span,
                    startSpan = origin.span,
                    centroidPath = path,
                    centroidNet = hypot(x - origin.x, y - origin.y),
                    elapsedMs = time - origin.time,
                ),
                config,
            )
        }
        return decision
    }

    fun reset() {
        start = null
        last = null
        path = 0f
        maxSpan = 0f
        decision = TouchPadPinch.Decision.PENDING
    }
}
