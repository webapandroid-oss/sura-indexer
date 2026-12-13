package com.android.abdullah.app.surahindex.quranulkarim.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object UiKit {

    const val COLOR_BG = "#F4F5F6"
    const val COLOR_SURFACE = "#FFFFFF"
    const val COLOR_BORDER = "#D0D5DD"
    const val COLOR_TEXT_PRIMARY = "#111827"
    const val COLOR_TEXT_SECONDARY = "#4B5563"
    const val COLOR_ACCENT = "#14532D"
    const val COLOR_ACCENT_SOFT = "#E6F4EA"
    const val COLOR_WARN_BG = "#FEF2F2"
    const val COLOR_WARN_TEXT = "#991B1B"

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }

    fun boxDrawable(
        context: Context,
        fillHex: String = COLOR_SURFACE,
        strokeHex: String = COLOR_BORDER,
        radiusDp: Int = 4
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(dp(context, 1), Color.parseColor(strokeHex))
            cornerRadius = dp(context, radiusDp).toFloat()
        }
    }

    fun makeSectionContainer(context: Context): LinearLayout {
        val p = dp(context, 12)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = boxDrawable(context, COLOR_SURFACE, COLOR_BORDER, 4)
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(context, 10)
            }
        }
    }

    fun makeSectionTitle(context: Context, title: String): TextView {
        return TextView(context).apply {
            text = title
            setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(context, 6))
        }
    }

    fun makeBodyText(context: Context, label: String, colorHex: String = COLOR_TEXT_SECONDARY): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(colorHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
    }

    fun makeActionButton(
        context: Context,
        label: String,
        primary: Boolean = false,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            minHeight = dp(context, 48)
            setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8))
            if (primary) {
                background = boxDrawable(context, COLOR_ACCENT, COLOR_ACCENT, 4)
                setTextColor(Color.WHITE)
            } else {
                background = boxDrawable(context, "#F9FAFB", COLOR_BORDER, 4)
                setTextColor(Color.parseColor(COLOR_TEXT_PRIMARY))
            }
            setOnClickListener { onClick() }
        }
    }

    fun makeDivider(context: Context): View {
        return View(context).apply {
            setBackgroundColor(Color.parseColor(COLOR_BORDER))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(context, 1)
            ).apply {
                topMargin = dp(context, 8)
                bottomMargin = dp(context, 8)
            }
        }
    }

    fun makeTabButton(context: Context, label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, Typeface.BOLD)
            minHeight = dp(context, 48)
            setPadding(dp(context, 4), dp(context, 8), dp(context, 4), dp(context, 8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onClick() }
        }
    }
}
