// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.swingrdp.app.R

/**
 * The single Input list used before and during an RDP session.
 *
 * The caller decides where it is shown (connection form or the in-session
 * menu); selection and rendering stay identical. Rows use the WingRDP surface
 * and accent colors instead of the old blue/grey/green overlay.
 */
internal class InputPickerView(context: Context) : LinearLayout(context) {
    private val selection = InputSelectionStore(context)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }

    var onChosen: ((InputEntry) -> Unit)? = null
    var onAdd: (() -> Unit)? = null
    var onManage: (() -> Unit)? = null
    var showActions: Boolean = true

    init {
        orientation = VERTICAL
        addView(rows)
        refresh()
    }

    fun refresh() {
        rows.removeAllViews()
        val selectedKey = selection.selectedKey()
        for (entry in selection.entries()) {
            rows.addView(row(entry, entry.key == selectedKey))
        }
        if (showActions) {
            val actions = LinearLayout(context).apply { orientation = HORIZONTAL }
            actions.addView(action("Input追加") { onAdd?.invoke() },
                LayoutParams(0, context.dp(44), 1f).apply { marginEnd = context.dp(2) })
            actions.addView(action("Input管理") { onManage?.invoke() },
                LayoutParams(0, context.dp(44), 1f).apply { marginStart = context.dp(2) })
            rows.addView(actions, LayoutParams(-1, -2).apply { topMargin = context.dp(4) })
        }
    }

    private fun row(entry: InputEntry, selected: Boolean): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(52)
            setPadding(context.dp(10), context.dp(6), context.dp(10), context.dp(6))
            background = context.box(
                if (selected) R.color.surface_alt else R.color.surface,
                if (selected) R.color.accent else R.color.border_alt,
            )
            addView(icon(entry), LayoutParams(context.dp(36), context.dp(36)).apply {
                marginEnd = context.dp(10)
            })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(TextView(context).apply {
                    text = entry.title
                    textSize = 14f
                    setTextColor(context.getColor(R.color.text_primary))
                })
                addView(TextView(context).apply {
                    text = entry.subtitle
                    textSize = 11f
                    setTextColor(context.getColor(R.color.text_muted))
                })
            }, LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = if (selected) "✓" else ""
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.accent))
                minimumWidth = context.dp(24)
            })
            setOnClickListener {
                selection.select(entry)
                refresh()
                onChosen?.invoke(entry)
            }
            layoutParams = LayoutParams(-1, -2).apply { bottomMargin = context.dp(3) }
        }

    private fun icon(entry: InputEntry): android.view.View {
        val bitmap = entry.iconFile?.takeIf { it.isFile }?.let {
            BitmapFactory.decodeFile(it.absolutePath)
        }
        return if (bitmap != null) {
            ImageView(context).apply {
                setImageDrawable(BitmapDrawable(resources, bitmap))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        } else {
            TextView(context).apply {
                text = if (entry is InputEntry.Trackpad) "⌨" else "W"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(R.color.text_primary))
                background = context.box(R.color.surface_alt, R.color.border_alt)
            }
        }
    }

    private fun action(label: String, run: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(context.getColor(R.color.button_text))
        background = context.box(R.color.button, R.color.border_alt)
        setOnClickListener { run() }
    }
}
