package com.nextvm.core.virtualization.engine

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.ScrollView
import java.io.File

/** Stage-two experiment. Wrap the existing VN content in its current guest window. */
internal class SwingRdpInputPane(context: Context, guestContent: View) : ViewGroup(context) {
    private val display = TextView(context).apply {
        text = "SWingRDPへ戻る"
        setOnClickListener {
            val source = context as Activity
            val intent = android.content.Intent().setClassName("dev.swingrdp.foreground.host",
                "dev.swingrdp.integration.DisplayActivity").addFlags(
                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            source.startActivity(intent)
        }
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.rgb(24, 37, 58))
    }
    private val input = FrameLayout(context).apply {
        addView(guestContent, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
    private var captureRequested = false

    init {
        setBackgroundColor(Color.rgb(16, 22, 32))
        addView(display, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(input, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val topMin = (64 * resources.displayMetrics.density).toInt().coerceAtMost(height / 2)
        val scale = minOf(width / 27, (height - topMin) / 31)
        measureExact(input, 27 * scale, 31 * scale)
        measureExact(display, width, height - input.measuredHeight)
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val inputLeft = (width - input.measuredWidth) / 2
        val inputTop = height - input.measuredHeight
        display.layout(0, 0, width, inputTop)
        input.layout(inputLeft, inputTop, inputLeft + input.measuredWidth, height)
        Log.i(TAG, "window=${width}x$height display=${display.width}x${display.height} " +
            "input=${input.width}x${input.height} at ${input.left},${input.top}")
        if (!captureRequested && input.width > 0 && input.height > 0) {
            captureRequested = true
            post { capture() }
        }
    }

    private fun capture(name: String = "swingrdp-pane.png") {
        if (width == 0 || height == 0) return
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            draw(Canvas(bitmap))
            val file = File(context.filesDir, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Log.i(TAG, "Hierarchy capture: ${file.absolutePath}")
        } catch (error: Exception) {
            Log.w(TAG, "Hierarchy capture failed", error)
        } finally {
            bitmap.recycle()
        }
    }

    fun exercise(activity: Activity) {
        val settings = input.descendants().firstOrNull {
            it.javaClass.name == "com.kakuritu.wingrdpad.vn.SettingsScreen"
        } as? ViewGroup ?: run {
            Log.w(TAG, "Settings view unavailable")
            return
        }
        gesture(0.175f, 0.065f, 0.065f, 0) { tapped ->
            postDelayed({
                Log.i(TAG, "Settings tap handled=$tapped visible=${settings.visibility == View.VISIBLE}")
                if (settings.visibility != View.VISIBLE) return@postDelayed
                capture("swingrdp-settings.png")
                val scroll = settings.descendants().filterIsInstance<ScrollView>().firstOrNull()
                    ?: return@postDelayed
                val before = scroll.scrollY
                gesture(0.52f, 0.78f, 0.30f, 8) { dragged ->
                    postDelayed({
                        Log.i(TAG, "Settings drag handled=$dragged scrollY=$before->${scroll.scrollY}")
                        capture("swingrdp-settings-scrolled.png")
                        activity.onBackPressed()
                        postDelayed({
                            Log.i(TAG, "Settings visible after back=${settings.visibility == View.VISIBLE}")
                            gesture(0.67f, 0.53f, 0.53f, 0) { advance ->
                                Log.i(TAG, "VN advance tap handled=$advance")
                                gesture(0.18f, 0.81f, 0.60f, 8) { backlog ->
                                    Log.i(TAG, "VN backlog drag handled=$backlog")
                                    gesture(0.88f, 0.065f, 0.065f, 0) { mouseMode ->
                                        postDelayed({
                                            gesture(0.52f, 0.68f, 0.38f, 8) { pointer ->
                                                Log.i(TAG, "VN mouse mode tap=$mouseMode pointer drag=$pointer")
                                            }
                                        }, 250)
                                    }
                                }
                            }
                        }, 300)
                    }, 350)
                }
            }, 350)
        }
    }

    private fun gesture(x: Float, startY: Float, endY: Float, moves: Int, onFinished: (Boolean) -> Unit) {
        val downTime = SystemClock.uptimeMillis()
        var handled = sendTouch(downTime, MotionEvent.ACTION_DOWN, x, startY)
        for (step in 1..moves) {
            postDelayed({
                val y = startY + (endY - startY) * step / moves
                handled = sendTouch(downTime, MotionEvent.ACTION_MOVE, x, y) && handled
            }, 38L * step)
        }
        postDelayed({
            onFinished(sendTouch(downTime, MotionEvent.ACTION_UP, x, endY) && handled)
        }, 38L * (moves + 1))
    }

    private fun sendTouch(downTime: Long, action: Int, x: Float, y: Float): Boolean {
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
            input.left + input.width * x, input.top + input.height * y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        return try {
            dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun ViewGroup.descendants(): Sequence<View> = sequence {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            yield(child)
            if (child is ViewGroup) yieldAll(child.descendants())
        }
    }

    private fun measureExact(view: View, width: Int, height: Int) {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    companion object {
        private val supportedInputs = setOf("com.kakuritu.wingrdpad.vn.MainActivity", "com.kakuritu.wingrdpad.vol2.MainActivity")
        private const val TAG = "SWingRdpPane"
        const val EXTRA = "com.nextvm.app.SWINGRDP_PANE"
        const val EXERCISE = "com.nextvm.app.SWINGRDP_EXERCISE"

        fun attachIfRequested(activity: Activity) {
            if (activity.javaClass.name !in supportedInputs ||
                !activity.intent.getBooleanExtra(EXTRA, false)) return
            val parent = activity.findViewById<ViewGroup>(android.R.id.content)
            if (parent == null || parent.childCount != 1) {
                Log.w(TAG, "VN content root not available")
                return
            }
            val original = parent.getChildAt(0)
            if (original is SwingRdpInputPane) return
            parent.removeView(original)
            val pane = SwingRdpInputPane(activity, original)
            parent.addView(pane,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            Log.i(TAG, "Attached original VN view to the host window")
            if (activity.intent.getBooleanExtra(EXERCISE, false)) {
                pane.postDelayed({ pane.exercise(activity) }, 1200)
            }
        }
    }
}
