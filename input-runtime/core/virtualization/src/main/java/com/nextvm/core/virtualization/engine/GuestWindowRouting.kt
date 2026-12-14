// SPDX-License-Identifier: Apache-2.0
package com.nextvm.core.virtualization.engine

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.os.IBinder
import android.util.Log
import android.view.View
import android.view.Window
import android.view.WindowManager
import com.nextvm.core.common.findField
import com.nextvm.core.common.findMethod
import java.util.concurrent.Executor
import java.util.function.Consumer

/** Attaches tokenless guest dialogs to the current embedded root using Android's WindowManager. */
internal class GuestWindowRouting(private val root: View) : AutoCloseable, View.OnAttachStateChangeListener {
    private var activity: Activity? = null
    private var binding: Binding? = null

    init { root.addOnAttachStateChangeListener(this) }

    fun select(next: Activity) {
        if (activity === next) return
        unbind()
        activity = next
        bind()
    }

    override fun onViewAttachedToWindow(view: View) = bind()
    override fun onViewDetachedFromWindow(view: View) = unbind()

    override fun close() {
        root.removeOnAttachStateChangeListener(this)
        unbind()
        activity = null
    }

    private fun bind() {
        val owner = activity ?: return
        val token = root.applicationWindowToken ?: return
        val display = root.display ?: return
        if (binding != null || owner.isDestroyed) return
        try {
            val activityManager = requireNotNull(findField(Activity::class.java, "mWindowManager")).apply { isAccessible = true }
            val original = activityManager.get(owner) as WindowManager
            val manager = owner.createDisplayContext(display).getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val setDefaultToken = requireNotNull(findMethod(manager.javaClass, "setDefaultToken", arrayOf(IBinder::class.java)))
                .apply { isAccessible = true }
            val globalType = Class.forName("android.view.WindowManagerGlobal")
            val global = requireNotNull(findMethod(globalType, "getInstance", emptyArray())).apply { isAccessible = true }.invoke(null)
            val add = requireNotNull(findMethod(globalType, "addWindowViewsListener", arrayOf(Executor::class.java, Consumer::class.java)))
                .apply { isAccessible = true }
            val remove = requireNotNull(findMethod(globalType, "removeWindowViewsListener", arrayOf(Consumer::class.java)))
                .apply { isAccessible = true }
            val setInsets = requireNotNull(findMethod(WindowManager.LayoutParams::class.java, "setSurfaceInsets",
                arrayOf(View::class.java, Boolean::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!)))
                .apply { isAccessible = true }

            // Dialog caches a real WindowManager and PhoneWindow expects the platform implementation.
            // An explicitly supplied token (including one from an anchored popup) remains authoritative.
            setDefaultToken.invoke(manager, token)
            val dialogs = mutableMapOf<View, Dialog?>()
            val listener = Consumer<List<View>> { views ->
                dialogs.keys.retainAll(views.toSet())
                for (view in views) {
                    val params = view.layoutParams as? WindowManager.LayoutParams ?: continue
                    if (view in dialogs || params.type != WindowManager.LayoutParams.TYPE_APPLICATION ||
                        params.token != token || view === root) continue
                    dialogs[view] = null
                    // The windowless layout positions content and touch bounds together only with zero shadow insets.
                    try {
                        val window = findField(view.javaClass, "mWindow")?.apply { isAccessible = true }?.get(view) as? Window
                        dialogs[view] = window?.callback as? Dialog
                        window?.setElevation(0f)
                        view.z = 0f
                        setInsets.invoke(params, view, true, false)
                        manager.updateViewLayout(view, params)
                        Log.i(TAG, "application window attached to embedded root")
                    } catch (failure: Exception) {
                        Log.w(TAG, "could not align embedded window insets", failure)
                    }
                }
            }
            add.invoke(global, Executor { it.run() }, listener)
            try { activityManager.set(owner, manager) }
            catch (failure: Exception) { remove.invoke(global, listener); throw failure }
            binding = Binding {
                remove.invoke(global, listener)
                if (activityManager.get(owner) === manager) activityManager.set(owner, original)
                setDefaultToken.invoke(manager, null as IBinder?)
                for ((view, dialog) in dialogs) {
                    if (dialog != null) dialog.dismiss()
                    else if (view.isAttachedToWindow) manager.removeViewImmediate(view)
                }
            }
            Log.i(TAG, "routing enabled display=" + display.displayId)
        } catch (failure: Exception) {
            Log.w(TAG, "embedded dialog routing unavailable", failure)
        }
    }

    private fun unbind() {
        val current = binding ?: return
        binding = null
        try { current.release() }
        catch (failure: Exception) { Log.w(TAG, "could not close routed windows", failure) }
    }

    private class Binding(val release: () -> Unit)

    private companion object { const val TAG = "SwingGuestWindow" }
}
