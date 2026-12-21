// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

internal class InputStartup {
    private var pending = false
    fun request() { pending = true }
    fun consume(ready: Boolean, hidden: Boolean): Boolean {
        if (!pending || !ready || hidden) return false
        pending = false
        return true
    }
}
