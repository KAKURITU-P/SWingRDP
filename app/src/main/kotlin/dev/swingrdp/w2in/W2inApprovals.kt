// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import android.content.Context
import dev.w2in.core.W2inPermission

/**
 * パッケージの権限承認。信頼主体（パッケージID＋署名鍵、未署名はインストールID）に
 * 紐付けるため、署名変更や未署名との移行では承認を引き継がない。
 * 同一信頼主体の更新では、変更のない権限の承認を再利用する。
 */
class W2inApprovals(context: Context) {
    private val prefs = context.getSharedPreferences("w2in_approvals", Context.MODE_PRIVATE)

    fun approved(installed: W2inPackageStore.Installed): Set<W2inPermission> =
        prefs.getStringSet(trustKey(installed), emptySet())
            ?.mapNotNull { W2inPermission.fromWire(it) }
            ?.toSet()
            ?: emptySet()

    fun pending(installed: W2inPackageStore.Installed): List<W2inPermission> =
        installed.manifest.permissionRequests
            .map { it.permission }
            .filterNot { it in approved(installed) }

    fun approve(installed: W2inPackageStore.Installed, permissions: Set<W2inPermission>) {
        val next = approved(installed) + permissions
        prefs.edit().putStringSet(trustKey(installed), next.map { it.wire }.toSet()).apply()
    }

    fun revoke(installed: W2inPackageStore.Installed, permissions: Set<W2inPermission>) {
        set(installed, approved(installed) - permissions)
    }

    fun set(installed: W2inPackageStore.Installed, permissions: Set<W2inPermission>) {
        prefs.edit().putStringSet(trustKey(installed), permissions.map { it.wire }.toSet()).apply()
    }

    fun revokeAll(installed: W2inPackageStore.Installed) {
        prefs.edit().remove(trustKey(installed)).apply()
    }

    private fun trustKey(installed: W2inPackageStore.Installed): String =
        installed.identity.id + "\n" +
            (installed.identity.signerKeySha256?.let { "key:$it" }
                ?: "unsigned:${installed.installId}")
}
