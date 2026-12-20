// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.swingrdp.app.R

/**
 * Host-side, user-facing guide for opening the W2IN menu with Android Back.
 * It is shared by the automatic first-session display and the manual menu entry.
 */
internal object W2inTutorial {
    private const val PREFS = "interface"
    private const val KEY_AUTO_SHOW = "showW2inTutorial"
    private var dialog: AlertDialog? = null

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun shouldAutoShow(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_SHOW, true)

    fun setAutoShow(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_SHOW, value).apply()
    }

    fun show(activity: Activity, allowSuppress: Boolean, onDismiss: (() -> Unit)? = null) {
        if (dialog?.isShowing == true) return
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(20), activity.dp(8), activity.dp(20), activity.dp(4))
            addView(
                SwipeTutorialView(activity).apply {
                    contentDescription = activity.getString(R.string.ux_swipe_tutorial_title)
                },
                LinearLayout.LayoutParams(-1, activity.dp(112)),
            )
            addView(TextView(activity).apply {
                text = activity.getString(
                    if (prefs(activity).getInt("backPressMode", 0) == 1) {
                        R.string.ux_swipe_tutorial_body_twice
                    } else {
                        R.string.ux_swipe_tutorial_body
                    },
                )
                textSize = 14f
                setTextColor(activity.getColor(R.color.text_primary))
                setPadding(0, activity.dp(10), 0, 0)
            })
            addView(TextView(activity).apply {
                text = activity.getString(R.string.ux_swipe_tutorial_left) + "   ·   " +
                    activity.getString(R.string.ux_swipe_tutorial_right)
                textSize = 12f
                setTextColor(activity.getColor(R.color.text_muted))
                setPadding(0, activity.dp(6), 0, 0)
            })
        }
        val suppress = if (allowSuppress) {
            CheckBox(activity).apply {
                setText(R.string.ux_tutorial_do_not_show)
                isChecked = false
                textSize = 13f
                minimumHeight = activity.dp(48)
                setTextColor(activity.getColor(R.color.text_primary))
            }
        } else {
            null
        }
        if (suppress != null) content.addView(suppress)
        val builder = AlertDialog.Builder(activity)
            .setTitle(R.string.ux_swipe_tutorial_title)
            .setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton(android.R.string.ok, null)
        val shown = builder.create()
        var applied = false
        fun applySuppression() {
            if (!allowSuppress || applied) return
            applied = true
            if (suppress?.isChecked == true) setAutoShow(activity, false)
        }
        shown.setOnDismissListener {
            applySuppression()
            if (dialog === shown) dialog = null
            onDismiss?.invoke()
        }
        shown.setButton(DialogInterface.BUTTON_POSITIVE, activity.getString(android.R.string.ok)) { _, _ ->
            shown.dismiss()
        }
        dialog = shown
        shown.show()
    }

}
