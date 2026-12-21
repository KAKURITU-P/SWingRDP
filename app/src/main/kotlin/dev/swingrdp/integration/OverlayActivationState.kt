// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

/**
 * Separates persistent user activation from transient Activity/session state.
 *
 * A saved overlay choice survives rotation and Activity recreation. It is
 * cleared only by an explicit disable, Input switch, package/trust change,
 * permission loss, RDP disconnect or a real WebView/session stop.
 */
internal class OverlayActivationState {
    private var packageHash: String? = null
    private var pendingRestore = false

    var userEnabled: Boolean = false
        private set

    val hash: String? get() = packageHash
    val restoring: Boolean get() = pendingRestore

    fun restore(hash: String?) {
        packageHash = hash
        pendingRestore = hash != null
        userEnabled = false
    }

    fun extensionReady(currentHash: String?, approved: Boolean) {
        if (!pendingRestore) return
        pendingRestore = false
        if (!approved || packageHash == null || packageHash != currentHash) {
            clear()
            return
        }
        userEnabled = true
    }

    fun setEnabled(enabled: Boolean, currentHash: String?, approved: Boolean) {
        pendingRestore = false
        userEnabled = enabled && approved
        packageHash = if (userEnabled) currentHash else null
    }

    /** Activity initialization is not a session end; a real stop clears it. */
    fun sessionStopped(hadSession: Boolean) {
        if (hadSession) clear()
    }

    fun permissionChanged(approved: Boolean) {
        if (!approved && !pendingRestore) clear()
    }

    fun clear() {
        packageHash = null
        pendingRestore = false
        userEnabled = false
    }
}
