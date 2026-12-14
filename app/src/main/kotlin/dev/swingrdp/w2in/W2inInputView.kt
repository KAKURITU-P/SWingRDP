// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.w2in

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.w2in.core.PackageTrustRelation
import dev.w2in.core.PackageUpdateMode
import dev.w2in.core.SecurityNotice
import dev.w2in.core.TransportState
import dev.w2in.core.Viewport
import dev.w2in.core.W2in
import dev.w2in.core.W2inSession
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * SWingRDP の Input ペイン内で W2IN パッケージを選択・承認・実行する。
 *
 * - WebView と W2IN Session は Input ペインの実寸で動く。RDP の解像度とは独立。
 * - 入出力は InternalInputTransport 経由で InputDispatcher に接続する。
 * - Input の切替・画面離脱・破棄では押下を解放し、RDP セッションは終了しない。
 */
internal class W2inInputView(
    private val activity: Activity,
    private val openTransport: (InternalInputTransport.Ownership) -> InternalInputTransport,
) : LinearLayout(activity) {
    private val store = W2inPackageStore(activity)
    private val approvals = W2inApprovals(activity)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var empty: TextView
    private lateinit var content: FrameLayout

    private var webView: WebView? = null
    private var webRuntime: W2inWebRuntime? = null
    private var session: W2inSession? = null
    private var transport: InternalInputTransport? = null
    private var running: W2inPackageStore.Installed? = null
    private var generation = 0L
    private var suspended = false
    private var recovered = false
    private var pendingOpen: Any? = null
    private var pendingSave: Pair<Any, String>? = null

    var onClose: (() -> Unit)? = null

    /** Reports a package that just became the running Input (including after import). */
    var onPackageStarted: ((W2inPackageStore.Installed) -> Unit)? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(0xff101418.toInt())
        buildUi()
    }

    private fun buildUi() {
        val header = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dp(4), activity.dp(2), activity.dp(4), activity.dp(2))
        }
        title = TextView(activity).apply {
            textSize = 12f
            setTextColor(0xffd6e2ea.toInt())
            setPadding(activity.dp(4), 0, activity.dp(4), 0)
        }
        status = TextView(activity).apply {
            textSize = 10f
            setTextColor(0xff8fa3b0.toInt())
            maxLines = 2
        }
        val import = action("取込") { startImport() }
        val list = action("一覧") { showPackages() }
        val close = action("閉じる") { onClose?.invoke() }
        header.addView(LinearLayout(activity).apply {
            orientation = VERTICAL
            addView(title)
            addView(status)
        }, LayoutParams(0, -2, 1f))
        for (item in listOf(import, list, close)) {
            header.addView(item, LayoutParams(activity.dp(48), -2).apply { marginStart = activity.dp(2) })
        }
        addView(header)

        content = FrameLayout(activity)
        empty = TextView(activity).apply {
            text = "取り込んだ W2IN Input はありません。\n「取込」から .w2in ファイルを選択してください。"
            gravity = Gravity.CENTER
            setTextColor(0xff8fa3b0.toInt())
            textSize = 12f
            setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(12))
        }
        content.addView(empty, FrameLayout.LayoutParams(-1, -1))
        addView(content, LayoutParams(-1, 0, 1f))
        updateTitle()
    }

    private fun action(label: String, run: () -> Unit): TextView = TextView(activity).apply {
        text = label
        textSize = 11f
        gravity = Gravity.CENTER
        minHeight = activity.dp(38)
        setTextColor(0xffd6e2ea.toInt())
        setBackgroundColor(0xff1d2a33.toInt())
        setOnClickListener { run() }
    }

    fun show() {
        recoverOnce()
        visibility = View.VISIBLE
        webView?.onResume()
        val current = session
        if (current != null && suspended) {
            // Resume the same package state; only input ownership was released.
            suspended = false
            current.setForeground(true)
            current.reconnect()
        } else {
            val active = store.active()
            if (active != null && session == null) approveAndRun(active)
        }
        updateTitle()
    }

    /** Runs or resumes exactly this package. A different package replaces the session. */
    fun activate(installed: W2inPackageStore.Installed) {
        recoverOnce()
        visibility = View.VISIBLE
        webView?.onResume()
        val current = session
        if (current != null && running?.directory == installed.directory) {
            if (suspended) {
                suspended = false
                current.setForeground(true)
                current.reconnect()
            }
        } else {
            approveAndRun(installed)
        }
        updateTitle()
    }

    /**
     * Releases input ownership and pauses the page without destroying it. The same
     * package can be resumed later without regenerating the WebView.
     */
    fun suspendInput() {
        val current = session
        if (current != null && !suspended) {
            webView?.onPause()
            current.setForeground(false)
            current.disconnectTransport("input menu")
            suspended = true
        }
    }

    fun currentPackage(): W2inPackageStore.Installed? = running

    fun packages(): List<W2inPackageStore.Installed> = store.list()

    fun importPackageFromPicker() = startImport()

    fun managePackages() = showPackages()

    private fun recoverOnce() {
        if (recovered) return
        recovered = true
        val recovery = store.recover()
        if (recovery.rolledBack.isNotEmpty() || recovery.completed.isNotEmpty()) {
            Log.i(
                "SWingRdpW2in",
                "package recovery: completed=${recovery.completed.size} rolledBack=${recovery.rolledBack.size}",
            )
        }
    }

    /**
     * Hides the pane without destroying the package. Input ownership is released so
     * the built-in trackpad or Legacy TCP can be used, and the WebView is paused.
     */
    fun hide() {
        if (visibility == View.GONE) return
        val current = session
        if (current != null) {
            webView?.onPause()
            current.setForeground(false)
            current.disconnectTransport("input pane hidden")
            suspended = true
        }
        visibility = View.GONE
    }

    fun onResume() {
        if (suspended) return
        webView?.onResume()
        session?.setForeground(true)
    }

    fun onPause() {
        session?.setForeground(false)
        webView?.onPause()
    }

    fun onDestroy() {
        stopSession()
    }

    private fun updateTitle() {
        val active = running ?: store.active()
        title.text = if (active == null) "W2IN Input"
        else "${active.identity.name} ${active.identity.version}"
        if (session == null) status.text = if (active == null) "" else "停止中"
    }

    // ---- package management ----

    private fun startImport() {
        // `.w2in` has no registered MIME type; the content is validated on import.
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        try {
            activity.startActivityForResult(intent, REQUEST_IMPORT)
        } catch (_: Exception) {
            toast("ファイル選択を開けません")
        }
    }

    private fun importPackage(uri: Uri) {
        val bytes = try {
            readBounded(uri, W2in.MAX_PACKAGE_BYTES.toLong())
        } catch (error: Exception) {
            alert("取り込めません", error.message ?: "ファイルを読み取れません")
            return
        }
        val prepared = try {
            store.prepare(bytes, "document:$uri")
        } catch (_: W2inPackageStore.AmbiguousTarget) {
            alert("取り込めません", "同じパッケージIDの未署名インストールが複数あります。先に整理してください。")
            return
        } catch (error: W2inPackageStore.AlreadyInstalled) {
            alert(
                "取り込み済み",
                "同じ内容は ${error.installed.identity.version} として導入済みです。版の管理から切り替えてください。",
            )
            return
        } catch (error: Exception) {
            alert("取り込めません", "W2IN パッケージとして検証できません: ${error.message}")
            return
        }

        val assessment = prepared.assessment
        val message = buildString {
            append(prepared.next.identity.name).append(' ').append(prepared.next.identity.version)
            prepared.target?.let { append("\n現在: ").append(it.identity.version) }
            append("\n判定: ").append(updateLabel(assessment.mode))
            if (assessment.trust != PackageTrustRelation.SAME_SIGNER) {
                append("\n信頼主体: ").append(trustLabel(assessment.trust))
                append("\n権限・保存データ・WebView origin は引き継がれません。")
            } else if (assessment.keepsStorageNamespace) {
                append("\n保存データ: 維持")
            }
            if (assessment.addedPermissions.isNotEmpty()) {
                append("\n新しい権限: ").append(assessment.addedPermissions.joinToString())
            }
            if (assessment.removedPermissions.isNotEmpty()) {
                append("\n外れた権限: ").append(assessment.removedPermissions.joinToString())
            }
            if (assessment.sameContent) append("\n同じ内容が既にあります。")
            if (assessment.mode == PackageUpdateMode.DOWNGRADE) {
                append("\n古い版へ戻すため、明示的な確認が必要です。")
            }
            if (assessment.requiresDataMigrationDecision) {
                append("\n保存データの移行は別途の承認が必要です。")
            }
        }
        AlertDialog.Builder(activity)
            .setTitle("W2IN Input の確認")
            .setMessage(message)
            .setPositiveButton(if (assessment.mode == PackageUpdateMode.INSTALL) "導入" else "適用") { _, _ ->
                commitPrepared(prepared)
            }
            .setNegativeButton("取消") { _, _ -> store.discard(prepared) }
            .setOnCancelListener { store.discard(prepared) }
            .show()
    }

    private fun commitPrepared(prepared: W2inPackageStore.Prepared) {
        val installed = try {
            store.commit(prepared)
        } catch (error: Exception) {
            store.discard(prepared)
            alert("適用できません", error.message ?: "更新に失敗しました。旧版は維持されています。")
            return
        }
        updateTitle()
        val previous = prepared.target
        if (prepared.assessment.requiresDataMigrationDecision && previous != null &&
            W2inPackageStorage.hasData(
                activity,
                previous.identity.id,
                previous.identity.signerKeySha256,
                previous.installId,
            )
        ) {
            AlertDialog.Builder(activity)
                .setTitle("保存データの移行")
                .setMessage(
                    "旧版の W2IN 専用保存データを新しい信頼主体へコピーできます。" +
                        "元データは残ります。WebView の localStorage 等は移行されません。",
                )
                .setPositiveButton("移行する") { _, _ ->
                    try {
                        val count = W2inPackageStorage.copyInto(
                            activity,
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
                    approveAndRun(installed)
                }
                .setNegativeButton("移行しない") { _, _ -> approveAndRun(installed) }
                .setOnCancelListener { approveAndRun(installed) }
                .show()
        } else {
            approveAndRun(installed)
        }
    }

    private fun updateLabel(mode: PackageUpdateMode): String = when (mode) {
        PackageUpdateMode.INSTALL -> "新規導入"
        PackageUpdateMode.UPDATE -> "更新"
        PackageUpdateMode.REINSTALL -> "再導入（同一版または比較不能）"
        PackageUpdateMode.DOWNGRADE -> "ダウングレード"
        PackageUpdateMode.TRUST_CHANGE -> "信頼主体の変更（通常の更新ではありません）"
    }

    private fun trustLabel(relation: PackageTrustRelation): String = when (relation) {
        PackageTrustRelation.SAME_SIGNER -> "同一署名鍵"
        PackageTrustRelation.SIGNER_CHANGED -> "署名鍵が変更"
        PackageTrustRelation.SIGNATURE_REMOVED -> "署名が削除"
        PackageTrustRelation.SIGNATURE_ADDED -> "未署名から署名付き"
        PackageTrustRelation.UNSIGNED_TO_UNSIGNED -> "未署名（同一インストールID）"
        PackageTrustRelation.UNSIGNED_INSTALL_CHANGED -> "未署名のインストールIDが変更"
    }

    private fun showPackages() {
        val packages = store.list()
        if (packages.isEmpty()) {
            toast("取り込んだ Input はありません")
            return
        }
        val active = store.active()
        val labels = packages.map {
            (if (active?.directory == it.directory) "● " else "") +
                it.identity.name + " " + it.identity.version +
                (if (it.identity.signatureVerified) "（署名済み）" else "（未署名）")
        }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle("W2IN Input")
            .setItems(labels) { _, index -> showPackage(packages[index]) }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun showPackage(installed: W2inPackageStore.Installed) {
        val approved = approvals.approved(installed)
        val icon = installed.iconFile?.takeIf { it.isFile }
            ?.let { android.graphics.BitmapFactory.decodeFile(it.absolutePath) }
            ?.let { android.graphics.drawable.BitmapDrawable(activity.resources, it) }
        val details = buildString {
            append("ID: ").append(installed.identity.id).append('\n')
            append("版: ").append(installed.identity.version).append('\n')
            append("発行元: ").append(installed.identity.publisherName ?: "未指定").append('\n')
            append("署名: ").append(
                if (installed.identity.signatureVerified) "検証済み ${installed.identity.signerKeyId ?: ""}"
                else if (installed.signature.present) "未検証" else "なし",
            ).append('\n')
            append("現行: ").append(if (store.isCurrent(installed)) "はい" else "いいえ（保持版）").append('\n')
            append("版数: ").append(store.versionsOf(installed).size).append('\n')
            append("保存データ: ").append(
                if (W2inPackageStorage.hasData(
                        activity,
                        installed.identity.id,
                        installed.identity.signerKeySha256,
                        installed.installId,
                    )
                ) "あり" else "なし",
            ).append('\n')
            if (installed.manifest.permissionRequests.isNotEmpty()) {
                append("権限:\n")
                for (request in installed.manifest.permissionRequests) {
                    append(if (request.permission in approved) "  ✓ " else "  - ")
                    append(request.permission.wire)
                    append(if (request.required) "（必須）" else "（任意）")
                    if (request.reason.isNotEmpty()) append(": ").append(request.reason)
                    append('\n')
                }
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(installed.identity.name)
            .setIcon(icon)
            .setMessage(details)
            .setPositiveButton("実行") { _, _ -> approveAndRun(installed) }
            .setNeutralButton("管理") { _, _ -> showManagement(installed) }
            .setNegativeButton("削除") { _, _ -> confirmDelete(installed) }
            .show()
    }

    private fun showManagement(installed: W2inPackageStore.Installed) {
        val hasData = W2inPackageStorage.hasData(
            activity,
            installed.identity.id,
            installed.identity.signerKeySha256,
            installed.installId,
        )
        val items = arrayOf(
            "版の管理（${store.versionsOf(installed).size}）",
            "権限の承認・取消（${approvals.approved(installed).size}/${installed.manifest.permissionRequests.size}）",
            if (hasData) "保存データを削除" else "保存データなし",
        )
        AlertDialog.Builder(activity)
            .setTitle(installed.identity.name)
            .setItems(items) { _, index ->
                when (index) {
                    0 -> showVersions(installed)
                    1 -> showPermissions(installed)
                    else -> if (hasData) confirmDeleteStorage(installed)
                }
            }
            .setNegativeButton("閉じる", null)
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
        AlertDialog.Builder(activity)
            .setTitle("権限の承認・取消")
            .setMultiChoiceItems(labels, checked) { _, index, value -> checked[index] = value }
            .setPositiveButton("適用") { _, _ ->
                val selected = requests.filterIndexed { index, _ -> checked[index] }
                    .map { it.permission }.toSet()
                approvals.set(installed, selected)
                if (running?.identity?.id == installed.identity.id) {
                    session?.updateGrants(selected)
                }
                toast("権限を更新しました")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun confirmDeleteStorage(installed: W2inPackageStore.Installed) {
        AlertDialog.Builder(activity)
            .setTitle("保存データを削除")
            .setMessage("${installed.identity.name} の W2IN 専用保存データを削除します。元に戻せません。")
            .setPositiveButton("削除") { _, _ ->
                W2inPackageStorage.delete(
                    activity,
                    installed.identity.id,
                    installed.identity.signerKeySha256,
                    installed.installId,
                )
                toast("保存データを削除しました")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showVersions(installed: W2inPackageStore.Installed) {
        val versions = store.versionsOf(installed)
        val labels = versions.map {
            it.identity.version +
                (if (store.isCurrent(it)) "（現行）" else "") +
                (if (running?.directory == it.directory) "（実行中）" else "")
        }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle("版の管理")
            .setItems(labels) { _, index ->
                val version = versions[index]
                if (store.isCurrent(version)) {
                    approveAndRun(version)
                    return@setItems
                }
                AlertDialog.Builder(activity)
                    .setTitle("ロールバック")
                    .setMessage(
                        "${version.identity.version} を現行に戻します。" +
                            "保存データの互換性は保証されません。",
                    )
                    .setPositiveButton("切り替え") { _, _ ->
                        if (running?.identity?.id == installed.identity.id) stopSession()
                        store.rollback(version)
                        approveAndRun(version)
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun confirmDelete(installed: W2inPackageStore.Installed) {
        if (!store.isCurrent(installed)) {
            AlertDialog.Builder(activity)
                .setTitle("保持版を削除")
                .setMessage(
                    "${installed.identity.name} ${installed.identity.version} を削除します。保存データは残ります。",
                )
                .setPositiveButton("削除") { _, _ ->
                    store.deleteVersion(installed)
                    updateTitle()
                }
                .setNegativeButton("取消", null)
                .show()
            return
        }
        val hasData = W2inPackageStorage.hasData(
            activity,
            installed.identity.id,
            installed.identity.signerKeySha256,
            installed.installId,
        )
        AlertDialog.Builder(activity)
            .setTitle("Input を削除")
            .setMessage(
                "${installed.identity.name} の全版と現行参照を削除します。" +
                    "他の署名主体の版は別に残ります。",
            )
            .setPositiveButton("Input のみ") { _, _ -> deletePackage(installed, false) }
            .setNeutralButton(if (hasData) "データも削除" else "データなし") { _, _ ->
                if (hasData) deletePackage(installed, true)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun deletePackage(installed: W2inPackageStore.Installed, deleteStorage: Boolean) {
        if (running?.identity?.id == installed.identity.id) stopSession()
        if (deleteStorage) {
            W2inPackageStorage.delete(
                activity,
                installed.identity.id,
                installed.identity.signerKeySha256,
                installed.installId,
            )
        }
        store.uninstall(installed)
        approvals.revokeAll(installed)
        updateTitle()
    }

    private fun approveAndRun(installed: W2inPackageStore.Installed) {
        val pending = approvals.pending(installed)
        if (pending.isEmpty()) {
            run(installed)
            return
        }
        val requests = installed.manifest.permissionRequests.filter { it.permission in pending }
        val message = buildString {
            append(installed.identity.name).append(" は次の権限を要求しています。\n\n")
            for (request in requests) {
                append(if (request.required) "必須: " else "任意: ")
                append(request.permission.runtimeDescription)
                if (request.reason.isNotEmpty()) append("\n  ").append(request.reason)
                append('\n')
            }
            if (installed.identity.signerKeySha256 == null) {
                append("\nこのパッケージは未署名です。提供元を確認してください。")
            }
        }
        AlertDialog.Builder(activity)
            .setTitle("Input の権限")
            .setMessage(message)
            .setPositiveButton("すべて許可") { _, _ ->
                approvals.approve(installed, pending.toSet())
                run(installed)
            }
            .setNeutralButton("必須のみ") { _, _ ->
                approvals.approve(installed, requests.filter { it.required }.map { it.permission }.toSet())
                run(installed)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---- runtime ----

    private fun run(installed: W2inPackageStore.Installed) {
        stopSession()
        generation++
        val frame = generation
        suspended = false
        running = installed
        store.select(installed)
        onPackageStarted?.invoke(installed)
        updateTitle()

        val view = WebView(activity)
        webView = view
        content.addView(view, FrameLayout.LayoutParams(-1, -1))
        empty.visibility = View.GONE

        val transport = openTransport(InternalInputTransport.Ownership.TAKE_OVER)
        this.transport = transport
        val runtime = W2inWebRuntime(
            activity,
            view,
            { message -> bridge(message) },
            { level, message -> Log.println(if (level == "error") Log.ERROR else Log.INFO, "SWingRdpW2in", message) },
            { onRendererGone(frame) },
        )
        webRuntime = runtime
        runtime.configure()

        val created = W2inSession(
            identity = installed.identity,
            declaredPermissions = installed.manifest.permissionRequests,
            approvedPermissions = approvals.approved(installed),
            transport = transport,
            storage = W2inPackageStorage(
                activity,
                installed.identity.id,
                installed.identity.signerKeySha256,
                installed.installId,
            ),
            hostServices = W2inHostServices(activity, documents),
            listener = object : W2inSession.Listener {
                override fun toWeb(message: JSONObject) {
                    webRuntime?.sendToWeb(message.toString())
                }

                override fun onTransportState(state: TransportState, detail: String?) {
                    main.post {
                        if (frame != generation) return@post
                        status.text = "入力: " + state.name.lowercase() + (detail?.let { " · $it" } ?: "")
                    }
                }

                override fun onLog(level: String, message: String) {
                    Log.println(if (level == "error") Log.ERROR else Log.INFO, "SWingRdpW2in", message)
                }

                override fun onSecurityNotice(notice: SecurityNotice) {
                    Log.w("SWingRdpW2in", notice.message)
                }
            },
            initialViewport = viewport(view),
        )
        session = created
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (frame == generation) created.setViewport(viewport(view))
        }
        runtime.load(installed) {
            if (frame != generation) return@load
            created.setViewport(viewport(view))
            created.setForeground(true)
        }
        created.start()
    }

    private fun bridge(message: String): JSONObject =
        session?.handleWebMessage(message)
            ?: JSONObject().put("ok", false)
                .put("error", JSONObject().put("code", "NOT_ACTIVE").put("message", "session is not running"))

    private fun onRendererGone(frame: Long) {
        main.post {
            if (frame != generation) return@post
            stopSession()
            empty.text = "WebView のプロセスが終了しました。Input を再実行してください。"
            empty.visibility = View.VISIBLE
        }
    }

    private fun stopSession() {
        generation++
        suspended = false
        val current = session
        session = null
        running = null
        current?.setForeground(false)
        current?.stop("input pane closed")
        transport?.stop()
        transport = null
        webView?.let { content.removeView(it) }
        webRuntime?.destroy()
        webRuntime = null
        webView = null
        pendingOpen = null
        pendingSave = null
        empty.text = "取り込んだ W2IN Input はありません。\n「取込」から .w2in ファイルを選択してください。"
        empty.visibility = View.VISIBLE
        updateTitle()
    }

    private fun viewport(view: WebView): Viewport {
        val metrics = resources.displayMetrics
        val density = metrics.density.coerceAtLeast(0.1f)
        val width = (view.width / density).toInt().coerceAtLeast(1)
        val height = (view.height / density).toInt().coerceAtLeast(1)
        val orientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            "landscape" else "portrait"
        return Viewport(
            widthCss = width,
            heightCss = height,
            devicePixelRatio = density.toDouble(),
            densityDpi = metrics.densityDpi,
            orientation = orientation,
            displayId = view.display?.displayId ?: 0,
            insetBottomCss = imeInsetCss(view, density),
        )
    }

    /**
     * The pane is already laid out inside the system-bar insets, so only the IME can
     * cover it. Compute the overlap between the IME and this view in CSS pixels.
     */
    private fun imeInsetCss(view: WebView, density: Float): Double {
        val insets = view.rootWindowInsets ?: return 0.0
        val ime = insets.getInsets(WindowInsets.Type.ime())
        if (ime.bottom == 0) return 0.0
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val windowHeight = view.rootView.height
        val viewBottom = location[1] + view.height
        val overlapped = (ime.bottom - (windowHeight - viewBottom)).coerceAtLeast(0)
        return (overlapped / density).toDouble().coerceAtMost((view.height / density).toDouble())
    }

    // ---- document / activity results ----

    private val documents = object : W2inHostServices.DocumentDelegate {
        override fun openDocument(requestId: Any, mimeTypes: List<String>): Boolean {
            if (pendingOpen != null) return false
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
            return try {
                pendingOpen = requestId
                activity.startActivityForResult(intent, REQUEST_OPEN)
                true
            } catch (_: Exception) {
                pendingOpen = null
                false
            }
        }

        override fun saveDocument(
            requestId: Any,
            suggestedName: String,
            mimeType: String,
            text: String,
        ): Boolean {
            if (pendingSave != null) return false
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mimeType)
                .putExtra(Intent.EXTRA_TITLE, suggestedName)
            return try {
                pendingSave = requestId to text
                activity.startActivityForResult(intent, REQUEST_SAVE)
                true
            } catch (_: Exception) {
                pendingSave = null
                false
            }
        }
    }

    /** Returns true when this view consumed the result. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        when (requestCode) {
            REQUEST_IMPORT -> {
                val uri = data?.data
                if (resultCode == Activity.RESULT_OK && uri != null) importPackage(uri)
                return true
            }
            REQUEST_OPEN -> {
                val requestId = pendingOpen ?: return false
                pendingOpen = null
                val uri = data?.data
                if (resultCode != Activity.RESULT_OK || uri == null) {
                    session?.deliverDocumentResult(requestId, "open", ok = false, cancelled = true)
                    return true
                }
                try {
                    val text = String(readBounded(uri, W2in.MAX_DOCUMENT_BYTES.toLong()), Charsets.UTF_8)
                    session?.deliverDocumentResult(
                        requestId,
                        "open",
                        ok = true,
                        name = displayName(uri),
                        mimeType = activity.contentResolver.getType(uri),
                        text = text,
                        size = text.toByteArray(Charsets.UTF_8).size,
                    )
                } catch (error: Exception) {
                    session?.deliverDocumentResult(
                        requestId,
                        "open",
                        ok = false,
                        error = error.message ?: "read failed",
                    )
                }
                return true
            }
            REQUEST_SAVE -> {
                val pending = pendingSave ?: return false
                pendingSave = null
                val uri = data?.data
                if (resultCode != Activity.RESULT_OK || uri == null) {
                    session?.deliverDocumentResult(pending.first, "save", ok = false, cancelled = true)
                    return true
                }
                try {
                    val bytes = pending.second.toByteArray(Charsets.UTF_8)
                    activity.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: throw IOException("output is unavailable")
                    session?.deliverDocumentResult(
                        pending.first,
                        "save",
                        ok = true,
                        name = displayName(uri),
                        mimeType = activity.contentResolver.getType(uri),
                        size = bytes.size,
                    )
                } catch (error: Exception) {
                    session?.deliverDocumentResult(
                        pending.first,
                        "save",
                        ok = false,
                        error = error.message ?: "write failed",
                    )
                }
                return true
            }
        }
        return false
    }

    // ---- helpers ----

    private fun readBounded(uri: Uri, limit: Long): ByteArray {
        val input = activity.contentResolver.openInputStream(uri) ?: throw IOException("unreadable")
        return input.use {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw IOException("ファイルが大きすぎます")
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun displayName(uri: Uri): String? = try {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    } catch (_: Exception) {
        null
    }

    private fun alert(title: String, message: String) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(message)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private fun android.content.Context.dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_IMPORT = 4091
        private const val REQUEST_OPEN = 4092
        private const val REQUEST_SAVE = 4093
    }
}
