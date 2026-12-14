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
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import dev.swingrdp.app.R
import dev.swingrdp.w2in.W2inInputView
import java.util.function.Consumer

class DisplayActivity : Activity(), SurfaceHolder.Callback {
    private val rdp = HostRuntime.rdp
    private val uiPrefs by lazy { getSharedPreferences("interface", MODE_PRIVATE) }
    private var profiles = mutableListOf<ProfileStore.Profile>()
    private var profileStoreAvailable = true
    private var showingProfiles = false
    private var hidePanel = false
    private var resumed = false
    private var ratio = 47
    private var certificateDialog: AlertDialog? = null
    private lateinit var root: LinearLayout
    private lateinit var profilePage: ConnectionPage
    private lateinit var inputSelection: InputSelection
    private lateinit var workspace: WorkspacePanes
    private lateinit var foldObserver: FoldWindowObserver
    private var expandedViewport = false
    private lateinit var input: InputPane
    private lateinit var inputArea: LinearLayout
    private lateinit var runtimePane: RuntimePane
    private lateinit var w2inInput: W2inInputView
    private var w2inShown = false
    private var displayedTarget: InputUiState.Target? = null
    private lateinit var inputStatus: TextView
    private lateinit var display: FrameLayout
    private lateinit var screen: SurfaceView
    private lateinit var cursor: CursorOverlay
    private val cursorObserver = Consumer<RdpController.Pointer?> { cursor.show(it) }
    private lateinit var status: TextView
    private lateinit var homeHeader: View
    private lateinit var returnSession: View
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
        homeHeader = label("SWingRDP", 25f, R.color.text_strong).apply {
            setTypeface(null, 1)
            setPadding(dp(4), dp(6), dp(4), dp(8))
        }
        root.addView(homeHeader)
        returnSession = action(getString(R.string.ux_return_session), true) { showWorkspace() }
        root.addView(returnSession)
        status = label("", 13f, R.color.text_muted).apply {
            setPadding(dp(6), dp(3), dp(6), dp(8))
            setTextIsSelectable(true)
        }
        root.addView(status)

        inputSelection = InputSelection(this)
        profilePage = ConnectionPage(this, ::connect, ::saveProfiles, { inputSelection.show() }, ::showAdvancedSettings)
        profilePage.load(profiles, profileStoreAvailable, state?.getBundle("connectionForm"))
        root.addView(profilePage, LinearLayout.LayoutParams(-1, 0, 1f))

        workspace = WorkspacePanes(this).apply {
            placement = WorkspacePanes.Placement.entries.firstOrNull { it.name == uiPrefs.getString("inputPlacement", null) }
                ?: WorkspacePanes.Placement.AUTO
        }
        foldObserver = FoldWindowObserver(this) { folding -> workspace.folding = folding }
        display = FrameLayout(this).apply { setBackgroundColor(0xff0d141b.toInt()) }
        screen = SurfaceView(this).apply {
            if (android.os.Build.VERSION.SDK_INT >= 34) setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
        }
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
            contentDescription = getString(R.string.ux_session_menu)
            minHeight = dp(44)
            minimumHeight = dp(44)
        }
        display.addView(workspaceMenu, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END))
        workspace.addView(display)
        runtimePane = RuntimePane(this).apply { visibility = View.GONE }
        w2inInput = W2inInputView(
            this,
            openTransport = { ownership ->
                HostRuntime.openW2inInput(ownership) { enabled -> input.setDisplayTouch(enabled) }
            },
        ).apply {
            visibility = View.GONE
            onClose = { closeW2in() }
        }
        input.onW2in = { openW2in() }
        inputArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(runtimePane, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(w2inInput, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        workspace.addView(inputArea)
        inputArea.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            if (right > left && bottom > top) RuntimePane.reportViewport(this, right - left, bottom - top)
        }
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))
        inputStatus = label("", 12f, R.color.text_muted).apply { visibility = View.GONE }
        root.addView(inputStatus)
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
        outState.putBundle("connectionForm", profilePage.state())
        super.onSaveInstanceState(outState)
    }

    private fun renderState(message: String) {
        val live = rdp.isActive
        val session = live && !showingProfiles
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
        returnSession.visibility = if (live && showingProfiles) View.VISIBLE else View.GONE
        if (!session) inputSelection.dismiss()
        status.visibility = if (status.text.isEmpty() || (session && rdp.isConnected)) View.GONE else View.VISIBLE
        window.insetsController?.let { controller ->
            if (session && (hidePanel || uiPrefs.getBoolean("immersiveSession", false))) {
                controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsets.Type.systemBars())
            } else controller.show(WindowInsets.Type.systemBars())
        }
        profilePage.visibility = if (session) View.GONE else View.VISIBLE
        val workspaceVisibility = if (session) View.VISIBLE else View.GONE
        if (workspace.visibility != workspaceVisibility) {
            workspace.visibility = workspaceVisibility
            updateSurface()
        }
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
            if (updated == profiles || saveProfiles(updated)) profilePage.updateTrust(profiles, approved)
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
            .setPositiveButton("照合済み・接続") { _, _ ->
                startSessionService()
                rdp.retryWithCertificate(address, fingerprint)
            }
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

    private fun saveProfiles(next: MutableList<ProfileStore.Profile>): Boolean {
        try { ProfileStore.save(this, next) }
        catch (_: Exception) {
            AlertDialog.Builder(this).setTitle("接続先を保存できません").setPositiveButton("閉じる", null).show()
            return false
        }
        profiles = next
        return true
    }

    private fun connect(profile: ProfileStore.Profile, password: String) {
        if (rdp.isActive) {
            if (rdp.lastAddress() == profile.address()) showWorkspace()
            else AlertDialog.Builder(this).setMessage("別の接続が使用中です。切断後に接続先を変更してください。")
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        start(profile, password)
    }

    private fun start(profile: ProfileStore.Profile, password: String) {
        window.insetsController?.hide(WindowInsets.Type.ime())
        showingProfiles = false
        val side = root.width > root.height
        val inputWeight = if (ratio == 47) 27f / 58f else ratio / 100f
        val widthHint = if (side && !hidePanel) (root.width * (1 - inputWeight)).toInt() else root.width
        val heightHint = if (!side && !hidePanel) (root.height * (1 - inputWeight)).toInt() else root.height
        val (width, height) = DesktopSize.request(profile.resolution, widthHint, heightHint)
        startSessionService()
        rdp.start(profile.address(), password, width, height, filesDir.absolutePath)
    }

    private fun startSessionService() {
        if (!RdpSessionService.start(this)) {
            android.widget.Toast.makeText(this, R.string.ux_background_unavailable, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !uiPrefs.getBoolean("requestedSessionNotification", false)) {
            uiPrefs.edit().putBoolean("requestedSessionNotification", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun showWorkspace() { showingProfiles = false; rdp.observe(observer) }
    private fun showMenu(anchor: View) {
        if (!rdp.isActive) return
        PopupMenu(this, anchor).apply {
            menu.add(if (hidePanel) R.string.ux_split_screen else R.string.ux_fullscreen).setOnMenuItemClickListener {
                hidePanel = !hidePanel
                applySplit()
                rdp.observe(observer)
                true
            }
            menu.add(R.string.ux_switch_input).setOnMenuItemClickListener {
                workspace.inputSelectorRegion()?.let { region -> inputSelection.show(workspace, region) }
                true
            }
            menu.add(R.string.ux_display_settings).setOnMenuItemClickListener { showSettings(); true }
            menu.add(R.string.ux_connection_screen).setOnMenuItemClickListener { showingProfiles = true; rdp.observe(observer); true }
            menu.add(R.string.ux_reconnect).setOnMenuItemClickListener { rdp.reconnect(); true }
            menu.add(R.string.ux_disconnect).setOnMenuItemClickListener { rdp.stop(); true }
            show()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        HostRuntime.resumeInput(this)
        rdp.trace("activity-resumed")
        updateSurface()
        InputUiState.restore(this)
        runtimePane.refresh()
        w2inInput.onResume()
        profilePage.showInput(inputSelection.currentTitle())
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
        if (target != null && w2inShown) {
            // The legacy Runtime became the active input; do not keep two input surfaces.
            w2inShown = false
            w2inInput.hide()
        }
        input.visibility = if (!w2inShown && target == null) View.VISIBLE else View.GONE
        runtimePane.visibility = if (!w2inShown && target != null) View.VISIBLE else View.GONE
        profilePage.showInput(inputSelection.currentTitle())
        renderInputStatus()
    }

    private fun openW2in() {
        if (w2inShown) return
        w2inShown = true
        input.release()
        input.visibility = View.GONE
        runtimePane.visibility = View.GONE
        w2inInput.show()
    }

    private fun closeW2in() {
        if (!w2inShown) return
        w2inShown = false
        w2inInput.hide()
        renderInputState()
    }

    private fun renderInputStatus() {
        val state = InputUiState.snapshot()
        inputStatus.visibility = if (workspace.visibility == View.VISIBLE && !hidePanel &&
            (state.target != null || state.tcp != LoopbackInputServer.Connection.OFF)) View.VISIBLE else View.GONE
        inputStatus.text = state.failure ?: "${state.effective()} · ${state.route()}"
    }

    private fun showAdvancedSettings() {
        val form = settingsForm()
        fun section(title: Int) {
            form.addView(label(getString(title), 16f, R.color.text_strong).apply {
                setTypeface(null, 1)
                setPadding(0, dp(16), 0, dp(6))
            })
        }
        section(R.string.ux_general)
        form.addView(Switch(this).apply {
            setText(R.string.ux_hide_system_bars)
            isChecked = uiPrefs.getBoolean("immersiveSession", false)
            setOnCheckedChangeListener { _, enabled ->
                uiPrefs.edit().putBoolean("immersiveSession", enabled).apply()
                rdp.observe(observer)
            }
        })
        section(R.string.ux_rdp)
        form.addView(action(getString(R.string.ux_connection_options)) { profilePage.showConnectionOptions() })
        section(R.string.ux_display_layout)
        addDisplaySettings(form)
        section(R.string.ux_input_interaction)
        addInputSettings(form)
        section(R.string.ux_input_apks)
        form.addView(action(getString(R.string.ux_manage_local_apks)) { startActivity(InputCatalogActivity.manageIntent(this)) })
        section(R.string.ux_runtime_management)
        form.addView(action(getString(R.string.ux_install_runtime)) { startActivity(InputCatalogActivity.runtimeIntent(this)) })
        section(R.string.ux_app_info)
        form.addView(label("SWingRDP " + packageManager.getPackageInfo(packageName, 0).versionName))
        form.addView(action(getString(R.string.ux_releases)) {
            val uri = android.net.Uri.parse("https://github.com/KAKURITU-P/SWingRDP/releases")
            try { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            catch (_: android.content.ActivityNotFoundException) {
                AlertDialog.Builder(this).setMessage(uri.toString()).setPositiveButton(android.R.string.ok, null).show()
            }
        })
        form.addView(action(getString(R.string.ux_licenses)) { showLicenses() })
        showSettingsDialog(R.string.ux_advanced, form)
    }

    private fun showLicenses() {
        val files = assets.list("licenses").orEmpty().sorted()
        AlertDialog.Builder(this).setTitle(R.string.ux_licenses).setItems(files.toTypedArray()) { _, index ->
            val file = files[index]
            val content = assets.open("licenses/$file").bufferedReader().use { it.readText() }
            val form = settingsForm().apply { addView(label(content, 12f)) }
            AlertDialog.Builder(this).setTitle(file).setView(ScrollView(this).apply { addView(form) })
                .setPositiveButton(android.R.string.ok, null).show()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun settingsForm() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(6), dp(18), dp(12))
    }

    private fun showSettingsDialog(title: Int, form: LinearLayout) {
        AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private fun showSettings() {
        val form = settingsForm()
        addDisplaySettings(form)
        showSettingsDialog(R.string.ux_display_settings, form)
    }

    private fun addDisplaySettings(form: LinearLayout) {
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
    }

    private fun addInputSettings(form: LinearLayout) {
        form.addView(action(getString(R.string.ux_builtin_settings)) { input.showSettings() })
        val legacy = Switch(this).apply {
            setText(R.string.ux_legacy_tcp)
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
        form.addView(label(getString(R.string.ux_legacy_explanation), 12f, R.color.text_muted))
    }

    private fun updateSurface() {
        val target = screen.holder.surface
        if (resumed && workspace.isShown && target.isValid) rdp.attach(screen, target)
        else rdp.detach(screen)
    }

    override fun surfaceCreated(holder: SurfaceHolder) { updateSurface() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { updateSurface() }
    override fun surfaceDestroyed(holder: SurfaceHolder) { rdp.detach(screen) }

    override fun onPause() {
        resumed = false
        w2inInput.onPause()
        HostRuntime.pauseInput(this)
        input.release()
        rdp.detach(screen)
        rdp.trace("activity-paused")
        super.onPause()
    }

    @Deprecated("Back closes the W2IN pane before the session screen")
    override fun onBackPressed() {
        if (w2inShown) {
            closeW2in()
            return
        }
        super.onBackPressed()
    }

    @Deprecated("Activity result for the W2IN input pane")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (::w2inInput.isInitialized && w2inInput.onActivityResult(requestCode, resultCode, data)) return
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onStart() { super.onStart(); foldObserver.start() }
    override fun onStop() { inputSelection.dismiss(); foldObserver.stop(); input.release(); super.onStop() }
    override fun onDestroy() {
        if (::w2inInput.isInitialized) w2inInput.onDestroy()
        inputSelection.dismiss()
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
