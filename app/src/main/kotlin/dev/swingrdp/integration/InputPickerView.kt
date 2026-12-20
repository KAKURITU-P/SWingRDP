// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import dev.swingrdp.app.R

private fun inputIcon(context: Context, entry: InputEntry): View {
    val bitmap = entry.iconFile?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath) }
    return if (bitmap != null) {
        ImageView(context).apply {
            setImageDrawable(BitmapDrawable(resources, bitmap))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
    } else {
        TextView(context).apply {
            text = if (entry is InputEntry.Trackpad) "⌨" else "W"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(context.getColor(R.color.text_primary))
            background = context.box(R.color.surface_alt, R.color.border_alt)
        }
    }
}

/**
 * Compact selector for the connection form: shows the current Input and
 * opens the available Inputs as an anchored dropdown.
 */
internal class InputSelectorView(context: Context) : Spinner(context) {
    private val selection = InputSelectionStore(context)
    private var entries: List<InputEntry> = emptyList()
    var onChosen: ((InputEntry) -> Unit)? = null

    init {
        background = context.box(R.color.surface, R.color.border)
        setPadding(0, 0, 0, 0)
        minimumHeight = context.dp(48)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val entry = entries.getOrNull(position) ?: return
                if (entry.key == selection.selectedKey()) return
                selection.select(entry)
                onChosen?.invoke(entry)
            }
        }
        refresh()
    }

    fun refresh() {
        entries = selection.entries()
        adapter = SelectorAdapter(context, entries, selection.selectedKey())
        setSelection(entries.indexOfFirst { it.key == selection.selectedKey() }.coerceAtLeast(0), false)
    }
}

private class SelectorAdapter(
    private val context: Context,
    private val entries: List<InputEntry>,
    private val selectedKey: String,
) : BaseAdapter() {
    override fun getCount() = entries.size
    override fun getItem(position: Int): InputEntry = entries[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        row(entries[position], compact = true)

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
        row(entries[position], compact = false)

    private fun row(entry: InputEntry, compact: Boolean): View {
        val selected = entry.key == selectedKey
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(48)
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
            addView(inputIcon(context, entry), LinearLayout.LayoutParams(
                context.dp(if (compact) 28 else 32), context.dp(if (compact) 28 else 32),
            ).apply { marginEnd = context.dp(10) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = entry.title(context)
                    textSize = 14f
                    setTextColor(context.getColor(R.color.text_strong))
                })
                addView(TextView(context).apply {
                    text = entry.subtitle(context)
                    textSize = 11f
                    setTextColor(context.getColor(R.color.text_muted))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = when {
                    compact -> "▾"
                    selected -> "✓"
                    else -> ""
                }
                textSize = if (compact) 12f else 18f
                gravity = Gravity.CENTER
                setTextColor(context.getColor(if (selected) R.color.accent else R.color.text_muted))
                minimumWidth = context.dp(24)
            })
        }
    }
}

/**
 * The full Input list shared by the in-session menu. Rows show the icon,
 * name, version and signature state; the selected Input stays visible with
 * an accent border and check mark.
 */
internal class InputPickerView(context: Context) : LinearLayout(context) {
    private val selection = InputSelectionStore(context)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }

    var onChosen: ((InputEntry) -> Unit)? = null
    var onAdd: (() -> Unit)? = null
    var onManage: (() -> Unit)? = null
    var onSettings: (() -> Unit)? = null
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
            actions.addView(action(context.getString(R.string.ux_input_add)) { onAdd?.invoke() },
                LayoutParams(0, context.dp(44), 1f).apply { marginEnd = context.dp(2) })
            actions.addView(action(context.getString(R.string.ux_input_manage)) { onManage?.invoke() },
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
                if (selected) 2 else 1,
            )
            addView(inputIcon(context, entry), LayoutParams(context.dp(36), context.dp(36)).apply {
                marginEnd = context.dp(10)
            })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(TextView(context).apply {
                    text = entry.title(context)
                    textSize = 14f
                    setTextColor(context.getColor(if (selected) R.color.accent else R.color.text_primary))
                    if (selected) setTypeface(null, android.graphics.Typeface.BOLD)
                })
                addView(TextView(context).apply {
                    text = entry.subtitle(context)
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
            if (entry is InputEntry.Trackpad) {
                addView(TextView(context).apply {
                    text = "⚙"
                    textSize = 18f
                    gravity = Gravity.CENTER
                    setTextColor(context.getColor(R.color.text_strong))
                    contentDescription = context.getString(R.string.wing_pad_host_settings)
                    minWidth = context.dp(40)
                    minHeight = context.dp(40)
                    setOnClickListener { onSettings?.invoke() }
                })
            }
            setOnClickListener {
                selection.select(entry)
                refresh()
                onChosen?.invoke(entry)
            }
            layoutParams = LayoutParams(-1, -2).apply { bottomMargin = context.dp(3) }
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
