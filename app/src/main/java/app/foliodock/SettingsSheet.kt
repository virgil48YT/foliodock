package app.foliodock

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Reusable grouped-card menu and settings panel matching FolioDock 4.0's sleek aesthetic
 * (uppercase section headers, rounded cards, crisp inset dividers, line icons, and GlassSwitch).
 */
object SettingsSheet {
    sealed class Item {
        data class Action(
            val icon: IconKind,
            val title: String,
            val value: String = "",
            val subtitle: String = "",
            val checked: Boolean = false,
            val swatchColor: Int? = null,
            val dismissOnClick: Boolean = true,
            val onClick: () -> Unit
        ) : Item()

        data class Toggle(
            val icon: IconKind,
            val title: String,
            val initial: Boolean,
            val subtitle: String = "",
            val onChanged: (Boolean) -> Unit
        ) : Item()
    }

    data class Group(val header: String, val items: List<Item>)

    fun buildGroupedList(activity: Activity, groups: List<Group>, dismiss: (() -> Unit)? = null): LinearLayout {
        val ctx = activity
        fun dp(n: Int) = AppTheme.dp(ctx, n)
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(20))
        }
        groups.filter { it.items.isNotEmpty() }.forEachIndexed { gIndex, group ->
            val header = TextView(ctx).apply {
                text = group.header.uppercase()
                textSize = 11.5f
                letterSpacing = 0.08f
                setTextColor(AppTheme.sectionLabel)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(6), if (gIndex == 0) dp(6) else dp(18), dp(6), dp(8))
            }
            container.addView(header)

            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = AppTheme.card(ctx, 16)
            }
            group.items.forEachIndexed { i, item ->
                if (i > 0) {
                    val divider = View(ctx).apply { setBackgroundColor(AppTheme.divider) }
                    card.addView(divider, LinearLayout.LayoutParams(-1, dp(1)).apply {
                        setMargins(dp(50), 0, dp(14), 0)
                    })
                }
                val row = buildRow(activity, item, dismiss)
                card.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
            container.addView(card, LinearLayout.LayoutParams(-1, -2))
        }
        return container
    }

    private fun buildRow(activity: Activity, item: Item, dismiss: (() -> Unit)?): View {
        val ctx = activity
        fun dp(n: Int) = AppTheme.dp(ctx, n)
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isClickable = true
            isFocusable = true
        }
        AppTheme.attachPressEffect(row)

        val iconKind = when (item) {
            is Item.Action -> item.icon
            is Item.Toggle -> item.icon
        }
        val titleText = when (item) {
            is Item.Action -> item.title
            is Item.Toggle -> item.title
        }
        val subtitleText = when (item) {
            is Item.Action -> item.subtitle
            is Item.Toggle -> item.subtitle
        }

        val swatch = (item as? Item.Action)?.swatchColor
        if (swatch != null) {
            val dot = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(swatch)
                    setStroke(dp(1), Color.argb(90, 255, 255, 255))
                }
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                setMargins(dp(1), 0, dp(15), 0)
            })
        } else {
            val icon = LineIconView(ctx, iconKind, AppTheme.ink, sizeDp = 21, strokeDp = 1.65f)
            row.addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                setMargins(0, 0, dp(14), 0)
            })
        }

        val textCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(ctx).apply {
            text = titleText
            textSize = 15.5f
            setTextColor(AppTheme.ink)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(title)
        if (subtitleText.isNotBlank()) {
            val sub = TextView(ctx).apply {
                text = subtitleText
                textSize = 12f
                setTextColor(AppTheme.muted)
                setPadding(0, dp(2), 0, 0)
            }
            textCol.addView(sub)
        }
        row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f))

        when (item) {
            is Item.Action -> {
                if (item.value.isNotBlank()) {
                    val valueLabel = TextView(ctx).apply {
                        text = item.value
                        textSize = 13.5f
                        setTextColor(AppTheme.muted)
                        setPadding(dp(8), 0, dp(8), 0)
                        setSingleLine()
                    }
                    row.addView(valueLabel)
                }
                if (item.checked) {
                    row.addView(LineIconView(ctx, IconKind.CHECK, AppTheme.accentBlue, sizeDp = 18, strokeDp = 2.2f),
                        LinearLayout.LayoutParams(dp(18), dp(18)))
                } else {
                    row.addView(LineIconView(ctx, IconKind.CHEVRON, AppTheme.muted, sizeDp = 16, strokeDp = 1.8f),
                        LinearLayout.LayoutParams(dp(16), dp(16)))
                }
                row.setOnClickListener {
                    if (item.dismissOnClick) dismiss?.invoke()
                    item.onClick()
                }
            }
            is Item.Toggle -> {
                val sw = GlassSwitch(ctx, item.initial)
                row.addView(sw, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(8), 0, 0, 0) })
                row.setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> {
                            sw.setPressedVisual(true)
                            v.animate().scaleX(0.985f).scaleY(0.985f).alpha(0.92f).setDuration(90L).start()
                        }
                        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                            sw.setPressedVisual(false)
                            v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(150L).start()
                        }
                    }
                    false
                }
                row.setOnClickListener {
                    AppTheme.hapticTick(row)
                    val next = !sw.isChecked
                    sw.setChecked(next, animate = true)
                    item.onChanged(next)
                }
            }
        }
        return row
    }

    /** Show grouped cards as a smooth slide-up modal sheet (used for Reader 3-dot menu). */
    fun showSheet(activity: Activity, title: String, subtitle: String = "", groups: List<Group>, blurTarget: View? = null) {
        if (activity.isFinishing || activity.isDestroyed) return
        fun dp(n: Int) = AppTheme.dp(activity, n)
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val scrim = FrameLayout(activity).apply {
            setBackgroundColor(AppTheme.scrim)
            setOnClickListener { dialog.dismiss() }
        }
        val maxSheetHeight = (activity.resources.displayMetrics.heightPixels * 0.84f).toInt()
        val sheet = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = MeasureSpec.makeMeasureSpec(maxSheetHeight, MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = AppTheme.sheetBackground(activity)
            isClickable = true
            isFocusable = true
        }
        // Handle bar
        val handle = View(activity).apply {
            background = GradientDrawable().apply {
                setColor(if (AppTheme.isGlass) Color.argb(95, 255, 255, 255) else Color.rgb(68, 68, 76))
                cornerRadius = AppTheme.dpf(activity, 3f)
            }
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(38), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, dp(10), 0, dp(6))
        })

        // Sheet title header
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(16), dp(6))
        }
        val titleCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(activity).apply {
            text = title
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.ink)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        if (subtitle.isNotBlank()) {
            titleCol.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12f
                setTextColor(AppTheme.muted)
                setSingleLine()
            })
        }
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        val closeBtn = TextView(activity).apply {
            text = "Done"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.ink)
            background = AppTheme.pill(activity, active = false, radiusDp = 16)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        }
        AppTheme.attachPressEffect(closeBtn)
        headerRow.addView(closeBtn)
        sheet.addView(headerRow)

        val scroll = ScrollView(activity).apply { isVerticalScrollBarEnabled = false }
        scroll.addView(buildGroupedList(activity, groups) { dialog.dismiss() })
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        scrim.addView(sheet, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        dialog.setContentView(scrim)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0f)
        }
        dialog.setOnShowListener {
            AppTheme.setBackdropBlur(blurTarget, true)
            sheet.translationY = 140f
            sheet.alpha = 0f
            sheet.animate().translationY(0f).alpha(1f)
                .setDuration(230L).setInterpolator(DecelerateInterpolator()).start()
        }
        dialog.setOnDismissListener {
            AppTheme.setBackdropBlur(blurTarget, false)
        }
        dialog.show()
        dialog.show()
    }

    /** Sleek glass message/info sheet replacing plain AlertDialog popups. */
    fun showMessageSheet(
        activity: Activity,
        title: String,
        message: String,
        subtitle: String = "",
        primaryLabel: String? = null,
        onPrimary: (() -> Unit)? = null,
        secondaryLabel: String = "Close",
        onSecondary: (() -> Unit)? = null,
        blurTarget: View? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        fun dp(n: Int) = AppTheme.dp(activity, n)
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val scrim = FrameLayout(activity).apply {
            setBackgroundColor(AppTheme.scrim)
            setOnClickListener { dialog.dismiss() }
        }
        val sheet = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = AppTheme.sheetBackground(activity)
            isClickable = true
            isFocusable = true
            setPadding(dp(20), dp(10), dp(20), dp(22))
        }
        val handle = View(activity).apply {
            background = GradientDrawable().apply {
                setColor(if (AppTheme.isGlass) Color.argb(95, 255, 255, 255) else Color.rgb(68, 68, 76))
                cornerRadius = AppTheme.dpf(activity, 3f)
            }
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(38), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, 0, 0, dp(14))
        })
        sheet.addView(TextView(activity).apply {
            text = title
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.ink)
        })
        if (subtitle.isNotBlank()) {
            sheet.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12.5f
                setTextColor(AppTheme.muted)
                setPadding(0, dp(2), 0, 0)
            })
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = AppTheme.card(activity, 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        card.addView(TextView(activity).apply {
            text = message
            textSize = 14f
            setTextColor(AppTheme.ink)
            setLineSpacing(dp(4).toFloat(), 1f)
            setTextIsSelectable(true)
        })
        val scroll = ScrollView(activity).apply { isVerticalScrollBarEnabled = false }
        scroll.addView(card)
        val maxBodyH = (activity.resources.displayMetrics.heightPixels * 0.50f).toInt()
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(0, dp(14), 0, dp(16))
        })
        scroll.post {
            if (scroll.height > maxBodyH) {
                scroll.layoutParams = (scroll.layoutParams as LinearLayout.LayoutParams).apply { height = maxBodyH }
            }
        }
        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        if (primaryLabel != null && onPrimary != null) {
            val secondary = TextView(activity).apply {
                text = secondaryLabel
                textSize = 14f
                setTextColor(AppTheme.ink)
                background = AppTheme.pill(activity, active = false, radiusDp = 18)
                setPadding(dp(18), dp(10), dp(18), dp(10))
                setOnClickListener { dialog.dismiss(); onSecondary?.invoke() }
            }
            AppTheme.attachPressEffect(secondary)
            btnRow.addView(secondary, LinearLayout.LayoutParams(-2, -2).apply { setMargins(0, 0, dp(10), 0) })
            val primary = TextView(activity).apply {
                text = primaryLabel
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(AppTheme.pillActiveInk)
                background = AppTheme.pill(activity, active = true, radiusDp = 18)
                setPadding(dp(18), dp(10), dp(18), dp(10))
                setOnClickListener { dialog.dismiss(); onPrimary() }
            }
            AppTheme.attachPressEffect(primary)
            btnRow.addView(primary)
        } else {
            val close = TextView(activity).apply {
                text = "Done"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(AppTheme.pillActiveInk)
                background = AppTheme.pill(activity, active = true, radiusDp = 18)
                setPadding(dp(22), dp(10), dp(22), dp(10))
                setOnClickListener { dialog.dismiss() }
            }
            AppTheme.attachPressEffect(close)
            btnRow.addView(close)
        }
        sheet.addView(btnRow, LinearLayout.LayoutParams(-1, -2))
        scrim.addView(sheet, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        dialog.setContentView(scrim)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0f)
        }
        dialog.setOnShowListener {
            AppTheme.setBackdropBlur(blurTarget, true)
            sheet.translationY = 120f
            sheet.alpha = 0f
            sheet.animate().translationY(0f).alpha(1f)
                .setDuration(220L).setInterpolator(DecelerateInterpolator()).start()
        }
        dialog.setOnDismissListener {
            AppTheme.setBackdropBlur(blurTarget, false)
        }
        dialog.show()
    }

    /** Show any custom View inside the standard blurred Liquid Glass modal sheet. */
    fun showCustomSheet(
        activity: Activity,
        title: String,
        subtitle: String = "",
        content: View,
        blurTarget: View? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        fun dp(n: Int) = AppTheme.dp(activity, n)
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val scrim = FrameLayout(activity).apply {
            setBackgroundColor(AppTheme.scrim)
            setOnClickListener { dialog.dismiss() }
        }
        val maxSheetHeight = (activity.resources.displayMetrics.heightPixels * 0.84f).toInt()
        val sheet = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxSheetHeight, MeasureSpec.AT_MOST))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = AppTheme.sheetBackground(activity)
            isClickable = true
            isFocusable = true
        }
        val handle = View(activity).apply {
            background = GradientDrawable().apply {
                setColor(if (AppTheme.isGlass) Color.argb(95, 255, 255, 255) else Color.rgb(68, 68, 76))
                cornerRadius = AppTheme.dpf(activity, 3f)
            }
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(38), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, dp(10), 0, dp(6))
        })
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(16), dp(6))
        }
        val titleCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(activity).apply {
            text = title
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.ink)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        if (subtitle.isNotBlank()) {
            titleCol.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12f
                setTextColor(AppTheme.muted)
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
        }
        headerRow.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        val closeBtn = TextView(activity).apply {
            text = "Done"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(AppTheme.ink)
            background = AppTheme.pill(activity, active = false, radiusDp = 16)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        }
        AppTheme.attachPressEffect(closeBtn)
        headerRow.addView(closeBtn)
        sheet.addView(headerRow)
        sheet.addView(content, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        scrim.addView(sheet, FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        dialog.setContentView(scrim)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0f)
        }
        dialog.setOnShowListener {
            AppTheme.setBackdropBlur(blurTarget, true)
            sheet.translationY = 120f
            sheet.alpha = 0f
            sheet.animate().translationY(0f).alpha(1f)
                .setDuration(220L).setInterpolator(DecelerateInterpolator()).start()
        }
        dialog.setOnDismissListener {
            AppTheme.setBackdropBlur(blurTarget, false)
        }
        dialog.show()
    }
}
