package com.supernova.launcher.ui.settings

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.supernova.launcher.R
import com.supernova.launcher.ui.LauncherFontManager
import com.supernova.launcher.ui.Sheets
import com.supernova.launcher.ui.dp
import com.supernova.launcher.ui.theme.Styles
import com.supernova.launcher.ui.theme.SurfaceId
import com.supernova.launcher.ui.theme.SurfaceShapes
import java.io.File

/** Launcher-styled interface font picker with inline preview and font management. */
class InterfaceFontSheet(
    private val context: Context,
    fonts: List<String>,
    activeFont: String?,
    private val prefs: com.supernova.launcher.data.LauncherPrefs,
    private val fontDirectory: File,
    private val onImport: () -> Unit,
    private val onUse: (String?) -> Unit,
    private val onDelete: (String) -> Unit
) {
    private val sheet = Sheets.open(context)
    private val fonts = fonts.toMutableList()
    private var active = activeFont
    private var selected: String? = active
    private val surface = Styles.resolve(context, prefs).of(SurfaceId.POPUP)
    private lateinit var root: LinearLayout
    private lateinit var preview: TextView
    private lateinit var list: RecyclerView
    private lateinit var useButton: MaterialButton

    fun updateFonts(updatedFonts: List<String>, activeFont: String?) {
        fonts.clear()
        fonts.addAll(updatedFonts)
        active = activeFont
        selected = activeFont
    }

    fun show() {
        renderPicker()
        sheet.show()
    }

    private fun renderPicker() {
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, context.dp(12))
        }
        LayoutInflater.from(context).inflate(R.layout.sheet_handle, root, true)
        root.addView(TextView(context, null, 0, R.style.SheetTitle).apply {
            setText(R.string.interface_font)
            setPadding(context.dp(24), context.dp(8), context.dp(24), context.dp(12))
        })
        preview = TextView(context).apply {
            text = context.getString(R.string.interface_font_preview_sample)
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(context.dp(20), context.dp(22), context.dp(20), context.dp(22))
            maxLines = 3
            setTextColor(surface.text)
            background = SurfaceShapes.background(
                surface.surface, null, context.dp(16).toFloat()
            )
        }
        val gutter = context.dp(20)
        root.addView(preview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = gutter
            marginEnd = gutter
            bottomMargin = context.dp(12)
        })
        list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            isVerticalScrollBarEnabled = false
            adapter = FontAdapter()
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        root.addView(list, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(280)
        ))
        if (fonts.isEmpty()) {
            root.addView(TextView(context).apply {
                setText(R.string.interface_font_empty)
                setTextColor(context.getColor(R.color.textSecondary))
                gravity = Gravity.CENTER
                setPadding(gutter, context.dp(12), gutter, context.dp(12))
            })
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(gutter, context.dp(12), gutter, context.dp(4))
        }
        fun configureActionButton(button: MaterialButton) {
            button.isAllCaps = false
            button.insetTop = 0
            button.insetBottom = 0
            button.insetLeft = 0
            button.insetRight = 0
            button.minWidth = 0
            button.minHeight = context.dp(56)
            button.maxLines = 1
            button.isSingleLine = true
            button.ellipsize = android.text.TextUtils.TruncateAt.END
            button.setPadding(context.dp(4), 0, context.dp(4), 0)
            button.setAutoSizeTextTypeUniformWithConfiguration(
                9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP
            )
        }
        val importButton = MaterialButton(context).apply {
            setText(R.string.interface_font_import)
            configureActionButton(this)
            setOnClickListener {
                sheet.dismiss()
                onImport()
            }
        }
        useButton = MaterialButton(context).apply {
            setText(R.string.interface_font_use)
            configureActionButton(this)
            setOnClickListener {
                onUse(selected)
                sheet.dismiss()
            }
        }
        val buttonHeight = context.dp(56)
        actions.addView(importButton, LinearLayout.LayoutParams(0, buttonHeight, 1f))
        actions.addView(useButton, LinearLayout.LayoutParams(0, buttonHeight, 1f).apply {
            marginStart = context.dp(8)
        })
        root.addView(actions)
        LauncherFontManager.apply(root)
        updatePreview()
        sheet.setContentView(root)
    }

    private fun updatePreview() {
        preview.typeface = selected?.let { name ->
            runCatching { Typeface.createFromFile(File(fontDirectory, name)) }.getOrDefault(Typeface.DEFAULT)
        } ?: Typeface.DEFAULT
        useButton.isEnabled = selected != active
        list.adapter?.notifyDataSetChanged()
    }

    private fun confirmDelete(fileName: String) {
        val confirm = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), 0, context.dp(24), context.dp(20))
        }
        LayoutInflater.from(context).inflate(R.layout.sheet_handle, confirm, true)
        confirm.addView(TextView(context, null, 0, R.style.SheetTitle).apply {
            setText(R.string.interface_font_delete_title)
            setPadding(0, context.dp(8), 0, context.dp(12))
        })
        confirm.addView(TextView(context).apply {
            setText(R.string.interface_font_delete_message)
            setTextColor(context.getColor(R.color.textSecondary))
        })
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, context.dp(20), 0, 0)
        }
        buttons.addView(MaterialButton(context).apply {
            setText(R.string.cancel)
            isAllCaps = false
            setOnClickListener { renderPicker() }
        })
        buttons.addView(MaterialButton(context).apply {
            setText(R.string.interface_font_delete)
            isAllCaps = false
            setOnClickListener {
                val file = File(fontDirectory, fileName)
                if (file.delete() || !file.exists()) {
                    onDelete(fileName)
                    fonts.remove(fileName)
                    if (active == fileName) active = null
                    if (selected == fileName) selected = active
                    renderPicker()
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = context.dp(8)
        })
        confirm.addView(buttons)
        LauncherFontManager.apply(confirm)
        sheet.setContentView(confirm)
    }

    private inner class FontAdapter : RecyclerView.Adapter<FontHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FontHolder {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = context.dp(56)
                setPadding(context.dp(24), context.dp(4), context.dp(12), context.dp(4))
                val attrs = intArrayOf(android.R.attr.selectableItemBackground)
                val typed = context.obtainStyledAttributes(attrs)
                background = typed.getDrawable(0)
                typed.recycle()
            }
            val label = TextView(context).apply {
                textSize = 16f
                setTextColor(surface.text)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val check = TextView(context).apply {
                text = "✓"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(surface.accent)
            }
            val delete = ImageButton(context).apply {
                setImageResource(R.drawable.ic_interface_font_delete)
                scaleType = android.widget.ImageView.ScaleType.CENTER
                setPadding(0, 0, 0, 0)
                minimumWidth = 0
                minimumHeight = 0
                imageTintList = android.content.res.ColorStateList.valueOf(surface.text)
                val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
                background = attrs.getDrawable(0)
                attrs.recycle()
                contentDescription = context.getString(R.string.interface_font_delete)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }
            row.layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                addView(check, LinearLayout.LayoutParams(context.dp(36), context.dp(48)))
                addView(delete, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
            }
            row.addView(actions, LinearLayout.LayoutParams(context.dp(84), context.dp(48)))
            return FontHolder(row, label, check, delete)
        }

        override fun getItemCount(): Int = fonts.size + 1

        override fun onBindViewHolder(holder: FontHolder, position: Int) {
            val fileName = fonts.getOrNull(position)
            val label = fileName?.let(::fontLabel) ?: context.getString(R.string.interface_font_system)
            holder.label.text = label
            holder.label.setTag(R.id.tag_skip_launcher_font, true)
            holder.label.typeface = fileName?.let { name ->
                runCatching { Typeface.createFromFile(File(fontDirectory, name)) }
                    .getOrDefault(Typeface.DEFAULT)
            } ?: Typeface.DEFAULT
            holder.check.visibility = if (selected == fileName) View.VISIBLE else View.INVISIBLE
            holder.delete.visibility = if (fileName == null) View.INVISIBLE else View.VISIBLE
            holder.delete.contentDescription = context.getString(
                R.string.interface_font_delete_accessibility, label
            )
            holder.root.setOnClickListener {
                selected = fileName
                updatePreview()
            }
            holder.delete.setOnClickListener { if (fileName != null) confirmDelete(fileName) }
        }
    }

    private class FontHolder(
        val root: LinearLayout,
        val label: TextView,
        val check: TextView,
        val delete: ImageButton
    ) : RecyclerView.ViewHolder(root)

    private fun fontLabel(fileName: String): String =
        fileName.substringAfter('_', fileName).substringBeforeLast('.', fileName).replace('_', ' ')
}
