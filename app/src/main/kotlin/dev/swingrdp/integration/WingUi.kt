/*
 * Shared UI building blocks adapted from WingRDP MainActivity.kt,
 * SettingsActivity.kt and colors.xml (KAKURITU-P/WingRDP at f2656aa).
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import dev.swingrdp.app.R

internal fun Context.dp(value: Int) = (resources.displayMetrics.density * value + .5f).toInt()

/** Horizontal screen margin that adapts to phone, Fold/tablet and large windows. */
internal fun Context.horizontalMargin(): Int {
    val width = resources.configuration.screenWidthDp
    return when {
        width >= 840 -> dp(32)
        width >= 600 -> dp(24)
        else -> dp(16)
    }
}

/** WingRDP's square, bordered box used for every form control. */
internal fun Context.box(
    fill: Int = R.color.surface,
    border: Int = R.color.border_alt,
    strokeWidth: Int = 1,
) = GradientDrawable().apply {
    setColor(getColor(fill))
    setStroke(dp(strokeWidth), getColor(border))
    cornerRadius = 0f
}

internal fun Context.label(value: String, size: Float = 14f, color: Int = R.color.text_primary): TextView =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(getColor(color))
    }

/** WingRDP's screen title: 20sp, strong text color. */
internal fun Context.title(value: String): TextView = label(value, 20f, R.color.text_strong)

/** Section heading used by the settings screens. */
internal fun Context.sectionHeading(value: String): TextView = label(value, 16f, R.color.label).apply {
    setPadding(0, dp(12), 0, 0)
}

/** Explanatory line under a control. */
internal fun Context.hintText(value: String): TextView = label(value, 13f, R.color.text_hint).apply {
    setPadding(dp(4), dp(2), dp(4), dp(8))
}

/**
 * WingRDP's button: square filled rectangle, 14sp (15sp for the primary
 * action), 48dp minimum height. The primary action uses the accent color.
 */
internal fun Context.action(
    value: String,
    primary: Boolean = false,
    alt: Boolean = false,
    invoke: (View) -> Unit,
): Button = Button(this).apply {
    text = value
    textSize = if (primary) 15f else 14f
    isAllCaps = false
    setTextColor(getColor(if (primary) R.color.on_accent else R.color.button_text))
    setBackgroundColor(getColor(
        when {
            primary -> R.color.accent
            alt -> R.color.button_alt
            else -> R.color.button
        },
    ))
    setPadding(dp(16), dp(if (primary) 12 else 10), dp(16), dp(if (primary) 12 else 10))
    minimumHeight = dp(48)
    setOnClickListener { invoke(it) }
}

/** WingRDP's boxed single-line text field. */
internal fun Context.editText(hint: Int, kind: Int = InputType.TYPE_CLASS_TEXT): EditText =
    EditText(this).apply {
        setHint(hint)
        inputType = kind
        textSize = 14f
        setSingleLine(true)
        isSaveEnabled = false
        setTextColor(getColor(R.color.text_primary))
        setHintTextColor(getColor(R.color.text_hint))
        background = box(R.color.surface, R.color.border)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        minimumHeight = dp(48)
    }

/** Password field that is masked by default. */
internal fun Context.passwordField(hint: Int): EditText =
    editText(hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD).apply {
        transformationMethod = PasswordTransformationMethod.getInstance()
    }

internal fun Context.switch(text: Int, checked: Boolean): Switch =
    Switch(this).apply {
        setText(text)
        isChecked = checked
    }

/** WingRDP's boxed dropdown with the shared item styling. */
internal fun Context.spinner(entries: List<String>, selected: Int = 0): Spinner {
    val view = Spinner(this)
    view.background = box(R.color.surface, R.color.border)
    view.setPadding(dp(12), dp(8), dp(28), dp(8))
    view.minimumHeight = dp(48)
    view.adapter = WingSpinnerAdapter(this, entries)
    view.setSelection(selected.coerceAtLeast(0))
    return view
}

internal class WingSpinnerAdapter(context: Context, entries: List<String>) : ArrayAdapter<String>(
    context,
    android.R.layout.simple_spinner_item,
    entries,
) {
    init {
        setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        (super.getView(position, convertView, parent) as TextView).apply {
            textSize = 14f
            setTextColor(context.getColor(R.color.text_strong))
            setPadding(context.dp(4), context.dp(8), context.dp(28), context.dp(8))
        }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
        (super.getDropDownView(position, convertView, parent) as TextView).apply {
            setBackgroundColor(context.getColor(R.color.surface))
            setTextColor(context.getColor(R.color.text_strong))
            setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
        }
}

/** Label above a control, as used by WingRDP's settings screen. */
internal fun Context.field(label: String, control: View): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(10), 0, 0)
        addView(TextView(this@field).apply {
            text = label
            textSize = 14f
            setTextColor(getColor(R.color.label))
        })
        addView(control, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(0, dp(4), 0, 0) })
    }

internal fun LinearLayout.addWeighted(view: View) {
    addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(context.dp(3), 0, context.dp(3), 0)
    })
}
