// SPDX-License-Identifier: Apache-2.0
// Ported from KAKURITU-P/W2In v1.1.1 (app/src/main/java/dev/w2in/reference/PackagePresentation.kt at 463cf5f789f6fcef5eb07afc791a5caad275e915).
// Copyright W2IN contributors.
package dev.swingrdp.integration

import dev.w2in.core.W2inPermission

/** How one displayed value was obtained. */
enum class InfoTrust {
    /** Supplied by the package author. Not authenticated by the signature. */
    SELF_ASSERTED,

    /** Checked by the runtime. */
    RUNTIME_VERIFIED,

    /** Session or UI status. */
    STATUS,
}

/**
 * One display row. [value] is a literal value, [valueKey] is a fallback text
 * key, and [detail] is an optional parenthetical detail.
 */
data class InfoRow(
    val labelKey: String,
    val value: String? = null,
    val valueKey: String? = null,
    val detail: String? = null,
    val trust: InfoTrust = InfoTrust.STATUS,
)

data class InfoSection(val titleKey: String, val rows: List<InfoRow>)

/** Developer-supplied claims. A signature does not authenticate them. */
data class DeveloperClaims(
    val description: String?,
    val publisherId: String?,
    val publisherName: String?,
    val developerName: String?,
    val developerContact: String?,
    val developerUrl: String?,
)

/** Facts the runtime checked before showing them. */
data class VerifiedFacts(
    val packageSha256: String,
    val manifestSha256: String,
    val source: String?,
    val integrityDeclared: Boolean,
    val integrityFileCount: Int,
    val signaturePresent: Boolean,
    val signatureVerified: Boolean,
    val signerFingerprint: String?,
    val pinnedFingerprint: String?,
    val signatureWasPresentBefore: Boolean,
)

enum class SignatureState {
    UNSIGNED,
    INVALID,
    REMOVED,
    FIRST_KEY,
    MATCHING_KEY,
    CHANGED_KEY,
}

/**
 * Shared presentation logic. It has no Android dependency so another host
 * (for example SWingRDP) can reuse it.
 */
object PackagePresentation {

    private val remoteControlPermissions = setOf(
        "input.keyboard",
        "input.pointer",
        "input.scroll",
        "input.text",
    )

    fun signatureState(facts: VerifiedFacts): SignatureState = when {
        !facts.signaturePresent && facts.signatureWasPresentBefore -> SignatureState.REMOVED
        !facts.signaturePresent -> SignatureState.UNSIGNED
        !facts.signatureVerified || facts.signerFingerprint == null -> SignatureState.INVALID
        facts.pinnedFingerprint == null -> SignatureState.FIRST_KEY
        facts.pinnedFingerprint == facts.signerFingerprint -> SignatureState.MATCHING_KEY
        else -> SignatureState.CHANGED_KEY
    }

    fun signatureKey(state: SignatureState): String = when (state) {
        SignatureState.UNSIGNED -> "sig_unsigned"
        SignatureState.INVALID -> "sig_invalid"
        SignatureState.REMOVED -> "sig_removed"
        SignatureState.FIRST_KEY -> "sig_first_key"
        SignatureState.MATCHING_KEY -> "sig_matching_key"
        SignatureState.CHANGED_KEY -> "sig_changed_key"
    }

    fun trustKey(state: SignatureState): String = when (state) {
        SignatureState.UNSIGNED -> "trust_unsigned"
        SignatureState.INVALID -> "trust_unverified"
        SignatureState.REMOVED -> "trust_removed"
        SignatureState.FIRST_KEY -> "trust_new_key"
        SignatureState.MATCHING_KEY -> "trust_pinned_key"
        SignatureState.CHANGED_KEY -> "trust_changed_key"
    }

    fun riskWarningKey(permissionIds: Collection<String>): String =
        if (permissionIds.any { it in remoteControlPermissions }) "risk_input" else "risk_no_input"

    fun versionKey(current: Boolean, active: Boolean): String = when {
        current && active -> "version_current_active"
        current -> "version_current"
        active -> "version_active"
        else -> "version_retained"
    }

    fun claimsRows(claims: DeveloperClaims): List<InfoRow> = listOf(
        InfoRow(
            labelKey = "info_description",
            value = claims.description?.trim()?.takeIf { it.isNotEmpty() },
            valueKey = "description_missing",
            trust = InfoTrust.SELF_ASSERTED,
        ),
        InfoRow(
            labelKey = "info_publisher",
            value = publisherText(claims),
            valueKey = "publisher_missing",
            trust = InfoTrust.SELF_ASSERTED,
        ),
        InfoRow(
            labelKey = "info_developer",
            value = developerText(claims),
            valueKey = "developer_missing",
            trust = InfoTrust.SELF_ASSERTED,
        ),
    )

    fun verifiedRows(facts: VerifiedFacts): List<InfoRow> {
        val state = signatureState(facts)
        return buildList {
            add(InfoRow("info_package_sha", value = facts.packageSha256, trust = InfoTrust.RUNTIME_VERIFIED))
            add(InfoRow("info_manifest_sha", value = facts.manifestSha256, trust = InfoTrust.RUNTIME_VERIFIED))
            add(
                InfoRow(
                    "info_source",
                    value = facts.source,
                    valueKey = "source_missing",
                    trust = InfoTrust.RUNTIME_VERIFIED,
                ),
            )
            add(
                InfoRow(
                    "info_integrity",
                    valueKey = if (facts.integrityDeclared) "integrity_declared" else "integrity_missing",
                    detail = facts.integrityFileCount.takeIf { facts.integrityDeclared }?.toString(),
                    trust = InfoTrust.RUNTIME_VERIFIED,
                ),
            )
            add(InfoRow("info_signature", valueKey = signatureKey(state), trust = InfoTrust.RUNTIME_VERIFIED))
            add(InfoRow("info_key_trust", valueKey = trustKey(state), trust = InfoTrust.RUNTIME_VERIFIED))
            facts.signerFingerprint?.let {
                add(InfoRow("info_signer_fp", value = it, trust = InfoTrust.RUNTIME_VERIFIED))
            }
        }
    }

    private fun publisherText(claims: DeveloperClaims): String? {
        val name = claims.publisherName?.trim()?.takeIf { it.isNotEmpty() }
        val id = claims.publisherId?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            name != null && id != null -> "$name ($id)"
            name != null -> name
            id != null -> id
            else -> null
        }
    }

    private fun developerText(claims: DeveloperClaims): String? {
        val parts = listOfNotNull(
            claims.developerName?.trim()?.takeIf { it.isNotEmpty() },
            claims.developerContact?.trim()?.takeIf { it.isNotEmpty() },
            claims.developerUrl?.trim()?.takeIf { it.isNotEmpty() },
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}

/**
 * Localized permission names and explanations.
 *
 * English descriptions come from [W2inPermission.runtimeDescription], the
 * single source used by the runtime. Japanese descriptions are translations.
 */
object PermissionText {

    private val labelsJa = mapOf(
        "input.keyboard" to "接続先のキーボードを操作",
        "input.pointer" to "接続先のマウスを操作",
        "input.scroll" to "接続先の画面をスクロール",
        "input.text" to "接続先へ文字を入力",
        "storage.private" to "Input 専用の設定を保存",
        "display.info" to "接続先の表示設定を取得",
        "storage.document" to "選択したファイルを読み書き",
        "feedback.haptic" to "端末を振動",
        "clipboard.write" to "クリップボードへ書き込み",
        "system.share" to "端末の共有機能を使用",
        "input.display-touch" to "Display のタッチ操作を切替",
        "session.disconnect" to "接続セッションを切断",
    )

    private val labelsEn = mapOf(
        "input.keyboard" to "Keyboard key events",
        "input.pointer" to "Pointer movement and mouse buttons",
        "input.scroll" to "Mouse wheel / scrolling",
        "input.text" to "Unicode text input",
        "storage.private" to "Private package storage (presets)",
        "display.info" to "Read display configuration",
        "storage.document" to "Open or save a user-selected document",
        "feedback.haptic" to "Short haptic feedback",
        "clipboard.write" to "Write text to the clipboard",
        "system.share" to "Show the system share UI",
        "input.display-touch" to "Toggle display touch mode (host extension)",
        "session.disconnect" to "Disconnect the input session (host extension)",
    )

    private val descriptionsJa = mapOf(
        "input.keyboard" to "接続先でキーの押下・解放を送ります。",
        "input.pointer" to "ポインタ移動とマウスボタンを送ります。",
        "input.scroll" to "ホイール／スクロールを送ります。",
        "input.text" to "印刷可能な文字を送ります。",
        "storage.private" to "この Input だけが読める領域に設定を保存します。",
        "display.info" to "言語・テーマ・感度などの表示設定を読み取ります。",
        "storage.document" to "ユーザーが選んだファイルだけを読み書きします。",
        "feedback.haptic" to "短い触覚フィードバックを要求します。",
        "clipboard.write" to "ユーザー操作に伴いテキストを書き込みます。読取はできません。",
        "system.share" to "確認後に標準の共有画面を表示します。",
        "input.display-touch" to "ホスト Display のタッチ入力を切り替えます。",
        "session.disconnect" to "保持入力を解放して入力セッションを切断します。",
    )

    fun label(permission: W2inPermission, language: String): String {
        val map = if (language == "ja") labelsJa else labelsEn
        return map[permission.wire] ?: if (language == "ja") "不明な権限" else "Unknown permission"
    }

    fun description(permission: W2inPermission, language: String): String =
        if (language == "ja") {
            descriptionsJa[permission.wire] ?: permission.runtimeDescription
        } else {
            permission.runtimeDescription
        }
}
