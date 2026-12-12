// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.view.Gravity
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout

/** Host half of the Phase 4 SurfacePackage transport. Carries only Input rendering and its window token. */
internal class RuntimePane(context: Context) : FrameLayout(context), SurfaceHolder.Callback {
    private val status = context.label("", 14f).apply { gravity = Gravity.CENTER }
    private val surface = SurfaceView(context).apply { setZOrderOnTop(true) }
    private val main = Handler(Looper.getMainLooper(), ::receive)
    private val replies = Messenger(main)
    private var link: Link? = null
    private var slot = -1
    private var guest: String? = null
    private var runtimeUid = -1
    private var generation = 0
    private var valid = false
    private var attached = false
    private var retries = 0
    private var paneWidth = 0
    private var paneHeight = 0
    private val request = Runnable { sendOpen() }

    init {
        addView(status, LayoutParams(-1, -1, Gravity.CENTER))
        addView(surface, LayoutParams(0, 0, Gravity.CENTER))
        surface.holder.addCallback(this)
        addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val w = r - l
            val h = b - t
            if (w != paneWidth || h != paneHeight) {
                paneWidth = w
                paneHeight = h
                surface.layoutParams = LayoutParams(w, h, Gravity.CENTER)
            }
        }
    }

    fun select(packageName: String?, processSlot: Int) {
        if (packageName == guest && processSlot == slot) return
        clear(stop = true)
        guest = packageName
        slot = processSlot
        if (packageName == null) return
        runtimeUid = matchingUid(context)
        status.text = if (runtimeUid < 0) "対応する Input Runtime をインストールしてください"
            else if (slot !in 0..7) "カタログからInputを再適用してください" else "Input を準備しています…"
        if (runtimeUid < 0 || slot !in 0..7) return
        val connection = Link()
        link = connection
        val service = if (slot == 0) SERVICE else SERVICE + "Slot" + slot
        val intent = Intent().setComponent(ComponentName(PACKAGE, service))
        try { connection.bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
        catch (_: SecurityException) { connection.bound = false }
        if (!connection.bound) status.text = "Input Runtime に接続できません"
        refresh()
    }
    fun refresh() {
        if (guest == null || !valid || attached) return
        retries = 20
        main.removeCallbacks(request)
        sendOpen()
    }

    fun clear(stop: Boolean = false) {
        invalidateSurface(stop)
        link?.let { if (it.bound) context.unbindService(it) }
        link = null
        guest = null
        slot = -1
    }

    private fun invalidateSurface(stop: Boolean = false) {
        main.removeCallbacks(request)
        generation++
        attached = false
        status.visibility = View.VISIBLE
        val target = guest
        if (stop && target != null) link?.send(5, Bundle().apply { putString("guest", target) })
        else link?.send(2)
    }

    @Suppress("DEPRECATION")
    private fun sendOpen() {
        val target = guest ?: return
        val token = surface.hostToken ?: return
        val displayId = surface.display?.displayId ?: return
        if (!valid || attached || paneWidth == 0 || link?.remote == null) return
        val data = Bundle().apply {
            putBinder("hostToken", token)
            putInt("displayId", displayId)
            putInt("width", paneWidth)
            putInt("height", paneHeight)
            putInt("density", resources.displayMetrics.densityDpi)
            putString("guest", target)
        }
        generation++
        link?.send(1, data)
        if (retries-- > 0) main.postDelayed(request, 350)
        else status.text = "Input を表示できません。カタログからもう一度適用してください。"
    }

    private fun receive(message: Message): Boolean {
        if (message.sendingUid != runtimeUid || message.what != 3) return true
        val child = message.data.getParcelable("surface", SurfaceControlViewHost.SurfacePackage::class.java)
            ?: return true
        try {
            if (message.arg1 != generation || !valid || attached || message.data.getString("guest") != guest) return true
            surface.setChildSurfacePackage(child)
            attached = true
            main.removeCallbacks(request)
            status.visibility = View.GONE
            android.util.Log.i("SWingRdpRuntimePane", "attached " + guest + " uid=" + runtimeUid +
                " pane=" + paneWidth + "x" + paneHeight)
        } finally { child.release() }
        return true
    }

    override fun surfaceCreated(holder: SurfaceHolder) { valid = true; refresh() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        invalidateSurface()
        refresh()
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) { valid = false; invalidateSurface() }

    private inner class Link : ServiceConnection {
        var bound = false
        var remote: Messenger? = null
        override fun onServiceConnected(name: ComponentName, binder: IBinder) { if (link === this) { remote = Messenger(binder); refresh() } }
        override fun onServiceDisconnected(name: ComponentName) {
            remote = null
            attached = false
            status.text = "Input Runtime との接続が切れました"
            status.visibility = View.VISIBLE
            refresh()
        }
        fun send(what: Int, payload: Bundle = Bundle()) {
            try {
                remote?.send(Message.obtain(null, what).apply {
                    replyTo = replies
                    arg1 = generation
                    data = payload
                })
            } catch (_: RemoteException) { remote = null }
        }
    }

    companion object {
        private const val PACKAGE = "dev.swingrdp.input.runtime"
        private const val SERVICE = "com.nextvm.core.virtualization.engine.RemoteGuestSurfaceService"
        private const val SELECTED = "selected_input_hash"
        private const val GUEST = "selected_input_package"

        fun selection(context: Context): Pair<String?, String?> = context.getSharedPreferences("interface", 0).let {
            it.getString(SELECTED, null) to it.getString(GUEST, null)
        }
        private var latestViewport: IntArray? = null
        fun reportViewport(context: Context, width: Int, height: Int) {
            latestViewport = intArrayOf(width, height, context.resources.displayMetrics.densityDpi)
        }

        fun viewport(activity: Activity): IntArray {
            latestViewport?.let { return it.copyOf() }
            val metrics = activity.windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars()
                or android.view.WindowInsets.Type.displayCutout())
            val width = (bounds.width() - insets.left - insets.right).coerceAtLeast(1)
            val height = (bounds.height() - insets.top - insets.bottom).coerceAtLeast(1)
            val ratio = activity.getSharedPreferences("interface", 0).getInt("inputPercent", 47)
            val share = if (ratio == 47) 27f / 58 else ratio / 100f
            return intArrayOf(if (width > height) (width * share).toInt() else width,
                if (width > height) height else (height * share).toInt(), activity.resources.displayMetrics.densityDpi)
        }

        fun selectedSlot(context: Context): Int = context.getSharedPreferences("interface", 0).getInt("selected_input_slot", -1)

        fun remember(context: Context, entry: InputCatalog.Entry?, slot: Int) {
            context.getSharedPreferences("interface", 0).edit()
                .putString(SELECTED, entry?.sha256()).putString(GUEST, entry?.packageName())
                .putInt("selected_input_slot", slot).apply()
        }
        fun matchingUid(context: Context): Int = try {
            val manager = context.packageManager
            val uid = manager.getPackageUid(PACKAGE, 0)
            if (uid != android.os.Process.myUid() &&
                manager.checkSignatures(context.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH &&
                manager.getPackageInfo(PACKAGE, 0).longVersionCode >= 3 &&
                manager.getApplicationInfo(PACKAGE, 0).flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0
            ) uid else -1
        } catch (_: PackageManager.NameNotFoundException) { -1 }

        fun launch(activity: Activity, entry: InputCatalog.Entry, viewport: IntArray, result: android.os.ResultReceiver) {
            val uid = matchingUid(activity)
            check(uid >= 0)
            val uri = CatalogApkProvider.issue(activity, entry.sha256(), uid)
            val parcel = android.os.Parcel.obtain()
            val resultToken = try {
                result.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                android.os.ResultReceiver.CREATOR.createFromParcel(parcel)
            } finally { parcel.recycle() }
            val intent = Intent().setClassName(PACKAGE, "com.nextvm.app.SwingRdpStageOneActivity")
                .setData(uri).putExtra("guest", entry.packageName()).putExtra("viewport", viewport).putExtra("result", resultToken)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                activity.startActivity(intent)
            } catch (error: RuntimeException) {
                CatalogApkProvider.cancel(uri)
                throw error
            }
        }
    }
}
