package app.foliodock

import android.app.Activity
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Settings tab screen and shared Appearance / Sort picker sheets.
 */
object SettingsScreen {

    data class Callbacks(
        val nightPages: Boolean,
        val keepScreenOn: Boolean,
        val renderMarkdown: Boolean,
        val hasStorageAccess: Boolean,
        val deviceDocumentCount: Int,
        val versionName: String,
        val loadCacheSizeBytes: ((Long) -> Unit) -> Unit,
        val onNightPagesChanged: (Boolean) -> Unit,
        val onKeepScreenOnChanged: (Boolean) -> Unit,
        val onRenderMarkdownChanged: (Boolean) -> Unit,
        val onThemeChanged: () -> Unit,
        val onAccentChanged: () -> Unit,
        val onScanClick: () -> Unit,
        val onClearCache: () -> Unit,
        val onClearIndex: () -> Unit,
        val onAbout: () -> Unit,
        val onCheckUpdates: () -> Unit,
        val onPrivacy: () -> Unit,
        val onLicenses: () -> Unit,
        val onScrollDelta: ((scrollY: Int, dy: Int) -> Unit)? = null
    )

    fun build(activity: Activity, parent: FrameLayout, blurTarget: View, cb: Callbacks): ScrollView {
        fun dp(n: Int) = AppTheme.dp(activity, n)
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        val wrapper = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, if (AppTheme.isGlass) dp(60) else 0, 0, if (AppTheme.isGlass) dp(104) else dp(8))
        }
        wrapper.addView(TextView(activity).apply {
            text = "Settings"
            textSize = 26f
            setTextColor(AppTheme.ink)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(20), dp(12), dp(20), dp(4))
        })
        wrapper.addView(TextView(activity).apply {
            text = "Customize appearance, storage, and reader defaults."
            textSize = 13.5f
            setTextColor(AppTheme.muted)
            setPadding(dp(20), 0, dp(20), dp(8))
        })

        val groups = listOf(
            SettingsSheet.Group(
                "Appearance",
                listOf(
                    SettingsSheet.Item.Action(
                        IconKind.PALETTE, "App theme", value = AppTheme.mode.label,
                        subtitle = AppTheme.mode.subtitle, dismissOnClick = false
                    ) { showThemePicker(activity, blurTarget, cb.onThemeChanged) },
                    SettingsSheet.Item.Action(
                        IconKind.DROPLET, "Accent color", value = AppTheme.accent.label,
                        subtitle = "Applied to tabs, switches, highlights, and checks",
                        swatchColor = AppTheme.accentBlue, dismissOnClick = false
                    ) { showAccentPicker(activity, blurTarget, cb.onAccentChanged) },
                    SettingsSheet.Item.Toggle(
                        IconKind.MOON, "Night page colors", initial = cb.nightPages,
                        subtitle = "Invert PDF and Office pages for dark reading",
                        onChanged = cb.onNightPagesChanged
                    ),
                    SettingsSheet.Item.Toggle(
                        IconKind.BULB, "Keep screen on", initial = cb.keepScreenOn,
                        subtitle = "Prevent sleep while reading documents",
                        onChanged = cb.onKeepScreenOnChanged
                    ),
                    SettingsSheet.Item.Toggle(
                        IconKind.MARKDOWN, "Render Markdown", initial = cb.renderMarkdown,
                        subtitle = "Display styled headings, lists, and code blocks",
                        onChanged = cb.onRenderMarkdownChanged
                    )
                )
            ),
            SettingsSheet.Group(
                "Library & Storage",
                listOf(
                    SettingsSheet.Item.Action(
                        IconKind.SCAN, "Scan device storage",
                        value = if (cb.hasStorageAccess) "Enabled" else "Off",
                        subtitle = if (cb.hasStorageAccess) "Refresh the local document index"
                        else "Grant storage access to discover files",
                        onClick = cb.onScanClick
                    ),
                    SettingsSheet.Item.Action(
                        IconKind.CACHE, "Clear preview cache", value = "Calculating…",
                        subtitle = "Remove temporary scanned previews only",
                        onClick = cb.onClearCache
                    ),
                    SettingsSheet.Item.Action(
                        IconKind.TRASH, "Clear device index", value = "${cb.deviceDocumentCount} items",
                        subtitle = "Original files on storage stay untouched",
                        onClick = cb.onClearIndex
                    )
                )
            ),
            SettingsSheet.Group(
                "About",
                listOf(
                    SettingsSheet.Item.Action(
                        IconKind.INFO, "About FolioDock", value = "v${cb.versionName}",
                        onClick = cb.onAbout
                    ),
                    SettingsSheet.Item.Action(
                        IconKind.UPDATE, "Check for updates", value = "Releases",
                        subtitle = "Opens GitHub Releases (no network permission used)",
                        onClick = cb.onCheckUpdates
                    ),
                    SettingsSheet.Item.Action(
                        IconKind.SHIELD, "Privacy & security", value = "Offline",
                        onClick = cb.onPrivacy
                    ),
                    SettingsSheet.Item.Action(
                        IconKind.LICENSE, "Open-source licenses",
                        onClick = cb.onLicenses
                    )
                )
            )
        )

        val groupedView = SettingsSheet.buildGroupedList(activity, groups)
        wrapper.addView(groupedView)
        scroll.addView(wrapper)
        parent.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        // Populate preview cache size asynchronously so Settings never blocks the UI thread.
        val cacheValueView = findValueViewByText(groupedView, "Calculating…")
        cb.loadCacheSizeBytes { bytes ->
            cacheValueView?.text = LibraryFormat.formatSize(bytes)
        }

        val listener = cb.onScrollDelta
        if (listener != null && AppTheme.isGlass) {
            var lastY = 0
            scroll.viewTreeObserver.addOnScrollChangedListener {
                val y = scroll.scrollY
                val dy = y - lastY
                lastY = y
                listener(y, dy)
            }
        }
        return scroll
    }

    private fun findValueViewByText(root: View, needle: String): TextView? {
        if (root is TextView && root.text?.toString() == needle) return root
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findValueViewByText(root.getChildAt(i), needle)
                if (found != null) return found
            }
        }
        return null
    }

    fun showThemePicker(activity: Activity, blurTarget: View, onSelected: () -> Unit) {
        val prefs = AppPrefs(activity)
        val items = ThemeMode.values().map { mode ->
            SettingsSheet.Item.Action(
                icon = IconKind.PALETTE,
                title = mode.label,
                subtitle = mode.subtitle,
                checked = (mode == AppTheme.mode)
            ) {
                AppTheme.hapticTick(blurTarget)
                AppTheme.mode = mode
                prefs.themeMode = mode
                onSelected()
            }
        }
        SettingsSheet.showSheet(
            activity, "App theme", "Choose your FolioDock surface style",
            listOf(SettingsSheet.Group("Theme", items)),
            blurTarget = blurTarget
        )
    }

    fun showAccentPicker(activity: Activity, blurTarget: View, onSelected: () -> Unit) {
        val prefs = AppPrefs(activity)
        val items = AccentColor.values().map { accent ->
            val preview = if (AppTheme.isGlass) accent.glassColor else accent.defaultColor
            SettingsSheet.Item.Action(
                icon = IconKind.DROPLET,
                title = accent.label,
                swatchColor = preview,
                checked = (accent == AppTheme.accent)
            ) {
                AppTheme.hapticTick(blurTarget)
                AppTheme.accent = accent
                prefs.accentColor = accent
                onSelected()
            }
        }
        SettingsSheet.showSheet(
            activity, "Accent color", "Highlight color across tabs, switches & badges",
            listOf(SettingsSheet.Group("Accent", items)),
            blurTarget = blurTarget
        )
    }

    fun showSortPicker(activity: Activity, blurTarget: View, current: LibrarySort, onSelected: (LibrarySort) -> Unit) {
        val prefs = AppPrefs(activity)
        val items = LibrarySort.values().map { sort ->
            SettingsSheet.Item.Action(
                icon = IconKind.SORT,
                title = sort.label,
                checked = (sort == current)
            ) {
                AppTheme.hapticTick(blurTarget)
                prefs.librarySort = sort
                onSelected(sort)
            }
        }
        SettingsSheet.showSheet(
            activity, "Sort documents", "Pinned files always stay at the top",
            listOf(SettingsSheet.Group("Order by", items)),
            blurTarget = blurTarget
        )
    }
}
