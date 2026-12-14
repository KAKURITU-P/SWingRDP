// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.swingrdp.app.R
import dev.swingrdp.w2in.W2inApprovals
import dev.swingrdp.w2in.W2inPackageStorage
import dev.swingrdp.w2in.W2inPackageStore
import dev.w2in.core.PackageReader
import dev.w2in.core.W2in
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Dedicated W2IN Input management. It never runs a package and never starts
 * input delivery; running stays in the session Input pane.
 */
class InputManagerActivity : Activity() {
    private val store by lazy { W2inPackageStore(this) }
    private val approvals by lazy { W2inApprovals(this) }
    private lateinit var list: LinearLayout
    private var recovered = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(4))
            addView(TextView(this@InputManagerActivity).apply {
                text = "Input管理"
                textSize = 18f
                setTextColor(getColor(R.color.text_strong))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(action("Input追加") { startImport() }, LinearLayout.LayoutParams(dp(96), dp(44)))
        })
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        if (intent.getBooleanExtra(EXTRA_IMPORT, false)) startImport()
    }

    override fun onResume() {
        super.onResume()
        if (!recovered) {
            recovered = true
            val recovery = store.recover()
            if (recovery.rolledBack.isNotEmpty() || recovery.completed.isNotEmpty()) {
                toast("中断された更新を復旧しました")
            }
        }
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val packages = store.list()
        if (packages.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "導入済みの W2IN Input はありません。\n「Input追加」から .w2in を選択してください。"
                textSize = 13f
                setTextColor(getColor(R.color.text_muted))
                setPadding(dp(12), dp(24), dp(12), dp(24))
            })
            return
        }
        val active = store.active()
        for (installed in packages) {
            list.addView(row(installed, installed.directory == active?.directory))
        }
    }

    private fun row(installed: W2inPackageStore.Installed, active: Boolean): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = box(
                if (active) R.color.surface_alt else R.color.surface,
                if (active) R.color.accent else R.color.border_alt,
                10,
            )
            val bitmap = installed.iconFile?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath) }
            addView(if (bitmap != null) ImageView(this@InputManagerActivity).apply {
                setImageDrawable(BitmapDrawable(resources, bitmap))
                scaleType = ImageView.ScaleType.FIT_CENTER
            } else TextView(this@InputManagerActivity).apply {
                text = "W"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.text_primary))
                background = box(R.color.surface_alt, R.color.border_alt, 8)
            }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
            addView(LinearLayout(this@InputManagerActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@InputManagerActivity).apply {
                    text = installed.identity.name + " " + installed.identity.version
                    textSize = 14f
                    setTextColor(getColor(R.color.text_primary))
                })
                addView(TextView(this@InputManagerActivity).apply {
                    text = installed.identity.id + " · " +
                        (if (installed.identity.signatureVerified) "署名済み" else "未署名") +
                        (if (active) " · 実行中" else "")
                    textSize = 11f
                    setTextColor(getColor(R.color.text_muted))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@InputManagerActivity).apply {
                text = "›"
                textSize = 20f
                setTextColor(getColor(R.color.text_muted))
            })
            setOnClickListener { showPackage(installed) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
        }

    private fun showPackage(installed: W2inPackageStore.Installed) {
        val approved = approvals.approved(installed)
        val details = buildString {
            append("パッケージID: ").append(installed.identity.id).append('\n')
            append("版: ").append(installed.identity.version).append('\n')
            append("発行元: ").append(installed.identity.publisherName ?: "未指定").append('\n')
            append("署名: ").append(
                if (installed.identity.signatureVerified) "検証済み (${installed.identity.signerKeyId ?: "鍵ID不明"})"
                else if (installed.signature.present) "未検証" else "なし",
            ).append('\n')
            installed.identity.signerKeySha256?.let { append("署名鍵 SHA-256: ").append(it).append('\n') }
            append("パッケージ SHA-256: ").append(installed.identity.packageSha256).append('\n')
            append("現行: ").append(if (store.isCurrent(installed)) "はい" else "いいえ（保持版）").append('\n')
            append("版数: ").append(store.versionsOf(installed).size).append('\n')
            append("保存データ: ").append(if (hasStorage(installed)) "あり" else "なし").append('\n')
            if (installed.manifest.permissionRequests.isNotEmpty()) {
                append("権限:\n")
                for (request in installed.manifest.permissionRequests) {
                    append(if (request.permission in approved) "  ✓ " else "  - ")
                    append(request.permission.wire)
                    append(if (request.required) "（必須）" else "（任意）")
                    append('\n')
                }
            }
        }
        AlertDialog.Builder(this)
            .setTitle(installed.identity.name)
            .setIcon(iconDrawable(installed))
            .setMessage(details)
            .setPositiveButton("権限") { _, _ -> showPermissions(installed) }
            .setNeutralButton("その他") { _, _ -> showMore(installed) }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showMore(installed: W2inPackageStore.Installed) {
        AlertDialog.Builder(this)
            .setTitle(installed.identity.name)
            .setItems(arrayOf("版の管理", "保存データ", "更新（ファイルから）", "削除")) { _, index ->
                when (index) {
                    0 -> showVersions(installed)
                    1 -> showStorage(installed)
                    2 -> startImport()
                    3 -> confirmDelete(installed)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showPermissions(installed: W2inPackageStore.Installed) {
        val requests = installed.manifest.permissionRequests
        if (requests.isEmpty()) {
            toast("この Input は権限を要求していません")
            return
        }
        val approved = approvals.approved(installed)
        val labels = requests.map {
            it.permission.wire + (if (it.required) "（必須）" else "（任意）") +
                if (it.reason.isNotEmpty()) " · ${it.reason}" else ""
        }.toTypedArray()
        val checked = requests.map { it.permission in approved }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("権限の承認・取消")
            .setMultiChoiceItems(labels, checked) { _, index, value -> checked[index] = value }
            .setPositiveButton("適用") { _, _ ->
                approvals.set(
                    installed,
                    requests.filterIndexed { index, _ -> checked[index] }.map { it.permission }.toSet(),
                )
                toast("権限を更新しました")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showVersions(installed: W2inPackageStore.Installed) {
        val versions = store.versionsOf(installed)
        val labels = versions.map {
            it.identity.version + (if (store.isCurrent(it)) "（現行）" else "")
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("版の管理")
            .setItems(labels) { _, index ->
                val version = versions[index]
                if (store.isCurrent(version)) {
                    toast("現行版です")
                    return@setItems
                }
                AlertDialog.Builder(this)
                    .setTitle("ロールバック")
                    .setMessage("${version.identity.version} を現行に戻します。保存データの互換性は保証されません。")
                    .setPositiveButton("切り替え") { _, _ ->
                        store.rollback(version)
                        refresh()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun hasStorage(installed: W2inPackageStore.Installed): Boolean =
        W2inPackageStorage.hasData(
            this,
            installed.identity.id,
            installed.identity.signerKeySha256,
            installed.installId,
        )

    private fun showStorage(installed: W2inPackageStore.Installed) {
        val hasData = hasStorage(installed)
        AlertDialog.Builder(this)
            .setTitle("保存データ")
            .setMessage(if (hasData) "この Input の W2IN 専用保存データがあります。" else "保存データはありません。")
            .setPositiveButton(if (hasData) "削除" else "閉じる") { _, _ ->
                if (!hasData) return@setPositiveButton
                AlertDialog.Builder(this)
                    .setTitle("保存データを削除")
                    .setMessage("元に戻せません。WebView の localStorage 等は別に残ります。")
                    .setPositiveButton("削除") { _, _ ->
                        W2inPackageStorage.delete(
                            this,
                            installed.identity.id,
                            installed.identity.signerKeySha256,
                            installed.installId,
                        )
                        toast("保存データを削除しました")
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDelete(installed: W2inPackageStore.Installed) {
        if (!store.isCurrent(installed)) {
            AlertDialog.Builder(this)
                .setTitle("保持版を削除")
                .setMessage("${installed.identity.name} ${installed.identity.version} を削除します。")
                .setPositiveButton("削除") { _, _ -> store.deleteVersion(installed); refresh() }
                .setNegativeButton("取消", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Input を削除")
            .setMessage("${installed.identity.name} の全版と現行参照を削除します。保存データは別に選択できます。")
            .setPositiveButton("Input のみ") { _, _ -> uninstall(installed, false) }
            .setNeutralButton("データも削除") { _, _ -> uninstall(installed, true) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun uninstall(installed: W2inPackageStore.Installed, deleteStorage: Boolean) {
        if (deleteStorage) {
            W2inPackageStorage.delete(
                this,
                installed.identity.id,
                installed.identity.signerKeySha256,
                installed.installId,
            )
        }
        store.uninstall(installed)
        approvals.revokeAll(installed)
        refresh()
    }

    // ---- import ----

    private fun startImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        try {
            startActivityForResult(intent, REQUEST_IMPORT)
        } catch (_: Exception) {
            toast("ファイル選択を開けません")
        }
    }

    @Deprecated("Import result for the Input manager")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_IMPORT) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) importPackage(uri)
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun importPackage(uri: Uri) {
        val bytes = try {
            readBounded(uri)
        } catch (error: Exception) {
            alert("取り込めません", error.message ?: "ファイルを読み取れません")
            return
        }
        val preview = try {
            PackageReader.read(bytes)
        } catch (error: Exception) {
            alert("取り込めません", "W2IN パッケージとして検証できません: ${error.message}")
            return
        }
        val prepared = try {
            store.prepare(bytes, "document:$uri")
        } catch (_: W2inPackageStore.AmbiguousTarget) {
            alert("取り込めません", "同じパッケージIDの未署名インストールが複数あります。先に整理してください。")
            return
        } catch (error: W2inPackageStore.AlreadyInstalled) {
            alert("取り込み済み", "同じ内容は ${error.installed.identity.version} として導入済みです。版の管理から切り替えてください。")
            return
        } catch (error: Exception) {
            alert("取り込めません", error.message ?: "展開に失敗しました")
            return
        }

        val assessment = prepared.assessment
        val message = buildString {
            append(prepared.next.identity.name).append(' ').append(prepared.next.identity.version)
            prepared.target?.let { append("\n現在: ").append(it.identity.version) }
            append("\n判定: ").append(updateLabel(assessment.mode))
            if (assessment.trust != dev.w2in.core.PackageTrustRelation.SAME_SIGNER) {
                append("\n信頼主体: ").append(trustLabel(assessment.trust))
                append("\n権限・保存データ・WebView origin は引き継がれません。")
            } else if (assessment.keepsStorageNamespace) {
                append("\n保存データ: 維持")
            }
            if (assessment.addedPermissions.isNotEmpty()) {
                append("\n新しい権限: ").append(assessment.addedPermissions.joinToString())
            }
            if (assessment.permissionChanges.any { it.kind.name == "NOW_REQUIRED" }) {
                append("\n任意から必須へ変わった権限があります。")
            }
            if (assessment.mode == dev.w2in.core.PackageUpdateMode.DOWNGRADE) {
                append("\nダウングレードです。")
            }
            append("\n\n実行は開始しません。導入後に Input メニューから選択してください。")
        }
        AlertDialog.Builder(this)
            .setTitle("Input の確認")
            .setMessage(message)
            .setPositiveButton("導入") { _, _ -> commitPrepared(prepared) }
            .setNegativeButton("取消") { _, _ -> store.discard(prepared) }
            .setOnCancelListener { store.discard(prepared) }
            .show()
        if (preview.identity.signerKeySha256 == null) {
            // The message already warns about the unsigned origin.
        }
    }

    private fun commitPrepared(prepared: W2inPackageStore.Prepared) {
        val installed = try {
            store.commit(prepared)
        } catch (error: Exception) {
            store.discard(prepared)
            alert("適用できません", error.message ?: "更新に失敗しました。旧版は維持されています。")
            return
        }
        refresh()
        val previous = prepared.target
        if (prepared.assessment.requiresDataMigrationDecision && previous != null &&
            W2inPackageStorage.hasData(
                this,
                previous.identity.id,
                previous.identity.signerKeySha256,
                previous.installId,
            )
        ) {
            AlertDialog.Builder(this)
                .setTitle("保存データの移行")
                .setMessage(
                    "旧版の W2IN 専用保存データを新しい信頼主体へコピーできます。元データは残ります。" +
                        "WebView の localStorage 等は移行されません。",
                )
                .setPositiveButton("移行する") { _, _ ->
                    try {
                        val count = W2inPackageStorage.copyInto(
                            this,
                            previous.identity.id,
                            previous.identity.signerKeySha256,
                            previous.installId,
                            installed.identity.id,
                            installed.identity.signerKeySha256,
                            installed.installId,
                        )
                        toast("${count} 件を移行しました")
                    } catch (error: Exception) {
                        alert("移行できません", error.message ?: "保存データを移行できません")
                    }
                }
                .setNegativeButton("移行しない", null)
                .show()
        }
    }

    private fun updateLabel(mode: dev.w2in.core.PackageUpdateMode): String = when (mode) {
        dev.w2in.core.PackageUpdateMode.INSTALL -> "新規導入"
        dev.w2in.core.PackageUpdateMode.UPDATE -> "更新"
        dev.w2in.core.PackageUpdateMode.REINSTALL -> "再導入（同一版または比較不能）"
        dev.w2in.core.PackageUpdateMode.DOWNGRADE -> "ダウングレード"
        dev.w2in.core.PackageUpdateMode.TRUST_CHANGE -> "信頼主体の変更（通常の更新ではありません）"
    }

    private fun trustLabel(relation: dev.w2in.core.PackageTrustRelation): String = when (relation) {
        dev.w2in.core.PackageTrustRelation.SAME_SIGNER -> "同一署名鍵"
        dev.w2in.core.PackageTrustRelation.SIGNER_CHANGED -> "署名鍵が変更"
        dev.w2in.core.PackageTrustRelation.SIGNATURE_REMOVED -> "署名が削除"
        dev.w2in.core.PackageTrustRelation.SIGNATURE_ADDED -> "未署名から署名付き"
        dev.w2in.core.PackageTrustRelation.UNSIGNED_TO_UNSIGNED -> "未署名（同一インストールID）"
        dev.w2in.core.PackageTrustRelation.UNSIGNED_INSTALL_CHANGED -> "未署名のインストールIDが変更"
    }

    // ---- helpers ----

    private fun iconDrawable(installed: W2inPackageStore.Installed): android.graphics.drawable.Drawable? =
        installed.iconFile?.takeIf { it.isFile }
            ?.let { BitmapFactory.decodeFile(it.absolutePath) }
            ?.let { BitmapDrawable(resources, it) }

    private fun readBounded(uri: Uri): ByteArray {
        val input = contentResolver.openInputStream(uri) ?: throw IOException("unreadable")
        return input.use {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                total += read
                if (total > W2in.MAX_PACKAGE_BYTES) throw IOException("ファイルが大きすぎます")
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    private fun action(label: String, run: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(getColor(R.color.button_text))
        background = box(R.color.button, R.color.border_alt, 8)
        setOnClickListener { run() }
    }

    private fun alert(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_IMPORT = 4091
        private const val EXTRA_IMPORT = "import"

        fun intent(context: android.content.Context, import: Boolean = false): Intent =
            Intent(context, InputManagerActivity::class.java).putExtra(EXTRA_IMPORT, import)
    }
}
