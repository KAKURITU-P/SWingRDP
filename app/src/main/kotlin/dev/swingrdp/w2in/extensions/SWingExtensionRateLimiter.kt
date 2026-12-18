// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in.extensions

/** Small token bucket used to bound extension calls per session. */
internal class SWingExtensionRateLimiter(
    private val capacity: Int = 60,
    private val refillPerSecond: Double = 30.0,
) {
    private var tokens = capacity.toDouble()
    private var lastMs = 0L

    fun allow(nowMs: Long): Boolean {
        if (lastMs == 0L) lastMs = nowMs
        if (nowMs > lastMs) {
            val elapsedMs = nowMs - lastMs
            tokens = (tokens + elapsedMs / 1000.0 * refillPerSecond)
                .coerceAtMost(capacity.toDouble())
            lastMs = nowMs
        }
        if (tokens < 1.0) return false
        tokens -= 1.0
        return true
    }
}
