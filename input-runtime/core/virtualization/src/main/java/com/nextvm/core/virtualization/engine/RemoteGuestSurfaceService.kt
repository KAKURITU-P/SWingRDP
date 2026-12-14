// SPDX-License-Identifier: Apache-2.0
package com.nextvm.core.virtualization.engine

import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/** Phase 2 only. The guest Activity and this bound service run in the same runtime slot. */
open class RemoteGuestSurfaceService : Service() {
    private val messenger = Messenger(Handler(Looper.getMainLooper(), ::handle))
    private var client: Messenger? = null
    private var viewHost: SurfaceControlViewHost? = null
    private var container: FrameLayout? = null
    private var windowRouting: GuestWindowRouting? = null
    private var onGuestChanged: ((RemoteGuestContent.Article) -> Unit)? = null
    private val clientDeath = IBinder.DeathRecipient { Handler(mainLooper).post { release() } }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    private fun handle(message: Message): Boolean {
        val expectedUid = try { packageManager.getPackageUid(HOST, 0) }
        catch (_: android.content.pm.PackageManager.NameNotFoundException) { return false }
        if (message.sendingUid != expectedUid || message.replyTo == null) return false
        if (message.what == STOP) {
            val activity = RemoteGuestContent.current()?.activity
            if (activity != null && activity.intent.getStringExtra(RemoteGuestContent.PACKAGE) == message.data.getString("guest")) {
                release()
                activity.finishAndRemoveTask()
            }
            return true
        }
        if (message.what == CLOSE && client?.binder == message.replyTo.binder) {
            release()
            return true
        }
        if (message.what != OPEN) return false
        val data = message.data
        val width = data.getInt("width")
        val height = data.getInt("height")
        val token = data.getBinder("hostToken")
        val display = getSystemService(DisplayManager::class.java)?.getDisplay(data.getInt("displayId"))
        val article = RemoteGuestContent.current()
        val instance = data.getString("instance")
        if (width !in 1..8192 || height !in 1..8192 ||
            token == null || display == null || article == null || article.activity.intent.getStringExtra(RemoteGuestContent.PACKAGE) != data.getString("guest") ||
            (instance != null && article.activity.intent.getStringExtra(com.nextvm.core.model.VirtualIntentExtras.INSTANCE_ID) != instance)) {
            reply(message, FAILED, Bundle().apply { putString("reason", "guest or surface unavailable") })
            return true
        }
        release()
        try {
            val replyChannel = message.replyTo
            val generation = message.arg1
            replyChannel.binder.linkToDeath(clientDeath, 0)
            client = replyChannel
            GuestViewport.apply(article.activity.resources, intArrayOf(width, height, data.getInt("density")))
            val root = ObservedContent(article.activity) { root ->
                if (instance != null && container === root && client?.binder == replyChannel.binder) {
                    reply(replyChannel, generation, DRAWN, Bundle().apply { putString("instance", instance) })
                }
            }.apply {
                setOnApplyWindowInsetsListener { _, _ -> android.view.WindowInsets.CONSUMED }
            }
            container = root
            val routing = GuestWindowRouting(root)
            windowRouting = routing
            fun attach(guest: RemoteGuestContent.Article) {
                GuestViewport.apply(guest.activity.resources, intArrayOf(width, height, data.getInt("density")))
                root.removeAllViews()
                root.addView(guest.view, FrameLayout.LayoutParams(-1, -1))
                routing.select(guest.activity)
            }
            attach(article)
            val listener: (RemoteGuestContent.Article) -> Unit = { changed ->
                if (changed.activity.intent.getStringExtra(RemoteGuestContent.PACKAGE) == data.getString("guest") &&
                    (instance == null || changed.activity.intent.getStringExtra(com.nextvm.core.model.VirtualIntentExtras.INSTANCE_ID) == instance)) attach(changed)
            }
            onGuestChanged = listener
            RemoteGuestContent.listener = listener
            @Suppress("DEPRECATION")
            val owner = SurfaceControlViewHost(this, display, token)
            viewHost = owner
            owner.setView(root, width, height)
            val surface = owner.surfacePackage
            val result = Bundle().apply {
                putParcelable("surface", surface)
                putInt("runtimeUid", Process.myUid())
                putString("guest", article.activity.intent.getStringExtra(RemoteGuestContent.PACKAGE))
            }
            try { reply(message, READY, result) }
            finally { surface?.release() }
        } catch (error: RuntimeException) {
            Log.e(TAG, "Could not create the remote view", error)
            release()
            reply(message, FAILED, Bundle().apply { putString("reason", error.javaClass.simpleName) })
        } catch (_: RemoteException) {
            release()
        }
        return true
    }

    private fun reply(request: Message, what: Int, data: Bundle) = reply(request.replyTo, request.arg1, what, data)

    private fun reply(receiver: Messenger, generation: Int, what: Int, data: Bundle) {
        try {
            receiver.send(Message.obtain(null, what).apply {
                arg1 = generation
                setData(data)
            })
        } catch (_: RemoteException) {
            release()
        }
    }

    private fun release() {
        client?.binder?.let {
            try { it.unlinkToDeath(clientDeath, 0) }
            catch (_: java.util.NoSuchElementException) { }
        }
        client = null
        if (RemoteGuestContent.listener === onGuestChanged) RemoteGuestContent.listener = null
        onGuestChanged = null
        windowRouting?.close()
        windowRouting = null
        viewHost?.release()
        viewHost = null
        container?.removeAllViews()
        container = null
    }

    override fun onUnbind(intent: Intent): Boolean {
        release()
        return false
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    private class ObservedContent(context: Context, private val onDrawn: (ObservedContent) -> Unit) : FrameLayout(context) {
        private var firstDraw = true
        private var moveCount = 0
        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            if (firstDraw && width > 0 && height > 0) {
                firstDraw = false
                onDrawn(this)
                Log.i(TAG, "guest draw uid=${Process.myUid()} pane=${width}x$height")
            }
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val handled = super.dispatchTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> moveCount = 0
                MotionEvent.ACTION_MOVE -> moveCount++
                MotionEvent.ACTION_UP -> Log.i(TAG, "android touch handled=$handled moves=$moveCount")
            }
            return handled
        }
    }

    private companion object {
        const val TAG = "SWingRdpPhase2Runtime"
        const val HOST = "dev.swingrdp.app"
        const val OPEN = 1
        const val CLOSE = 2
        const val READY = 3
        const val FAILED = 4
        const val STOP = 5
        const val DRAWN = 6
    }
}

class RemoteGuestSurfaceServiceSlot1 : RemoteGuestSurfaceService()

class RemoteGuestSurfaceServiceSlot2 : RemoteGuestSurfaceService()
class RemoteGuestSurfaceServiceSlot3 : RemoteGuestSurfaceService()
class RemoteGuestSurfaceServiceSlot4 : RemoteGuestSurfaceService()
class RemoteGuestSurfaceServiceSlot5 : RemoteGuestSurfaceService()
class RemoteGuestSurfaceServiceSlot6 : RemoteGuestSurfaceService()
class RemoteGuestSurfaceServiceSlot7 : RemoteGuestSurfaceService()

internal object RemoteGuestContent {
    const val EXTRA = "dev.swingrdp.phase4.REMOTE_GUEST"
    const val PACKAGE = "dev.swingrdp.input.GUEST_PACKAGE"
    const val RETURN_TO_CALLER = "dev.swingrdp.input.RETURN_TO_CALLER"
    data class Article(val activity: Activity, val view: View)
    private var currentArticle: Article? = null
    var listener: ((Article) -> Unit)? = null

    fun inherit(activity: Activity, guestPackage: String) {
        val previous = current()?.activity?.intent ?: return
        val next = activity.intent ?: return
        if (next.hasExtra(EXTRA) || guestPackage != previous.getStringExtra(PACKAGE)) return
        next.putExtra(EXTRA, true)
        next.putExtra(PACKAGE, guestPackage)
        next.putExtra(RETURN_TO_CALLER, previous.getBooleanExtra(RETURN_TO_CALLER, false))
        next.putExtra(GuestViewport.EXTRA, previous.getIntArrayExtra(GuestViewport.EXTRA))
    }

    fun current(): Article? = currentArticle?.takeUnless { it.activity.isDestroyed }

    fun takeIfRequested(activity: Activity): Boolean {
        if (activity.intent.getStringExtra(PACKAGE).isNullOrEmpty() ||
            !activity.intent.getBooleanExtra(EXTRA, false)) return false
        val parent = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
        val view = parent.getChildAt(0) ?: return false
        parent.removeView(view)
        val article = Article(activity, view)
        currentArticle = article
        listener?.invoke(article)
        activity.window.decorView.post {
            if (!activity.isFinishing) {
                if (!activity.intent.getBooleanExtra(RETURN_TO_CALLER, false)) {
                    activity.startActivity(
                        Intent().setClassName("dev.swingrdp.app", "dev.swingrdp.integration.DisplayActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                }
                activity.moveTaskToBack(true)
            }
        }
        Log.i("SWingRdpPhase2Runtime", "guest content ready; runtimeUid=${Process.myUid()}")
        return true
    }
}
