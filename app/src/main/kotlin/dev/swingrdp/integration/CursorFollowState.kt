// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * Keeps automatic cursor following out of the way of manual zoom/pan.
 *
 * A manual gesture suppresses follow immediately. After it ends, the next
 * cursor movement re-enables follow instead of snapping back immediately.
 */
internal class CursorFollowState {
    private var manual = false
    private var suppressed = false

    val manualActive: Boolean get() = manual
    val followSuppressed: Boolean get() = suppressed

    fun beginManual() {
        manual = true
        suppressed = true
    }

    fun endManual() {
        manual = false
    }

    /** Returns true when this cursor movement may trigger following. */
    fun onCursorMoved(): Boolean {
        if (manual) return false
        suppressed = false
        return true
    }

    fun reset() {
        manual = false
        suppressed = false
    }
}
