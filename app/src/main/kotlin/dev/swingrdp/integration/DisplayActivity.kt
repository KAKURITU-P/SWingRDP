/*
 * Connection form, profile actions, and view styling adapt WingRDP MainActivity.kt
 * and ProfileStore.kt (KAKURITU-P/WingRDP, f2656aa0c01b873eceffe755f3270c03134f9019).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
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
    private lateinit var workspace: LinearLayout
    private lateinit var input: InputPane
    private lateinit var display: FrameLayout
    private lateinit var screen: SurfaceView
    private lateinit var status: TextView
    private lateinit var subtitle: TextView
    private lateinit var menuButton: View
    private val observer = Consumer<String> { message -> renderState(message) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ratio = uiPrefs.getInt("inputPercent", 47).coerceIn(25, 65)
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
        root.addView(header)
        status = label("", 13f, R.color.text_muted).apply {
            setPadding(dp(6), dp(3), dp(6), dp(8))
            setTextIsSelectable(true)
        }
        root.addView(status)

        profilesList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        profilePage = ScrollView(this).apply { addView(profilesList, FrameLayout.LayoutParams(-1, -2)) }
        root.addView(profilePage, LinearLayout.LayoutParams(-1, 0, 1f))

        workspace = LinearLayout(this)
        display = FrameLayout(this).apply { setBackgroundColor(0xff0d141b.toInt()) }
        screen = SurfaceView(this)
        screen.holder.addCallback(this)
        display.addView(screen, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        display.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitDisplay() }
        input = InputPane(this)
        workspace.addView(display)
        workspace.addView(input)
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))

        // Reflow for resized windows as well as for Activity recreation on rotation.
        workspace.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            val oldSide = or - ol > ob - ot
            val side = r - l > b - t
            if (oldSide != side && r > l && b > t) workspace.post { applySplit(side) }
        }
        applySplit(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        setContentView(root)
        renderProfiles()
        rdp.observe(observer)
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
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
        profilePage.visibility = if (session) View.GONE else View.VISIBLE
        workspace.visibility = if (session) View.VISIBLE else View.GONE
        input.connected(rdp.isConnected)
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

    private fun applySplit(sideBySide: Boolean = workspace.width > workspace.height) {
        workspace.orientation = if (sideBySide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val inputWeight = if (ratio == 47) 27f / 58f else ratio / 100f
        display.layoutParams = if (sideBySide) LinearLayout.LayoutParams(0, -1, 1f - inputWeight)
            else LinearLayout.LayoutParams(-1, 0, 1f - inputWeight)
        input.layoutParams = (if (sideBySide) LinearLayout.LayoutParams(0, -1, inputWeight)
            else LinearLayout.LayoutParams(-1, 0, inputWeight)).apply {
            if (sideBySide) marginStart = dp(6) else topMargin = dp(6)
        }
        input.visibility = if (hidePanel) View.GONE else View.VISIBLE
        if (hidePanel) input.release()
    }

    private fun fitDisplay() {
        val width = display.width
        val height = display.height
        if (width == 0 || height == 0) return
        val aspect = rdp.desktopAspect()
        val w = minOf(width, (height * aspect).toInt()).coerceAtLeast(1)
        val h = minOf(height, (width / aspect).toInt()).coerceAtLeast(1)
        val params = screen.layoutParams
        if (params.width != w || params.height != h) screen.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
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
        val resolution = field("解像度（auto または 1920x1080）", original?.resolution ?: "auto")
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
            val requested = resolution.text.toString().trim()
            val normalized = ProfileStore.normalizeResolution(requested)
            if (!requested.equals("auto", true) && normalized == "auto") {
                resolution.error = "640×480〜3840×2160の範囲を入力してください"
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
        val fixed = profile.resolution.split('x')
        val side = root.width > root.height
        val width = fixed.getOrNull(0)?.toIntOrNull() ?: if (side) root.width * (100 - ratio) / 100 else root.width
        val height = fixed.getOrNull(1)?.toIntOrNull() ?: if (side) root.height else root.height * (100 - ratio) / 100
        rdp.start(profile.address(), password, width, height, filesDir.absolutePath)
    }

    private fun showWorkspace() { showingProfiles = false; rdp.observe(observer) }
    private fun showMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            if (rdp.isActive) {
                menu.add("接続画面").setOnMenuItemClickListener { showWorkspace(); true }
                menu.add("接続先一覧").setOnMenuItemClickListener { showingProfiles = true; rdp.observe(observer); true }
                menu.add(if (hidePanel) "入力パネルを表示" else "表示を拡大").setOnMenuItemClickListener {
                    hidePanel = !hidePanel; applySplit(); true
                }
                menu.add("再接続").setOnMenuItemClickListener { rdp.reconnect(); true }
                menu.add("切断").setOnMenuItemClickListener { rdp.stop(); true }
            } else {
                menu.add("前回の接続に再接続").setOnMenuItemClickListener { rdp.reconnect(); true }
            }
            menu.add("Input カタログ").setOnMenuItemClickListener {
                input.release()
                startActivity(Intent(this@DisplayActivity, InputCatalogActivity::class.java))
                true
            }
            menu.add("設定").setOnMenuItemClickListener { showSettings(); true }
            show()
        }
    }

    private fun showSettings() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
        }
        val value = label("表示と入力の面積")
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
            override fun onStopTrackingTouch(bar: SeekBar) { uiPrefs.edit().putInt("inputPercent", ratio).apply() }
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                ratio = progress + 25; ratioLabel(); applySplit()
            }
        })
        form.addView(slider)
        form.addView(action("初期比率に戻す") {
            slider.progress = 22; uiPrefs.edit().putInt("inputPercent", 47).apply()
        })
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
        AlertDialog.Builder(this).setTitle("設定").setView(form).setPositiveButton("閉じる", null).show()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = rdp.attach(screen, holder.surface)
    override fun surfaceDestroyed(holder: SurfaceHolder) = rdp.detach(screen)

    override fun onStop() { input.release(); super.onStop() }
    override fun onDestroy() {
        certificateDialog?.dismiss()
        rdp.detach(screen)
        rdp.unobserve(observer)
        super.onDestroy()
    }
}
