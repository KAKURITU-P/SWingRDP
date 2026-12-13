/*
 * Connection form, profile actions, and view styling adapt WingRDP MainActivity.kt
 * and ProfileStore.kt (KAKURITU-P/WingRDP, f2656aa0c01b873eceffe755f3270c03134f9019).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import dev.swingrdp.app.R
import java.util.function.Consumer

class DisplayActivity : Activity(), SurfaceHolder.Callback {
    private val rdp = HostRuntime.rdp
    private val uiPrefs by lazy { getSharedPreferences("interface", MODE_PRIVATE) }
    private var profiles = mutableListOf<ProfileStore.Profile>()
    private var profileStoreAvailable = true
    private var showingProfiles = false
    private var hidePanel = false
    private var ratio = 47
    private var certificateDialog: AlertDialog? = null
    private lateinit var root: LinearLayout
    private lateinit var profilesList: LinearLayout
    private lateinit var profilePage: ScrollView
    private lateinit var workspace: WorkspacePanes
    private lateinit var foldObserver: FoldWindowObserver
    private var expandedViewport = false
    private lateinit var input: InputPane
    private lateinit var inputArea: LinearLayout
    private lateinit var runtimePane: RuntimePane
    private var displayedTarget: InputUiState.Target? = null
    private lateinit var inputStatus: TextView
    private lateinit var display: FrameLayout
    private lateinit var screen: SurfaceView
    private lateinit var cursor: CursorOverlay
    private val cursorObserver = Consumer<RdpController.Pointer?> { cursor.show(it) }
    private lateinit var status: TextView
    private lateinit var subtitle: TextView
    private lateinit var menuButton: View
    private lateinit var homeHeader: View
    private lateinit var homeNavigation: View
    private var immersive = false
    private val selectionListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == "selected_input_slot" || key == "selected_input_hash" || key == "selected_input_package")
            InputUiState.restore(this)
    }
    private val observer = Consumer<String> { message -> renderState(message) }
    private val inputObserver: () -> Unit = ::renderInputState

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        expandedViewport = resources.configuration.screenWidthDp >= 600
        ratio = readSplitRatio()
        showingProfiles = state?.getBoolean("profiles") ?: false
        hidePanel = state?.getBoolean("fullDisplay") ?: false
        try { profiles = ProfileStore.load(this) }
        catch (_: Exception) { profileStoreAvailable = false }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.app_bg))
            setOnApplyWindowInsetsListener { view, insets ->
                val edge = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(edge.left + dp(12), edge.top + dp(5), edge.right + dp(12), edge.bottom + dp(8))
                insets
            }
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(4))
        }
        val identity = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("SWingRDP", 25f, R.color.text_strong).also { it.setTypeface(null, 1) })
            subtitle = label("接続先", 14f, R.color.text_muted)
            addView(subtitle)
        }
        header.addView(identity, LinearLayout.LayoutParams(0, -2, 1f))
        menuButton = action("メニュー") { showMenu(it) }
        header.addView(menuButton)
        homeHeader = header
        root.addView(header)
        status = label("", 13f, R.color.text_muted).apply {
            setPadding(dp(6), dp(3), dp(6), dp(8))
            setTextIsSelectable(true)
        }
        root.addView(status)

        profilesList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        profilePage = ScrollView(this).apply { addView(profilesList, FrameLayout.LayoutParams(-1, -2)) }
        root.addView(profilePage, LinearLayout.LayoutParams(-1, 0, 1f))

        workspace = WorkspacePanes(this).apply {
            placement = WorkspacePanes.Placement.entries.firstOrNull { it.name == uiPrefs.getString("inputPlacement", null) }
                ?: WorkspacePanes.Placement.AUTO
        }
        foldObserver = FoldWindowObserver(this) { folding -> workspace.folding = folding }
        display = FrameLayout(this).apply { setBackgroundColor(0xff0d141b.toInt()) }
        screen = SurfaceView(this)
        screen.holder.addCallback(this)
        display.addView(screen, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        cursor = CursorOverlay(this)
        cursor.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        display.addView(cursor, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        screen.setOnTouchListener { view, event ->
            displayedTarget == null && input.desktopTouch(event, view.width, view.height, rdp.desktopWidth(), rdp.desktopHeight())
        }
        screen.setOnHoverListener { view, event ->
            displayedTarget == null && input.desktopTouch(event, view.width, view.height, rdp.desktopWidth(), rdp.desktopHeight())
        }
        display.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitDisplay() }
        input = InputPane(this)
        screen.setOnGenericMotionListener { view, event ->
            displayedTarget == null && input.desktopTouch(event, view.width, view.height, rdp.desktopWidth(), rdp.desktopHeight())
        }
        val workspaceMenu = action("⋮") { showMenu(it) }.apply {
            contentDescription = "接続メニューとInput切替"
            minHeight = dp(44)
            minimumHeight = dp(44)
        }
        display.addView(workspaceMenu, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END))
        workspace.addView(display)
        runtimePane = RuntimePane(this).apply { visibility = View.GONE }
        inputArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(runtimePane, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        workspace.addView(inputArea)
        inputArea.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            if (right > left && bottom > top) RuntimePane.reportViewport(this, right - left, bottom - top)
        }
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))
        inputStatus = label("", 12f, R.color.text_muted).apply { visibility = View.GONE }
        root.addView(inputStatus)
        homeNavigation = LinearLayout(this).apply {
            addWeighted(action("接続先", true) { profilePage.smoothScrollTo(0, 0) })
            addWeighted(action("Input") { openCatalog() })
            addWeighted(action("設定") { showSettingsMenu() })
        }
        root.addView(homeNavigation)

        workspace.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val width = right - left
            val expanded = width >= dp(600)
            if (width > 0 && expanded != expandedViewport) {
                expandedViewport = expanded
                ratio = readSplitRatio()
                workspace.post { applySplit() }
            }
        }
        applySplit()
        setContentView(root)
        renderProfiles()
        rdp.observe(observer)
        rdp.observePointer(cursorObserver)
        InputUiState.restore(this)
        InputUiState.useRenderer(runtimePane)
        InputUiState.observe(inputObserver)
        uiPrefs.registerOnSharedPreferenceChangeListener(selectionListener)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("profiles", showingProfiles)
        outState.putBoolean("fullDisplay", hidePanel)
        super.onSaveInstanceState(outState)
    }

    private fun renderState(message: String) {
        val live = rdp.isActive
        val session = live && !showingProfiles
        subtitle.text = if (session) "接続ワークスペース" else "接続先"
        status.text = when {
            message == "Connected" -> "接続中"
            message == "Disconnected" -> if (profileStoreAvailable) "" else "保存済みの接続先を読み込めません。"
            message.startsWith("Connecting") -> "RDP サーバーへ接続しています…"
            message.startsWith("Disconnecting") -> "切断しています…"
            "certificate rejected:" in message -> "サーバー証明書を信頼できません。接続先の証明書を確認してください。\n受信した SHA-256\n" + message.substringAfter("certificate rejected:").trim()
            "TLS negotiation failed" in message -> "TLS 接続に失敗しました。接続先・ポート・サーバーの TLS 設定を確認してください。 (0x00020008)"
            "connection or login failed" in message -> "RDP 接続を開始できませんでした。接続先と認証情報を確認してください。 " + message.substringAfterLast("failed ")
            "cancelled" in message || message.endsWith(": disconnected") -> "切断しました"
            message.startsWith("Enter connection") -> "保存済みの接続先を選択してください。"
            else -> message
        }
        homeHeader.visibility = if (session) View.GONE else View.VISIBLE
        homeNavigation.visibility = if (session) View.GONE else View.VISIBLE
        status.visibility = if (status.text.isEmpty() || (session && rdp.isConnected)) View.GONE else View.VISIBLE
        window.insetsController?.let { controller ->
            if (session && immersive) {
                controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            } else controller.show(WindowInsets.Type.systemBars())
        }
        profilePage.visibility = if (session) View.GONE else View.VISIBLE
        workspace.visibility = if (session) View.VISIBLE else View.GONE
        input.connected(rdp.isConnected)
        InputUiState.connected(rdp.isConnected)
        renderInputStatus()
        fitDisplay()
        if (!session) input.release()
        rdp.takeCertificateToSave()?.let { approved ->
            val updated = profiles.map { profile ->
                if (profile.host.equals(approved.host(), ignoreCase = true) && profile.port == approved.port())
                    profile.copy(fingerprint = approved.fingerprint())
                else profile
            }.toMutableList()
            if (updated != profiles) saveProfiles(updated)
        }
        if (rdp.offeredCertificate().length == 64 && certificateDialog == null) showCertificateReview()
        if (session) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun showCertificateReview() {
        val fingerprint = rdp.offeredCertificate()
        val address = rdp.lastAddress()
        val previous = address.fingerprint()
        val reason = if (previous.isEmpty()) "この証明書を通常の信頼チェーンで検証できませんでした。"
            else "この接続先の登録済み SHA-256 と一致しません。"
        val note = "$reason\n\n接続先\n" + address.host() + " · " + address.port() + "\n\n" +
            "提示された SHA-256\n$fingerprint\n\n" +
            "サーバー管理者と指紋を照合してください。承認後に接続に成功すると、この接続先に記録します。"
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (previous.isEmpty()) "サーバー証明書を確認" else "証明書の変更を確認")
            .setMessage(note)
            .setNegativeButton("キャンセル") { _, _ -> rdp.dismissCertificate(fingerprint) }
            .setPositiveButton("照合済み・接続") { _, _ -> rdp.retryWithCertificate(address, fingerprint) }
            .setOnCancelListener { rdp.dismissCertificate(fingerprint) }
            .create()
        certificateDialog = dialog
        dialog.setOnDismissListener { if (certificateDialog === dialog) certificateDialog = null }
        dialog.show()
        dialog.findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)
    }

    private fun ratioKey() = if (expandedViewport) "inputPercentExpanded" else "inputPercentCompact"
    private fun readSplitRatio() = uiPrefs.getInt(ratioKey(), uiPrefs.getInt("inputPercent", 47)).coerceIn(25, 65)

    private fun applySplit() {
        workspace.splitPercent = ratio
        inputArea.visibility = if (hidePanel) View.GONE else View.VISIBLE
        if (hidePanel) input.release()
        if (::inputStatus.isInitialized) renderInputStatus()
    }

    private fun fitDisplay() {
        val width = display.width
        val height = display.height
        if (width == 0 || height == 0) return
        val aspect = rdp.desktopAspect()
        workspace.desktopAspect = aspect
        val w = minOf(width, (height * aspect).toInt()).coerceAtLeast(1)
        val h = minOf(height, (width / aspect).toInt()).coerceAtLeast(1)
        val params = screen.layoutParams
        if (params.width != w || params.height != h) {
            screen.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
            cursor.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        }
    }

    private fun renderProfiles() {
        profilesList.removeAllViews()
        profilesList.addView(action("接続先を追加", true) { editProfile(null) })
        if (profiles.isEmpty()) {
            profilesList.addView(label("接続先を追加すると、ここから接続できます。", 14f, R.color.text_muted).apply {
                setPadding(dp(8), dp(18), dp(8), dp(10))
            })
        }
        profiles.forEachIndexed { index, profile ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = box()
                setPadding(dp(12), dp(9), dp(12), dp(7))
                addView(label(profile.name, 17f, R.color.text_strong).also { it.setTypeface(null, 1) })
                addView(label("${profile.host} · ${profile.port}", 13f, R.color.text_muted))
                addView(LinearLayout(this@DisplayActivity).apply {
                    addWeighted(action("接続", true) { connect(profile) })
                    addWeighted(action("編集") { editProfile(index) })
                })
            }
            profilesList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
        }
    }

    private fun editProfile(index: Int?) {
        if (!profileStoreAvailable) {
            status.text = "接続先の保存領域を読み込めません。"
            status.visibility = View.VISIBLE
            return
        }
        val original = index?.let { profiles[it] }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), dp(4))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        fun field(hint: String, value: String, kind: Int = InputType.TYPE_CLASS_TEXT) =
            EditText(this).apply {
                this.hint = hint
                inputType = kind
                setSingleLine(true)
                isSaveEnabled = false
                setText(value)
                form.addView(this)
            }
        val name = field("接続先の名前", original?.name.orEmpty())
        val host = field("ホスト名または IP アドレス", original?.host.orEmpty())
        val port = field("ポート", (original?.port ?: ProfileStore.DEFAULT_PORT).toString(), InputType.TYPE_CLASS_NUMBER)
        val user = field("ユーザー名", original?.user.orEmpty())
        val domain = field("ドメイン（任意）", original?.domain.orEmpty())
        val password = field("パスワード", original?.password.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val remember = Switch(this).apply {
            text = "パスワードを端末内に保存"
            isChecked = !original?.password.isNullOrEmpty()
            form.addView(this)
        }
        form.addView(label("RDP デスクトップの解像度・アスペクト比"))
        val values = DesktopSize.modes
        val selected = original?.resolution ?: "auto"
        val custom = field("幅:高さ または 幅×高さ（xで区切る）", selected.takeUnless { it in values }.orEmpty())
        val picker = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@DisplayActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("自動", "16:9", "16:10", "4:3", "21:9", "比率を指定", "1920 × 1080", "1600 × 900",
                    "1280 × 720", "ピクセル数を指定"))
            setSelection(values.indexOf(selected).takeIf { it >= 0 } ?: if (':' in selected) 5 else 9)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    custom.visibility = if (values[position].startsWith("custom")) View.VISIBLE else View.GONE
                }
            }
        }
        form.addView(picker, form.indexOfChild(custom))
        form.addView(label("変更は次の接続から有効です。表示と入力の分割比率は設定メニューで変更できます。", 12f, R.color.text_muted))
        val pin = field("確認済み証明書の SHA-256（任意）", original?.fingerprint.orEmpty())
        form.addView(label("通常は証明書の信頼チェーンを検証します。例外を登録する場合は管理者と SHA-256 を照合してください。", 12f, R.color.text_muted))
        val scroll = ScrollView(this).apply { addView(form) }
        val builder = AlertDialog.Builder(this).setTitle(if (original == null) "接続先を追加" else "接続先を編集")
            .setView(scroll).setNegativeButton("キャンセル", null).setPositiveButton("保存", null)
        if (index != null) builder.setNeutralButton("削除") { _, _ ->
            AlertDialog.Builder(this).setTitle("この接続先を削除しますか？")
                .setMessage(original?.name).setNegativeButton("キャンセル", null).setPositiveButton("削除") { _, _ ->
                    saveProfiles(profiles.toMutableList().apply { removeAt(index) })
                }.show()
        }
        val dialog = builder.create()
        dialog.setOnDismissListener { password.setText("") }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val address = try { ConnectionFields.parse(host.text.toString(), port.text.toString(),
                user.text.toString(), domain.text.toString()) }
            catch (error: IllegalArgumentException) { host.error = error.message; return@setOnClickListener }
            val fingerprint = ProfileStore.normalizeFingerprint(pin.text.toString())
            if (fingerprint == null) { pin.error = "SHA-256 の16進数64桁を入力してください"; return@setOnClickListener }
            val mode = values[picker.selectedItemPosition]
            val requested = if (mode.startsWith("custom")) custom.text.toString() else mode
            val normalized = DesktopSize.normalize(requested)
            if (normalized == null || (mode == "custom ratio" && ':' !in normalized) ||
                (mode == "custom pixels" && 'x' !in normalized)) {
                custom.error = if (mode == "custom ratio") "幅:高さの形式で入力してください"
                    else "640×480〜3840×2160の範囲で、幅x高さを入力してください"
                return@setOnClickListener
            }
            val profile = ProfileStore.Profile(name.text.toString().trim().ifEmpty { address.host() },
                address.host(), address.user(), if (remember.isChecked) password.text.toString() else "",
                address.port(), address.domain(), normalized,
                if (original != null && fingerprint == original.fingerprint &&
                    (!address.host().equals(original.host, ignoreCase = true) || address.port() != original.port))
                    "" else fingerprint)
            val next = profiles.toMutableList().apply { if (index == null) add(profile) else set(index, profile) }
            if (saveProfiles(next)) dialog.dismiss()
        }
    }

    private fun saveProfiles(next: MutableList<ProfileStore.Profile>): Boolean {
        try { ProfileStore.save(this, next) }
        catch (_: Exception) {
            AlertDialog.Builder(this).setTitle("接続先を保存できません").setPositiveButton("閉じる", null).show()
            return false
        }
        profiles = next
        renderProfiles()
        return true
    }

    private fun connect(profile: ProfileStore.Profile) {
        if (rdp.isActive) {
            if (rdp.lastAddress() == profile.address()) showWorkspace()
            else AlertDialog.Builder(this).setMessage("別の接続が使用中です。切断後に接続先を変更してください。")
                .setPositiveButton("閉じる", null).show()
            return
        }
        if (profile.password.isNotEmpty()) { start(profile, profile.password); return }
        val password = EditText(this).apply {
            hint = "パスワード"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val dialog = AlertDialog.Builder(this).setTitle(profile.name).setView(password)
            .setNegativeButton("キャンセル", null)
            .setPositiveButton("接続") { _, _ -> start(profile, password.text.toString()) }.create()
        dialog.setOnDismissListener { password.setText("") }
        dialog.show()
    }

    private fun start(profile: ProfileStore.Profile, password: String) {
        showingProfiles = false
        val side = root.width > root.height
        val inputWeight = if (ratio == 47) 27f / 58f else ratio / 100f
        val widthHint = if (side && !hidePanel) (root.width * (1 - inputWeight)).toInt() else root.width
        val heightHint = if (!side && !hidePanel) (root.height * (1 - inputWeight)).toInt() else root.height
        val (width, height) = DesktopSize.request(profile.resolution, widthHint, heightHint)
        rdp.start(profile.address(), password, width, height, filesDir.absolutePath)
    }

    private fun showWorkspace() { showingProfiles = false; rdp.observe(observer) }
    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            if (rdp.isActive) {
                menu.add("接続画面").setOnMenuItemClickListener { showWorkspace(); true }
                menu.add(if (immersive) "システムバーを表示" else "全画面にする").setOnMenuItemClickListener {
                    immersive = !immersive
                    rdp.observe(observer)
                    true
                }
                menu.add("接続先一覧").setOnMenuItemClickListener { showingProfiles = true; rdp.observe(observer); true }
                menu.add(if (hidePanel) "入力パネルを表示" else "表示を拡大").setOnMenuItemClickListener {
                    hidePanel = !hidePanel; applySplit(); true
                }
                menu.add("再接続").setOnMenuItemClickListener { rdp.reconnect(); true }
                menu.add("切断").setOnMenuItemClickListener { rdp.stop(); true }
            } else {
                menu.add("前回の接続に再接続").setOnMenuItemClickListener { rdp.reconnect(); true }
            }
            menu.add("Input切替").setOnMenuItemClickListener { openCatalog(); true }
            menu.add(if (rdp.isActive) "Display設定" else "設定").setOnMenuItemClickListener {
                if (rdp.isActive) showSettings() else showSettingsMenu()
                true
            }
            show()
        }
    }

    private fun openCatalog() {
        input.release()
        startActivity(Intent(this, InputCatalogActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        InputUiState.restore(this)
        runtimePane.refresh()
    }

    private fun renderInputState() {
        val state = InputUiState.snapshot()
        val target = state.target?.takeIf { state.showGuest }
        if (target != displayedTarget) {
            input.release()
            displayedTarget = target
            runtimePane.onPicture = target?.let { selected ->
                { picture, reason -> InputUiState.frame(this, runtimePane, selected, picture, reason) }
            }
            runtimePane.select(target?.packageName, target?.slot ?: -1, stopPrevious = !state.updating)
        }
        input.visibility = if (target == null) View.VISIBLE else View.GONE
        runtimePane.visibility = if (target == null) View.GONE else View.VISIBLE
        renderInputStatus()
    }

    private fun renderInputStatus() {
        val state = InputUiState.snapshot()
        inputStatus.visibility = if (workspace.visibility == View.VISIBLE && !hidePanel &&
            (state.target != null || state.tcp != LoopbackInputServer.Connection.OFF)) View.VISIBLE else View.GONE
        inputStatus.text = state.failure ?: "${state.effective()} · ${state.route()}"
    }

    private fun showSettingsMenu() {
        AlertDialog.Builder(this).setTitle("設定").setItems(arrayOf("Display", "Input", "Runtime管理")) { _, index ->
            when (index) {
                0 -> showSettings()
                1 -> showInputSettings()
                2 -> startActivity(InputCatalogActivity.runtimeIntent(this))
            }
        }.setNegativeButton("閉じる", null).show()
    }

    private fun showSettings() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
        }
        val placements = WorkspacePanes.Placement.entries
        form.addView(label("表示とInputの配置"))
        val placement = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@DisplayActivity, android.R.layout.simple_spinner_dropdown_item,
                placements.map { it.label })
            setSelection(placements.indexOf(workspace.placement))
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, index: Int, id: Long) {
                    workspace.placement = placements[index]
                    uiPrefs.edit().putString("inputPlacement", placements[index].name).apply()
                }
            }
        }
        form.addView(placement)
        if (workspace.inHingeLayout) form.addView(label("現在はヒンジを避ける配置が優先されます。", 12f, R.color.text_muted))
        val value = label(if (expandedViewport) "広いウィンドウでの面積" else "コンパクトなウィンドウでの面積")
        form.addView(value)
        val ratioText = label("")
        form.addView(ratioText)
        fun ratioLabel() {
            ratioText.text = if (ratio == 47) "入力 : 表示 = 27 : 31（初期値）" else "入力 $ratio% / 表示 ${100 - ratio}%"
        }
        ratioLabel()
        val slider = SeekBar(this).apply { max = 40; progress = ratio - 25 }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) { uiPrefs.edit().putInt(ratioKey(), ratio).apply() }
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                ratio = progress + 25; ratioLabel(); applySplit()
            }
        })
        form.addView(slider)
        form.addView(action("初期比率に戻す") {
            slider.progress = 22; uiPrefs.edit().putInt(ratioKey(), 47).apply()
        })
        form.addView(label("RDPの要求解像度は接続先の編集画面で設定し、次回接続から反映します。", 12f, R.color.text_muted))
        form.addView(action("システムバーを表示／非表示") { immersive = !immersive; rdp.observe(observer) })
        form.addView(action("Input領域を表示／非表示") { hidePanel = !hidePanel; applySplit() })
        AlertDialog.Builder(this).setTitle("Display設定").setView(ScrollView(this).apply { addView(form) }).setPositiveButton("閉じる", null).show()
    }

    private fun showInputSettings() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
        }
        form.addView(action("内蔵Input設定") { input.showSettings() })
        val legacy = Switch(this).apply {
            text = "外部Inputを許可（ローカルTCP）"
            isChecked = HostRuntime.legacy.isEnabled
            setOnCheckedChangeListener { _, enabled ->
                if (!enabled) HostRuntime.legacy.close()
                else try { input.release(); HostRuntime.legacy.start() }
                catch (_: java.io.IOException) {
                    isChecked = false
                    AlertDialog.Builder(this@DisplayActivity).setMessage("TCP ポート 3390 を開けません。")
                        .setPositiveButton("閉じる", null).show()
                }
            }
        }
        form.addView(legacy)
        form.addView(label("同じ端末のアプリから 127.0.0.1:3390 に認証なしで接続できます。外部Inputを使う間だけ有効にしてください。", 12f, R.color.text_muted))
        AlertDialog.Builder(this).setTitle("Input設定").setView(ScrollView(this).apply { addView(form) }).setPositiveButton("閉じる", null).show()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = rdp.attach(screen, holder.surface)
    override fun surfaceDestroyed(holder: SurfaceHolder) = rdp.detach(screen)

    override fun onStart() { super.onStart(); foldObserver.start() }
    override fun onStop() { foldObserver.stop(); input.release(); super.onStop() }
    override fun onDestroy() {
        certificateDialog?.dismiss()
        InputUiState.unobserve(inputObserver)
        InputUiState.forgetRenderer(runtimePane)
        runtimePane.onPicture = null
        runtimePane.clear()
        rdp.detach(screen)
        rdp.unobserve(observer)
        rdp.unobservePointer(cursorObserver)
        uiPrefs.unregisterOnSharedPreferenceChangeListener(selectionListener)
        super.onDestroy()
    }
}
