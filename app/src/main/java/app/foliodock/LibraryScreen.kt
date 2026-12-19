package app.foliodock

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class LibraryEntry(
    val file: File,
    val name: String,
    val size: Long,
    val time: Long,
    val device: Boolean
) {
    val pinKey: String
        get() = if (device) "pin_dev_${file.absolutePath.hashCode()}" else "pin_${file.name}"
}

object LibraryFormat {
    fun formatSize(bytes: Long): String =
        if (bytes < 1024 * 1024) "${(bytes / 1024).coerceAtLeast(1)} KB"
        else String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)

    fun formatRelativeDate(millis: Long): String {
        if (millis <= 0L) return ""
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = millis }
        val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
        val dayDiff = now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> "Today, ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(millis))}"
            sameYear && dayDiff == 1 -> "Yesterday"
            sameYear -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))
            else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
        }
    }
}

/**
 * Recycled ListView-based Files / Recent screen.
 * Keeps scrolling smooth even with thousands of indexed device documents.
 */
class LibraryScreen(
    private val activity: Activity,
    private val recentOnly: Boolean,
    private val prefs: AppPrefs,
    private val directory: File,
    private val initialSearch: String,
    private val initialFilter: String,
    private val initialFolder: String,
    private val initialSort: LibrarySort,
    private val scanStatus: String,
    private val hasStorageAccess: () -> Boolean,
    private val getCopies: () -> List<LibraryEntry>,
    private val getDeviceDocuments: () -> List<DeviceDocument>,
    private val onSearchChanged: (String) -> Unit,
    private val onFilterChanged: (String) -> Unit,
    private val onFolderChanged: (String) -> Unit,
    private val onSortClick: () -> Unit,
    private val onOpenEntry: (LibraryEntry) -> Unit,
    private val onEntryLongPress: (LibraryEntry, () -> Unit) -> Unit,
    private val onResumeFile: (File) -> Unit,
    private val onBackdropDirty: () -> Unit,
    private val onScrollCompact: (Boolean) -> Unit
) {
    private val uiHandler = Handler(Looper.getMainLooper())
    private var searchRunnable: Runnable? = null

    private var currentFilter = initialFilter
    private var currentFolder = initialFolder
    private var currentSearch = initialSearch
    private var displayed = 100

    private var visibleEntries: List<LibraryEntry> = emptyList()
    private var baseListEmpty = true
    private var remainingCount = 0

    var scanStatusView: TextView? = null
        private set

    lateinit var listView: ListView
        private set

    private lateinit var adapter: EntryAdapter

    fun build(parent: FrameLayout) {
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), if (AppTheme.isGlass) dp(66) else dp(4), dp(16), dp(2))
        }

        // Pill Search Bar
        val searchBox = row().apply {
            background = AppTheme.pill(activity, active = false, radiusDp = 24)
            setPadding(dp(16), 0, dp(8), 0)
            minimumHeight = dp(46)
        }
        searchBox.addView(
            LineIconView(activity, IconKind.SEARCH, AppTheme.muted, sizeDp = 19, strokeDp = 1.8f),
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { setMargins(0, 0, dp(10), 0) }
        )
        val search = EditText(activity).apply {
            hint = if (recentOnly) "Search recent documents" else "Search your documents"
            textSize = 15f
            setSingleLine()
            contentDescription = "Search library"
            setTextColor(AppTheme.ink)
            setHintTextColor(AppTheme.muted)
            background = null
            setPadding(0, 0, 0, 0)
            setText(currentSearch)
        }
        searchBox.addView(search, LinearLayout.LayoutParams(0, dp(46), 1f))
        searchBox.addView(
            iconButton(IconKind.FILTER, "Sort options", sizeDp = 19, onSortClick),
            LinearLayout.LayoutParams(dp(38), dp(38))
        )
        header.addView(searchBox, LinearLayout.LayoutParams(-1, dp(46)))

        // Horizontal Pill Filter Chips
        val filterScroll = HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false }
        val filters = row().apply { setPadding(0, dp(12), 0, dp(12)) }
        val chipButtons = mutableMapOf<String, Pair<LinearLayout, TextView>>()

        fun styleChips() {
            chipButtons.forEach { (labelName, pair) ->
                val (chip, tv) = pair
                val selected = currentFilter == labelName
                chip.background = AppTheme.pill(activity, active = selected, radiusDp = 20)
                tv.setTextColor(if (selected) AppTheme.pillActiveInk else AppTheme.ink)
                tv.setTypeface(tv.typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
        }

        LibraryFilters.labels.forEach { filter ->
            val selected = currentFilter == filter
            val chip = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = AppTheme.pill(activity, active = selected, radiusDp = 20)
                setPadding(dp(if (filter == "All") 18 else 10), 0, dp(16), 0)
                minimumHeight = dp(36)
                isClickable = true
                isFocusable = true
            }
            if (filter != "All") {
                chip.addView(
                    DocBadgeView(activity, filter, sizeDp = 22, withTile = false, compactLabel = true),
                    LinearLayout.LayoutParams(dp(22), dp(22)).apply { setMargins(0, 0, dp(6), 0) }
                )
            }
            val tv = label(filter, 13.5f, if (selected) AppTheme.pillActiveInk else AppTheme.ink, bold = selected).apply {
                setSingleLine()
            }
            chip.addView(tv)
            AppTheme.attachPressEffect(chip)
            chip.setOnClickListener {
                currentFilter = filter
                onFilterChanged(filter)
                displayed = 100
                styleChips()
                refresh()
            }
            chipButtons[filter] = chip to tv
            filters.addView(chip, LinearLayout.LayoutParams(-2, dp(36)).apply { setMargins(0, 0, dp(8), 0) })
        }
        filterScroll.addView(filters)
        filterScroll.post {
            val index = LibraryFilters.labels.indexOf(currentFilter)
            if (index >= 0) filterScroll.scrollTo((filters.getChildAt(index).left - dp(8)).coerceAtLeast(0), 0)
        }
        header.addView(filterScroll, LinearLayout.LayoutParams(-1, -2))

        // Compact Folder Filter Pills (Files tab, 2+ folders)
        if (!recentOnly) {
            val accessibleFolders = if (hasStorageAccess()) getDeviceDocuments() else emptyList()
            val folderCounts = linkedMapOf<String, Int>()
            val copies = getCopies()
            if (copies.isNotEmpty()) folderCounts["Imported"] = copies.size
            accessibleFolders.forEach { doc ->
                val parentName = File(doc.path).parentFile?.name?.takeIf { it.isNotBlank() } ?: "Shared storage"
                folderCounts[parentName] = (folderCounts[parentName] ?: 0) + 1
            }
            if (folderCounts.size > 1) {
                val sortedFolders = listOf("All folders") + folderCounts.entries
                    .sortedByDescending { it.value }
                    .take(24)
                    .map { it.key }
                if (currentFolder !in sortedFolders) {
                    currentFolder = "All folders"
                    onFolderChanged(currentFolder)
                }
                val folderScroll = HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false }
                val folderRow = row().apply { setPadding(0, 0, 0, dp(10)) }
                val folderButtons = mutableMapOf<String, Triple<LinearLayout, TextView, LineIconView?>>()

                fun folderPillBg(selected: Boolean): GradientDrawable {
                    val accent = AppTheme.accentBlue
                    return GradientDrawable().apply {
                        cornerRadius = AppTheme.dpf(activity, 16f)
                        if (selected) {
                            setColor(Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent)))
                            setStroke(dp(1), accent)
                        } else {
                            setColor(if (AppTheme.isGlass) Color.argb(18, 255, 255, 255) else Color.rgb(16, 16, 20))
                            setStroke(dp(1), AppTheme.pillStroke)
                        }
                    }
                }

                fun styleFolderChips() {
                    folderButtons.forEach { (fname, triple) ->
                        val (chip, tv, ic) = triple
                        val sel = currentFolder == fname
                        chip.background = folderPillBg(sel)
                        tv.setTextColor(if (sel) AppTheme.accentBlue else AppTheme.muted)
                        tv.setTypeface(Typeface.DEFAULT, if (sel) Typeface.BOLD else Typeface.NORMAL)
                        ic?.setTint(if (sel) AppTheme.accentBlue else AppTheme.muted)
                    }
                }

                sortedFolders.forEach { fname ->
                    val sel = currentFolder == fname
                    val count = folderCounts[fname]
                    val display = if (count != null && fname != "All folders") "$fname · $count" else fname
                    val chip = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = folderPillBg(sel)
                        setPadding(dp(11), 0, dp(12), 0)
                        minimumHeight = dp(31)
                        isClickable = true
                        isFocusable = true
                    }
                    val ic = if (fname != "All folders") {
                        LineIconView(
                            activity, IconKind.FOLDER,
                            color = if (sel) AppTheme.accentBlue else AppTheme.muted,
                            sizeDp = 14, strokeDp = 1.7f
                        ).also {
                            chip.addView(it, LinearLayout.LayoutParams(dp(14), dp(14)).apply { setMargins(0, 0, dp(5), 0) })
                        }
                    } else null
                    val tv = label(display, 12f, if (sel) AppTheme.accentBlue else AppTheme.muted, bold = sel).apply {
                        setSingleLine()
                    }
                    chip.addView(tv)
                    AppTheme.attachPressEffect(chip)
                    chip.setOnClickListener {
                        AppTheme.hapticTick(chip)
                        currentFolder = fname
                        onFolderChanged(fname)
                        displayed = 100
                        styleFolderChips()
                        refresh()
                    }
                    folderButtons[fname] = Triple(chip, tv, ic)
                    folderRow.addView(chip, LinearLayout.LayoutParams(-2, dp(31)).apply { setMargins(0, 0, dp(7), 0) })
                }
                folderScroll.addView(folderRow)
                folderScroll.post {
                    val idx = sortedFolders.indexOf(currentFolder)
                    if (idx >= 0) folderScroll.scrollTo((folderRow.getChildAt(idx).left - dp(8)).coerceAtLeast(0), 0)
                }
                header.addView(folderScroll, LinearLayout.LayoutParams(-1, -2))
            } else {
                currentFolder = "All folders"
                onFolderChanged(currentFolder)
            }
        }

        // "Continue reading" banner (Files tab only)
        if (!recentOnly) {
            val lastFile = prefs.lastOpenedFile?.let { File(directory, it) }
            if (lastFile != null && lastFile.isFile) {
                val lastName = prefs.displayName(lastFile)
                val lastPage = prefs.savedPosition(lastFile) + 1
                val lastExt = DocumentParser.extension(lastName)
                val resumeCard = row().apply {
                    background = AppTheme.card(activity, 16)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    isClickable = true
                    isFocusable = true
                }
                AppTheme.attachPressEffect(resumeCard)
                resumeCard.addView(DocBadgeView(activity, lastExt, sizeDp = 40, withTile = true),
                    LinearLayout.LayoutParams(dp(40), dp(40)))
                val col = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, dp(8), 0)
                }
                col.addView(label("CONTINUE READING", 10.5f, AppTheme.accentBlue, true))
                col.addView(label(lastName, 14.5f, AppTheme.ink, true).apply {
                    setSingleLine(); ellipsize = TextUtils.TruncateAt.END
                })
                col.addView(label("Resume · Page $lastPage", 12f, AppTheme.muted))
                resumeCard.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                resumeCard.addView(LineIconView(activity, IconKind.CHEVRON, AppTheme.muted, sizeDp = 16, strokeDp = 1.8f),
                    LinearLayout.LayoutParams(dp(16), dp(16)))
                resumeCard.setOnClickListener { onResumeFile(lastFile) }
                header.addView(resumeCard, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(2)) })
            }
        }

        // Section Header Row + Sort Pill
        val titleRow = row().apply { setPadding(dp(2), dp(4), 0, dp(6)) }
        titleRow.addView(
            label(if (recentOnly) "Recent documents" else "Your documents", 21f, AppTheme.ink, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        titleRow.addView(pillAction(IconKind.SORT, initialSort.label.substringBefore(" "), onSortClick),
            LinearLayout.LayoutParams(-2, dp(34)))
        header.addView(titleRow)

        // Status Badge Pill
        val statusBadge = label(scanStatus, 12f, AppTheme.muted).apply {
            background = AppTheme.statusBadge(activity)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        scanStatusView = statusBadge
        val badgeWrap = row().apply { setPadding(dp(2), 0, 0, dp(8)) }
        badgeWrap.addView(statusBadge, LinearLayout.LayoutParams(-2, -2))
        header.addView(badgeWrap)

        // Recycled ListView
        listView = ListView(activity).apply {
            divider = ColorDrawable(Color.TRANSPARENT)
            dividerHeight = 0
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, if (AppTheme.isGlass) dp(108) else dp(18))
            addHeaderView(header, null, false)
        }
        adapter = EntryAdapter()
        listView.adapter = adapter
        parent.addView(listView, FrameLayout.LayoutParams(-1, -1))

        if (AppTheme.isGlass) {
            var lastTop = 0
            var lastFirst = 0
            listView.setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {}
                override fun onScroll(view: AbsListView?, firstVisibleItem: Int, visibleItemCount: Int, totalItemCount: Int) {
                    val top = view?.getChildAt(0)?.top ?: 0
                    val dy = when {
                        firstVisibleItem > lastFirst -> dp(12)
                        firstVisibleItem < lastFirst -> -dp(12)
                        else -> lastTop - top
                    }
                    lastFirst = firstVisibleItem
                    lastTop = top
                    if (firstVisibleItem == 0 && top >= -dp(12)) onScrollCompact(false)
                    else if (dy > dp(6)) onScrollCompact(true)
                    else if (dy < -dp(6)) onScrollCompact(false)
                    onBackdropDirty()
                }
            })
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentSearch = search.text.toString()
                onSearchChanged(currentSearch)
                displayed = 100
                searchRunnable?.let { uiHandler.removeCallbacks(it) }
                val task = Runnable { refresh() }
                searchRunnable = task
                uiHandler.postDelayed(task, 150L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        refresh()
    }

    fun cleanup() {
        searchRunnable?.let { uiHandler.removeCallbacks(it) }
    }

    fun refresh() {
        val accessible = if (hasStorageAccess()) getDeviceDocuments() else emptyList()
        val combined = getCopies() + accessible.map {
            LibraryEntry(File(it.path), it.name, it.size, it.modified, true)
        }
        val comparator: Comparator<LibraryEntry> = when (initialSort) {
            LibrarySort.RECENT -> compareByDescending { it.time }
            LibrarySort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            LibrarySort.SIZE -> compareByDescending { it.size }
            LibrarySort.TYPE -> compareBy<LibraryEntry> { DocumentParser.extension(it.name) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val baseList = if (recentOnly) {
            combined.sortedByDescending { it.time }.take(50)
        } else {
            combined.sortedWith(compareByDescending<LibraryEntry> { prefs.isPinned(it.pinKey) }.then(comparator))
        }
        baseListEmpty = baseList.isEmpty()
        val q = currentSearch
        val filtered = baseList.filter { f ->
            (q.isBlank() || f.name.contains(q, true)) &&
                LibraryFilters.matches(currentFilter, f.name) &&
                (recentOnly || currentFolder == "All folders" || folderLabel(f) == currentFolder)
        }
        visibleEntries = filtered.take(displayed)
        remainingCount = (filtered.size - visibleEntries.size).coerceAtLeast(0)
        adapter.notifyDataSetChanged()
        if (AppTheme.isGlass) {
            listView.post { onBackdropDirty() }
        }
    }

    private fun folderLabel(entry: LibraryEntry): String =
        if (entry.device) entry.file.parentFile?.name?.takeIf { it.isNotBlank() } ?: "Shared storage"
        else "Imported"

    private inner class EntryAdapter : BaseAdapter() {
        private val typeDoc = 0
        private val typeEmpty = 1
        private val typeMore = 2

        override fun getViewTypeCount(): Int = 3

        override fun getItemViewType(position: Int): Int = when {
            visibleEntries.isEmpty() -> typeEmpty
            position == visibleEntries.size -> typeMore
            else -> typeDoc
        }

        override fun getCount(): Int = when {
            visibleEntries.isEmpty() -> 1
            remainingCount > 0 -> visibleEntries.size + 1
            else -> visibleEntries.size
        }

        override fun getItem(position: Int): Any? =
            if (position < visibleEntries.size) visibleEntries[position] else null

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            return when (getItemViewType(position)) {
                typeEmpty -> buildEmptyView()
                typeMore -> buildMoreView()
                else -> bindDocView(visibleEntries[position], convertView)
            }
        }

        private fun buildEmptyView(): View {
            val wrap = FrameLayout(activity).apply { setPadding(dp(18), dp(2), dp(18), dp(4)) }
            val empty = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = AppTheme.card(activity, 16)
                setPadding(dp(20), dp(24), dp(20), dp(24))
            }
            empty.addView(label(if (baseListEmpty) "No documents yet" else "No matching documents", 18f, AppTheme.ink, true))
            empty.addView(label("Tap Scan to find device documents, or + Open to choose one.\nPrivate, offline, and saved on this device.", 14f, AppTheme.muted))
            wrap.addView(empty, FrameLayout.LayoutParams(-1, -2))
            return wrap
        }

        private fun buildMoreView(): View {
            val wrap = FrameLayout(activity).apply { setPadding(dp(16), dp(8), dp(16), dp(4)) }
            val more = pillAction(null, "Show more ($remainingCount remaining)") {
                displayed += 100
                refresh()
            }
            wrap.addView(more, FrameLayout.LayoutParams(-1, dp(44)))
            return wrap
        }

        private fun bindDocView(entry: LibraryEntry, convertView: View?): View {
            val holder: DocHolder
            val container: FrameLayout
            if (convertView?.tag is DocHolder) {
                container = convertView as FrameLayout
                holder = container.tag as DocHolder
            } else {
                container = FrameLayout(activity).apply { setPadding(dp(16), dp(4), dp(16), dp(4)) }
                val card = row().apply {
                    background = AppTheme.card(activity, 16)
                    setPadding(dp(12), dp(11), dp(12), dp(11))
                    isClickable = true
                    isFocusable = true
                }
                AppTheme.attachPressEffect(card)
                val badgeSlot = FrameLayout(activity)
                card.addView(badgeSlot, LinearLayout.LayoutParams(dp(46), dp(46)))
                val info = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, dp(8), 0)
                }
                val title = label("", 15f, AppTheme.ink, true).apply {
                    setSingleLine(); ellipsize = TextUtils.TruncateAt.END
                }
                val meta = label("", 12f, AppTheme.muted).apply {
                    setSingleLine(); ellipsize = TextUtils.TruncateAt.END
                }
                info.addView(title)
                info.addView(meta)
                card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(LineIconView(activity, IconKind.CHEVRON, AppTheme.muted, sizeDp = 16, strokeDp = 1.8f),
                    LinearLayout.LayoutParams(dp(16), dp(16)))
                container.addView(card, FrameLayout.LayoutParams(-1, -2))
                holder = DocHolder(card, badgeSlot, title, meta)
                container.tag = holder
            }

            val ext = DocumentParser.extension(entry.name)
            if (holder.lastExt != ext) {
                holder.lastExt = ext
                holder.badgeSlot.removeAllViews()
                holder.badgeSlot.addView(
                    DocBadgeView(activity, ext, sizeDp = 46, withTile = true),
                    FrameLayout.LayoutParams(dp(46), dp(46))
                )
            }
            val pinned = prefs.isPinned(entry.pinKey)
            holder.title.text = if (pinned) "★ ${entry.name}" else entry.name
            val where = if (entry.device) entry.file.parentFile?.name ?: "Shared storage" else "Imported copy"
            val whenStr = LibraryFormat.formatRelativeDate(entry.time)
            holder.meta.text = "${LibraryFormat.formatSize(entry.size)}  ·  $where  ·  $whenStr"
            holder.card.setOnClickListener { onOpenEntry(entry) }
            holder.card.setOnLongClickListener {
                onEntryLongPress(entry, ::refresh)
                true
            }
            return container
        }
    }

    private class DocHolder(
        val card: LinearLayout,
        val badgeSlot: FrameLayout,
        val title: TextView,
        val meta: TextView,
        var lastExt: String = ""
    )

    private fun dp(n: Int) = AppTheme.dp(activity, n)
    private fun row() = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun label(value: String, size: Float = 16f, color: Int = AppTheme.ink, bold: Boolean = false) =
        TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1f)
        }
    private fun iconButton(icon: IconKind, description: String, sizeDp: Int = 20, action: () -> Unit) =
        FrameLayout(activity).apply {
            contentDescription = description
            isClickable = true
            isFocusable = true
            addView(LineIconView(activity, icon, AppTheme.ink, sizeDp = sizeDp, strokeDp = 1.8f),
                FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER))
            AppTheme.attachPressEffect(this)
            setOnClickListener { action() }
        }
    private fun pillAction(icon: IconKind?, value: String, action: () -> Unit) =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = AppTheme.pill(activity, active = false, radiusDp = 22)
            setPadding(dp(12), 0, dp(14), 0)
            minimumHeight = dp(38)
            isClickable = true
            isFocusable = true
            if (icon != null) {
                addView(LineIconView(activity, icon, AppTheme.ink, sizeDp = 16, strokeDp = 1.8f),
                    LinearLayout.LayoutParams(dp(16), dp(16)).apply { setMargins(0, 0, dp(6), 0) })
            }
            addView(label(value, 13.5f, AppTheme.ink, bold = false).apply { setSingleLine() })
            AppTheme.attachPressEffect(this)
            setOnClickListener { action() }
        }
}
