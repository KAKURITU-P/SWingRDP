/*
 * Color palette and button/form patterns adapted from WingRDP MainActivity.kt and colors.xml.
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import dev.swingrdp.app.R

internal fun Context.dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()

// WingRDP uses square, bordered boxes for form controls.
internal fun Context.box(fill: Int = R.color.surface, border: Int = R.color.border_alt, radius: Int = 0) =
    GradientDrawable().apply {
        setColor(getColor(fill))
        setStroke(dp(1), getColor(border))
        cornerRadius = dp(radius).toFloat()
    }

internal fun Context.label(value: String, size: Float = 14f, color: Int = R.color.text_primary) =
    TextView(this).apply { text = value; textSize = size; setTextColor(getColor(color)) }

internal fun Context.action(value: String, primary: Boolean = false, invoke: (View) -> Unit): Button =
    Button(this).apply {
        text = value
        isAllCaps = false
        minimumHeight = dp(48)
        setTextColor(getColor(if (primary) R.color.on_accent else R.color.button_text))
        background = RippleDrawable(ColorStateList.valueOf(0x224F789C),
            box(if (primary) R.color.accent else R.color.button,
                if (primary) R.color.accent else R.color.border_alt, 10), null)
        setPadding(dp(12), dp(4), dp(12), dp(4))
        setOnClickListener { invoke(it) }
    }

internal fun LinearLayout.addWeighted(view: View) {
    addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(context.dp(3), 0, context.dp(3), 0)
    })
}
