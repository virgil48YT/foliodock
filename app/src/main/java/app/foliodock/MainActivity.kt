package app.foliodock

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.*
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("library", MODE_PRIVATE) }
    private val directory by lazy { File(filesDir, "documents").apply { mkdirs() } }
    private lateinit var root: LinearLayout
    private var readerHeaderView: View? = null
    private var chromeVisible = true
    private var pdf: PdfReaderView? = null
    private var office: OfficeReaderView? = null
    private var nightPages = false
    private var keepScreenOn = false
    private var renderMarkdown = true
    private var currentFile: File? = null
    private var currentName = ""
    private var currentTextOnly = false
    private var document: ParsedDocument? = null
    private var sectionIndex = 0
    private var rowStart = 0
    private var query = ""
    private var searchResult = -1
    private var searchKey = ""
    private data class Match(val section: Int, val row: Int = 0)
    private var matches = emptyList<Match>()
    private lateinit var body: LinearLayout
    private lateinit var resultLabel: TextView
    private var textSizeSp = 17f
    private var token = 0

    private enum class HomeTab { FILES, RECENT, SETTINGS }
    private var activeTab = HomeTab.FILES
    private var libraryFilter = "All"
    private var libraryFolder = "All folders"
    private var librarySort = LibrarySort.RECENT
    private var librarySearch = ""
    private var cachedCopies = emptyList<LibraryEntry>()
    private var deviceDocuments = emptyList<DeviceDocument>()
    private var scanRunning = false
    private var libraryVisible = false
    private var scanStatus = "Scan storage to find documents on this device."
    private var scanStatusView: TextView? = null
    private var glassHeader: GlassHeaderFrame? = null
    private var glassNavBar: LiquidNavBar? = null
    private var libraryBodyArea: FrameLayout? = null
    private var headerActionsView: LinearLayout? = null
    private var searchRunnable: Runnable? = null
    private val cancelScan = AtomicBoolean(false)
    private val indexFile by lazy { File(filesDir, "device-documents.index") }
    private data class LibraryEntry(val file: File, val name: String, val size: Long, val time: Long, val device: Boolean) {
        val pinKey: String get() = if (device) "pin_dev_${file.absolutePath.hashCode()}" else "pin_${file.name}"
    }

    companion object {
        private const val ACTION_SHORTCUT_RESUME = "app.foliodock.action.RESUME"
        private const val ACTION_SHORTCUT_RECENT = "app.foliodock.action.RECENT"
        private const val ACTION_SHORTCUT_OPEN = "app.foliodock.action.OPEN"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.mode = ThemeMode.fromId(prefs.getString("app_theme", ThemeMode.DEFAULT.id))
        AppTheme.accent = AccentColor.fromId(prefs.getString("accent_color", AccentColor.BLUE.id))
        nightPages = prefs.getBoolean("night_pages", false)
        keepScreenOn = prefs.getBoolean("keep_screen_on", false)
        renderMarkdown = prefs.getBoolean("render_markdown", true)
        librarySort = LibrarySort.values().getOrNull(prefs.getInt("library_sort", 0)) ?: LibrarySort.RECENT
        applyKeepScreenOn()
        showLibrary()
        updateAppShortcuts()
        val initialToken = token
        worker.execute {
            val saved = try { DeviceIndex.read(indexFile) } catch (_: Exception) { emptyList() }
            val copies = loadImportedCopies()
            runOnUiThread {
                if (!isDestroyed) {
                    deviceDocuments = saved
                    cachedCopies = copies
                    if (saved.isNotEmpty()) scanStatus = "${saved.size} device documents indexed · Tap Scan to refresh"
                    if (token == initialToken) showLibrary()
                }
            }
        }
        val uri = intent.takeIf { it.action == Intent.ACTION_VIEW }?.data
        val shortcutAction = intent.action?.takeIf {
            it == ACTION_SHORTCUT_RESUME || it == ACTION_SHORTCUT_RECENT || it == ACTION_SHORTCUT_OPEN
        }
        if (uri != null) importDocument(uri)
        else if (shortcutAction != null) handleShortcutAction(shortcutAction)
        else savedInstanceState?.getString("file")?.let { file ->
            val f = File(directory, file)
            if (f.isFile && f.canonicalFile.parentFile == directory.canonicalFile) {
                open(
                    f,
                    textOnly = savedInstanceState.getBoolean("textOnly", false),
                    restoreSection = savedInstanceState.getInt("sectionIndex", 0),
                    restoreRow = savedInstanceState.getInt("rowStart", 0),
                    restoreQuery = savedInstanceState.getString("query", "") ?: ""
                )
            }
        }
        if (savedInstanceState == null && uri == null && shortcutAction == null && !prefs.getBoolean("storage_explained", false)) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) explainStorage()
            }
        }
    }

    private fun handleShortcutAction(action: String) {
        when (action) {
            ACTION_SHORTCUT_RESUME -> {
                val lastFile = prefs.getString("last_opened_file", null)?.let { File(directory, it) }
                if (lastFile != null && lastFile.isFile) open(lastFile)
                else { activeTab = HomeTab.FILES; showLibrary(); toast("No recent document to resume yet.") }
            }
            ACTION_SHORTCUT_RECENT -> {
                activeTab = HomeTab.RECENT
                showLibrary()
            }
            ACTION_SHORTCUT_OPEN -> {
                activeTab = HomeTab.FILES
                showLibrary()
                window.decorView.post { if (!isFinishing && !isDestroyed) pick() }
            }
        }
    }

    private fun updateAppShortcuts() {
        try {
            val sm = getSystemService(ShortcutManager::class.java) ?: return
            val list = mutableListOf<ShortcutInfo>()
            val lastFile = prefs.getString("last_opened_file", null)?.let { File(directory, it) }
            if (lastFile != null && lastFile.isFile) {
                val lastName = (prefs.getString("name_${lastFile.name}", lastFile.name) ?: lastFile.name).take(26)
                list += ShortcutInfo.Builder(this, "resume")
                    .setShortLabel("Resume reading")
                    .setLongLabel("Resume $lastName")
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_resume))
                    .setIntent(Intent(this, MainActivity::class.java).apply { action = ACTION_SHORTCUT_RESUME })
                    .build()
            }
            list += ShortcutInfo.Builder(this, "recent")
                .setShortLabel("Recent")
                .setLongLabel("Recent documents")
                .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_recent))
                .setIntent(Intent(this, MainActivity::class.java).apply { action = ACTION_SHORTCUT_RECENT })
                .build()
            list += ShortcutInfo.Builder(this, "open")
                .setShortLabel("Open file")
                .setLongLabel("Open a document")
                .setIcon(Icon.createWithResource(this, R.drawable.ic_shortcut_open))
                .setIntent(Intent(this, MainActivity::class.java).apply { action = ACTION_SHORTCUT_OPEN })
                .build()
            sm.dynamicShortcuts = list
        } catch (_: Exception) {
            // Safe fallback on OEM launchers that reject shortcut updates
        }
    }

    private fun loadImportedCopies(): List<LibraryEntry> =
        directory.listFiles()?.filter {
            it.isFile && !it.name.endsWith(".part") && !it.name.startsWith("scan-") && !it.name.startsWith("export-")
        }?.map {
            LibraryEntry(it, prefs.getString("name_${it.name}", it.name) ?: it.name,
                it.length(), prefs.getLong("time_${it.name}", it.lastModified()), false)
        } ?: emptyList()

    private fun refreshCopiesAsync(onDone: (() -> Unit)? = null) {
        worker.execute {
            val copies = loadImportedCopies()
            runOnUiThread {
                if (!isDestroyed) {
                    cachedCopies = copies
                    onDone?.invoke()
                }
            }
        }
    }

    private fun previewCacheBytes(): Long =
        directory.listFiles()?.filter { it.isFile && it.name.startsWith("scan-") }?.sumOf { it.length() } ?: 0L

    private fun applyKeepScreenOn() {
        if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun isPinned(entry: LibraryEntry) = prefs.getBoolean(entry.pinKey, false)
    private fun togglePinned(entry: LibraryEntry) {
        AppTheme.hapticTick(root)
        val next = !isPinned(entry)
        prefs.edit().putBoolean(entry.pinKey, next).apply()
        toast(if (next) "Pinned to top." else "Unpinned.")
    }

    private fun bookmarksFor(file: File): List<Int> =
        prefs.getStringSet("bm_${file.name}", null)
            ?.mapNotNull { it.toIntOrNull() }?.sorted() ?: emptyList()

    private fun toggleBookmark(file: File, pageIndex: Int): Boolean {
        AppTheme.hapticTick(root)
        val current = bookmarksFor(file).toMutableSet()
        val added = if (pageIndex in current) {
            current.remove(pageIndex); false
        } else {
            current.add(pageIndex); true
        }
        prefs.edit().putStringSet("bm_${file.name}", current.map { it.toString() }.toSet()).apply()
        return added
    }

    private fun shareBitmapAsPng(bitmap: Bitmap?, label: String) {
        if (bitmap == null) { toast("Could not capture current page."); return }
        worker.execute {
            try {
                // Clean old temp PNG exports
                directory.listFiles()?.filter { it.isFile && it.name.startsWith("export-") }?.forEach { it.delete() }
                val outFile = File(directory, "export-${System.currentTimeMillis()}.png")
                FileOutputStream(outFile).use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 95, stream)
                }
                bitmap.recycle()
                runOnUiThread {
                    if (!isDestroyed) {
                        val uri = sharingUri(outFile)
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            clipData = ClipData.newRawUri(label, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        try { startActivity(Intent.createChooser(send, "Share page as PNG")) }
                        catch (_: Exception) { toast("No sharing app is available.") }
                    }
                }
            } catch (_: Exception) {
                bitmap.recycle()
                runOnUiThread { if (!isDestroyed) toast("Could not export page as PNG.") }
            }
        }
    }

    private fun openUpdatePage() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/virgil48YT/foliodock/releases/latest")))
        } catch (_: Exception) {
            toast("No browser available to check for updates.")
        }
    }

    private fun savedPosition(file: File): Int = prefs.getInt("pos_${file.name}", 0).coerceAtLeast(0)
    private fun savePosition(file: File, page: Int) {
        if (page >= 0) prefs.edit().putInt("pos_${file.name}", page).apply()
    }

    private fun trimPreviewCache() {
        val maxBytes = 250L * 1024 * 1024
        val previews = directory.listFiles()?.filter { it.isFile && it.name.startsWith("scan-") }
            ?.sortedBy { it.lastModified() }?.toMutableList() ?: return
        var total = previews.sumOf { it.length() }
        while (total > maxBytes && previews.isNotEmpty()) {
            val oldest = previews.removeAt(0)
            if (oldest.absolutePath == currentFile?.absolutePath) continue
            val len = oldest.length()
            if (oldest.delete()) total -= len
        }
    }

    private fun clearPreviewCache(onDone: (() -> Unit)? = null) {
        worker.execute {
            var count = 0
            var bytes = 0L
            directory.listFiles()?.filter { it.isFile && it.name.startsWith("scan-") }?.forEach { f ->
                val len = f.length()
                if (f.delete()) {
                    prefs.edit().remove("name_${f.name}").remove("time_${f.name}").remove("pos_${f.name}").apply()
                    count++
                    bytes += len
                }
            }
            runOnUiThread {
                if (!isDestroyed) {
                    toast(if (count == 0) "Preview cache is already empty."
                        else "Cleared $count cached previews (${formatSize(bytes)}). Originals unchanged.")
                    onDone?.invoke()
                }
            }
        }
    }

    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        readerHeaderView?.visibility = if (chromeVisible) View.VISIBLE else View.GONE
        pdf?.setChromeVisible(chromeVisible)
        office?.setChromeVisible(chromeVisible)
    }

    override fun onResume() {
        super.onResume()
        if (prefs.getBoolean("storage_pending", false)) {
            prefs.edit().putBoolean("storage_pending", false).apply()
            if (hasStorageAccess()) scanDevice()
            else toast("Storage access was not granted. Open still lets you select individual files.")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { importDocument(it) }
            ACTION_SHORTCUT_RESUME, ACTION_SHORTCUT_RECENT, ACTION_SHORTCUT_OPEN ->
                handleShortcutAction(intent.action!!)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        currentFile?.let {
            outState.putString("file", it.name)
            outState.putBoolean("textOnly", currentTextOnly)
            outState.putInt("sectionIndex", sectionIndex)
            outState.putInt("rowStart", rowStart)
            outState.putString("query", query)
        }
        super.onSaveInstanceState(outState)
    }

    private fun dp(n: Int) = AppTheme.dp(this, n)
    private fun label(value: String, size: Float = 16f, color: Int = AppTheme.ink, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(dp(3).toFloat(), 1f)
    }

    private fun pillAction(
        icon: IconKind?,
        value: String,
        primary: Boolean = false,
        action: () -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        background = AppTheme.pill(this@MainActivity, active = primary, radiusDp = 22)
        setPadding(dp(12), 0, dp(14), 0)
        minimumHeight = dp(38)
        isClickable = true
        isFocusable = true
        val tint = if (primary) AppTheme.pillActiveInk else AppTheme.ink
        if (icon != null) {
            addView(LineIconView(this@MainActivity, icon, tint, sizeDp = 16, strokeDp = 1.8f),
                LinearLayout.LayoutParams(dp(16), dp(16)).apply { setMargins(0, 0, dp(6), 0) })
        }
        addView(label(value, 13.5f, tint, bold = primary).apply { setSingleLine() })
        AppTheme.attachPressEffect(this)
        setOnClickListener { action() }
    }

    private fun iconButton(icon: IconKind, description: String, sizeDp: Int = 22, action: () -> Unit): FrameLayout = FrameLayout(this).apply {
        contentDescription = description
        isClickable = true
        isFocusable = true
        addView(LineIconView(this@MainActivity, icon, AppTheme.ink, sizeDp = sizeDp, strokeDp = 1.8f),
            FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER))
        AppTheme.attachPressEffect(this)
        setOnClickListener { action() }
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun LinearLayout.add(view: View, width: Int = LinearLayout.LayoutParams.MATCH_PARENT, height: Int = LinearLayout.LayoutParams.WRAP_CONTENT, margin: Int = 0) {
        addView(view, LinearLayout.LayoutParams(width, height).apply { setMargins(dp(margin), dp(margin), dp(margin), dp(margin)) })
    }

    private fun newScreen() {
        libraryVisible = false
        scanStatusView = null
        readerHeaderView = null
        glassHeader = null
        glassNavBar = null
        libraryBodyArea = null
        headerActionsView = null
        pdf?.close(); pdf = null
        office?.close(); office = null
        root = column().apply { background = AppTheme.screenBackground() }
        setContentView(root)
        window.statusBarColor = AppTheme.background
        window.navigationBarColor = if (currentFile != null) Color.BLACK else AppTheme.bottomBarBg
        // Target 35 uses edge-to-edge. Keep all interactive content outside system bars.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars())
                .let { intArrayOf(it.left, it.top, it.right, it.bottom) }
            else @Suppress("DEPRECATION") intArrayOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            v.setPadding(bars[0], bars[1], bars[2], bars[3])
            insets
        }
        root.requestApplyInsets()
    }

    private fun showLibrary() {
        token++
        currentFile = null
        document = null
        newScreen()
        libraryVisible = true

        // Top Header (matches Photo 2; frosted/refractive glass in Liquid Glass mode)
        val headerRow = row().apply {
            setPadding(dp(18), dp(8), dp(6), dp(8))
        }
        headerRow.addView(label("FolioDock", 22f, AppTheme.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        val actionsRow = row().apply {
            val scanLabel = if (scanRunning) "Stop" else "Scan"
            addView(pillAction(IconKind.SCAN, scanLabel, primary = false) {
                if (scanRunning) { cancelScan.set(true); toast("Stopping scan…") }
                else if (hasStorageAccess()) scanDevice() else explainStorage()
            }, LinearLayout.LayoutParams(-2, dp(38)).apply { setMargins(0, 0, dp(8), 0) })
            addView(pillAction(IconKind.PLUS, "Open", primary = true) { pick() },
                LinearLayout.LayoutParams(-2, dp(38)).apply { setMargins(0, 0, dp(2), 0) })
            visibility = if (activeTab == HomeTab.SETTINGS) View.GONE else View.VISIBLE
        }
        headerActionsView = actionsRow
        headerRow.addView(actionsRow, LinearLayout.LayoutParams(-2, -2))
        headerRow.addView(iconButton(IconKind.MORE, "Library options", sizeDp = 20) { libraryOptions() },
            LinearLayout.LayoutParams(dp(42), dp(42)))

        val contentHost = FrameLayout(this)
        val bodyArea = FrameLayout(this)
        libraryBodyArea = bodyArea
        val navBar = buildBottomNav()

        if (AppTheme.isGlass) {
            root.clipChildren = false
            root.clipToPadding = false
            root.addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f))
            contentHost.clipChildren = false
            contentHost.clipToPadding = false
            contentHost.addView(bodyArea, FrameLayout.LayoutParams(-1, -1))

            val gh = GlassHeaderFrame(this).apply {
                addView(headerRow, FrameLayout.LayoutParams(-1, -1))
            }
            glassHeader = gh
            contentHost.addView(gh, FrameLayout.LayoutParams(-1, dp(58), Gravity.TOP))

            val lnb = navBar as? LiquidNavBar
            glassNavBar = lnb
            // Compact centered floating stadium pill matching iOS 26 Photos dock
            val pillWidth = min(resources.displayMetrics.widthPixels - dp(48), dp(316))
            contentHost.addView(navBar, FrameLayout.LayoutParams(pillWidth, dp(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(18)
            })

            if (activeTab == HomeTab.SETTINGS) buildSettingsTab(bodyArea)
            else buildFilesTab(bodyArea, recentOnly = (activeTab == HomeTab.RECENT))

            gh.bindBackdrop(bodyArea)
            lnb?.bindBackdrop(bodyArea)
            bodyArea.post {
                if (!isDestroyed && libraryVisible) {
                    gh.notifyBackdropChanged()
                    lnb?.notifyBackdropChanged()
                }
            }
        } else {
            headerRow.setBackgroundColor(AppTheme.headerBg)
            root.add(headerRow, height = dp(58))
            root.addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f))
            contentHost.addView(bodyArea, FrameLayout.LayoutParams(-1, -1))
            if (activeTab == HomeTab.SETTINGS) buildSettingsTab(bodyArea)
            else buildFilesTab(bodyArea, recentOnly = (activeTab == HomeTab.RECENT))
            glassNavBar = navBar as? LiquidNavBar
            root.add(navBar, height = dp(60))
        }
    }

    /** Swap active library tab in place so LiquidNavBar springs & prism fade-out finish smoothly. */
    private fun swapLibraryTab(target: HomeTab) {
        val body = libraryBodyArea
        if (!libraryVisible || body == null) {
            activeTab = target
            showLibrary()
            return
        }
        activeTab = target
        headerActionsView?.visibility = if (target == HomeTab.SETTINGS) View.GONE else View.VISIBLE
        scanStatusView = null
        searchRunnable?.let { uiHandler.removeCallbacks(it) }
        body.removeAllViews()
        if (target == HomeTab.SETTINGS) buildSettingsTab(body)
        else buildFilesTab(body, recentOnly = (target == HomeTab.RECENT))
        val tabIdx = when (target) {
            HomeTab.FILES -> 0
            HomeTab.RECENT -> 1
            HomeTab.SETTINGS -> 2
        }
        glassNavBar?.setSelectedIndex(tabIdx, animate = true)
        glassNavBar?.setCompact(false)
        if (AppTheme.isGlass) {
            body.post {
                if (!isDestroyed && libraryVisible) {
                    glassHeader?.notifyBackdropChanged()
                    glassNavBar?.notifyBackdropChanged()
                }
            }
        }
    }

    private fun attachGlassScrollListener(scroll: ScrollView) {
        if (!AppTheme.isGlass) return
        var lastScrollY = 0
        scroll.viewTreeObserver.addOnScrollChangedListener {
            if (isDestroyed || !libraryVisible) return@addOnScrollChangedListener
            val y = scroll.scrollY
            val dy = y - lastScrollY
            lastScrollY = y
            if (y <= dp(12)) {
                glassNavBar?.setCompact(false)
            } else if (dy > dp(6)) {
                glassNavBar?.setCompact(true)
            } else if (dy < -dp(6)) {
                glassNavBar?.setCompact(false)
            }
            glassHeader?.notifyBackdropChanged()
            glassNavBar?.notifyBackdropChanged()
        }
    }

    private fun buildSettingsTab(parent: FrameLayout) {
        scanStatusView = null
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        val wrapper = column().apply {
            setPadding(0, if (AppTheme.isGlass) dp(60) else 0, 0, if (AppTheme.isGlass) dp(104) else dp(8))
        }
        wrapper.addView(label("Settings", 26f, AppTheme.ink, true).apply {
            setPadding(dp(20), dp(12), dp(20), dp(4))
        })
        wrapper.addView(label("Customize appearance, storage, and reader defaults.", 13.5f, AppTheme.muted).apply {
            setPadding(dp(20), 0, dp(20), dp(8))
        })
        val cacheSizeLabel = formatSize(previewCacheBytes())
        val groups = listOf(
            SettingsSheet.Group("Appearance", listOf(
                SettingsSheet.Item.Action(
                    IconKind.PALETTE, "App theme", value = AppTheme.mode.label,
                    subtitle = AppTheme.mode.subtitle, dismissOnClick = false
                ) { showThemePicker() },
                SettingsSheet.Item.Action(
                    IconKind.DROPLET, "Accent color", value = AppTheme.accent.label,
                    subtitle = "Applied to tabs, switches, highlights, and checks",
                    swatchColor = AppTheme.accentBlue, dismissOnClick = false
                ) { showAccentPicker() },
                SettingsSheet.Item.Toggle(
                    IconKind.MOON, "Night page colors", initial = nightPages,
                    subtitle = "Invert PDF and Office pages for dark reading"
                ) { checked ->
                    nightPages = checked
                    prefs.edit().putBoolean("night_pages", checked).apply()
                },
                SettingsSheet.Item.Toggle(
                    IconKind.BULB, "Keep screen on", initial = keepScreenOn,
                    subtitle = "Prevent sleep while reading documents"
                ) { checked ->
                    keepScreenOn = checked
                    prefs.edit().putBoolean("keep_screen_on", checked).apply()
                    applyKeepScreenOn()
                },
                SettingsSheet.Item.Toggle(
                    IconKind.MARKDOWN, "Render Markdown", initial = renderMarkdown,
                    subtitle = "Display styled headings, lists, and code blocks"
                ) { checked ->
                    renderMarkdown = checked
                    prefs.edit().putBoolean("render_markdown", checked).apply()
                }
            )),
            SettingsSheet.Group("Library & Storage", listOf(
                SettingsSheet.Item.Action(
                    IconKind.SCAN, "Scan device storage",
                    value = if (hasStorageAccess()) "Enabled" else "Off",
                    subtitle = if (hasStorageAccess()) "Refresh the local document index" else "Grant storage access to discover files"
                ) {
                    if (hasStorageAccess()) { activeTab = HomeTab.FILES; scanDevice() }
                    else explainStorage()
                },
                SettingsSheet.Item.Action(
                    IconKind.CACHE, "Clear preview cache", value = cacheSizeLabel,
                    subtitle = "Remove temporary scanned previews only"
                ) {
                    clearPreviewCache { if (libraryVisible && activeTab == HomeTab.SETTINGS) showLibrary() }
                },
                SettingsSheet.Item.Action(
                    IconKind.TRASH, "Clear device index", value = "${deviceDocuments.size} items",
                    subtitle = "Original files on storage stay untouched"
                ) {
                    if (scanRunning) { toast("Stop the scan before clearing the index."); return@Action }
                    indexFile.delete()
                    deviceDocuments = emptyList()
                    scanStatus = "Device index cleared · Originals unchanged"
                    toast("Device index cleared.")
                    showLibrary()
                }
            )),
            SettingsSheet.Group("About", listOf(
                SettingsSheet.Item.Action(
                    IconKind.INFO, "About FolioDock", value = "v${appVersionName()}"
                ) { about() },
                SettingsSheet.Item.Action(
                    IconKind.UPDATE, "Check for updates", value = "Releases",
                    subtitle = "Opens GitHub Releases (no network permission used)"
                ) { openUpdatePage() },
                SettingsSheet.Item.Action(
                    IconKind.SHIELD, "Privacy & security", value = "Offline"
                ) {
                    error("Privacy & security", "FolioDock declares zero network permissions, no analytics, no ads, and no cloud sync.\n\nOnly local storage permissions are used for scanning. LibreOffice runs offline with macros disabled and security set to Very High. Android backups are disabled.")
                },
                SettingsSheet.Item.Action(
                    IconKind.LICENSE, "Open-source licenses"
                ) { showLicenses() }
            ))
        )
        wrapper.addView(SettingsSheet.buildGroupedList(this, groups))
        scroll.addView(wrapper)
        parent.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        attachGlassScrollListener(scroll)
    }

    private fun showThemePicker() {
        val modes = ThemeMode.values()
        val items = modes.map { mode ->
            SettingsSheet.Item.Action(
                icon = IconKind.PALETTE,
                title = mode.label,
                subtitle = mode.subtitle,
                checked = (mode == AppTheme.mode)
            ) {
                AppTheme.hapticTick(root)
                AppTheme.mode = mode
                prefs.edit().putString("app_theme", mode.id).apply()
                if (libraryVisible) showLibrary()
            }
        }
        SettingsSheet.showSheet(
            this, "App theme", "Choose your FolioDock surface style",
            listOf(SettingsSheet.Group("Theme", items)),
            blurTarget = root
        )
    }

    private fun showAccentPicker() {
        val items = AccentColor.values().map { accent ->
            val preview = if (AppTheme.isGlass) accent.glassColor else accent.defaultColor
            SettingsSheet.Item.Action(
                icon = IconKind.DROPLET,
                title = accent.label,
                swatchColor = preview,
                checked = (accent == AppTheme.accent)
            ) {
                AppTheme.hapticTick(root)
                AppTheme.accent = accent
                prefs.edit().putString("accent_color", accent.id).apply()
                if (libraryVisible) showLibrary()
            }
        }
        SettingsSheet.showSheet(
            this, "Accent color", "Highlight color across tabs, switches & badges",
            listOf(SettingsSheet.Group("Accent", items)),
            blurTarget = root
        )
    }

    private fun folderLabel(entry: LibraryEntry): String =
        if (entry.device) entry.file.parentFile?.name?.takeIf { it.isNotBlank() } ?: "Shared storage"
        else "Imported"

    private fun buildFilesTab(parent: FrameLayout, recentOnly: Boolean) {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        val content = column().apply {
            setPadding(dp(16), if (AppTheme.isGlass) dp(66) else dp(4), dp(16), if (AppTheme.isGlass) dp(108) else dp(18))
        }
        scroll.addView(content)
        parent.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        attachGlassScrollListener(scroll)

        // Pill Search Bar (matches Photo 2)
        val searchBox = row().apply {
            background = AppTheme.pill(this@MainActivity, active = false, radiusDp = 24)
            setPadding(dp(16), 0, dp(8), 0)
            minimumHeight = dp(46)
        }
        searchBox.addView(LineIconView(this, IconKind.SEARCH, AppTheme.muted, sizeDp = 19, strokeDp = 1.8f),
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { setMargins(0, 0, dp(10), 0) })
        val search = EditText(this).apply {
            hint = if (recentOnly) "Search recent documents" else "Search your documents"
            textSize = 15f
            setSingleLine()
            contentDescription = "Search library"
            setTextColor(AppTheme.ink)
            setHintTextColor(AppTheme.muted)
            background = null
            setPadding(0, 0, 0, 0)
            setText(librarySearch)
        }
        searchBox.addView(search, LinearLayout.LayoutParams(0, dp(46), 1f))
        searchBox.addView(iconButton(IconKind.FILTER, "Sort options", sizeDp = 19) { showSortPicker() },
            LinearLayout.LayoutParams(dp(38), dp(38)))
        content.add(searchBox, height = dp(46))

        // Horizontal Pill Filter Chips with colored mini badges (matches Photo 2)
        val filterScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val filters = row().apply { setPadding(0, dp(12), 0, dp(12)) }
        val chipButtons = mutableMapOf<String, Pair<LinearLayout, TextView>>()

        fun styleChips() {
            chipButtons.forEach { (labelName, pair) ->
                val (chip, tv) = pair
                val selected = libraryFilter == labelName
                chip.background = AppTheme.pill(this, active = selected, radiusDp = 20)
                tv.setTextColor(if (selected) AppTheme.pillActiveInk else AppTheme.ink)
                tv.setTypeface(tv.typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
            }
        }

        // "Continue reading" banner for the last opened document (Files tab only)
        if (!recentOnly) {
            val lastFileName = prefs.getString("last_opened_file", null)
            val lastFile = lastFileName?.let { File(directory, it) }
            if (lastFile != null && lastFile.isFile) {
                val lastName = prefs.getString("name_${lastFile.name}", lastFile.name) ?: lastFile.name
                val lastPage = savedPosition(lastFile) + 1
                val lastExt = DocumentParser.extension(lastName)
                val resumeCard = row().apply {
                    background = AppTheme.card(this@MainActivity, 16)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    isClickable = true
                    isFocusable = true
                }
                AppTheme.attachPressEffect(resumeCard)
                resumeCard.addView(DocBadgeView(this, lastExt, sizeDp = 40, withTile = true),
                    LinearLayout.LayoutParams(dp(40), dp(40)))
                val col = column().apply { setPadding(dp(12), 0, dp(8), 0) }
                col.add(label("CONTINUE READING", 10.5f, AppTheme.accentBlue, true))
                col.add(label(lastName, 14.5f, AppTheme.ink, true).apply {
                    setSingleLine(); ellipsize = TextUtils.TruncateAt.END
                })
                col.add(label("Resume · Page $lastPage", 12f, AppTheme.muted))
                resumeCard.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                resumeCard.addView(LineIconView(this, IconKind.CHEVRON, AppTheme.muted, sizeDp = 16, strokeDp = 1.8f),
                    LinearLayout.LayoutParams(dp(16), dp(16)))
                resumeCard.setOnClickListener { open(lastFile) }
                content.addView(resumeCard, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(2)) })
            }
        }

        // Section Header Row + Sort Pill
        val titleRow = row().apply { setPadding(dp(2), dp(4), 0, dp(6)) }
        titleRow.addView(label(if (recentOnly) "Recent documents" else "Your documents", 21f, AppTheme.ink, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        titleRow.addView(pillAction(IconKind.SORT, librarySort.label.substringBefore(" "), primary = false) {
            showSortPicker()
        }, LinearLayout.LayoutParams(-2, dp(34)))
        content.add(titleRow)

        // Status Badge Pill
        val statusBadge = label(scanStatus, 12f, AppTheme.muted).apply {
            background = AppTheme.statusBadge(this@MainActivity)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        scanStatusView = statusBadge
        val badgeWrap = row().apply { setPadding(dp(2), 0, 0, dp(10)) }
        badgeWrap.addView(statusBadge, LinearLayout.LayoutParams(-2, -2))
        content.add(badgeWrap)

        val list = column()
        content.add(list)
        var displayed = 100

        fun refresh() {
            list.removeAllViews()
            val accessible = if (hasStorageAccess()) deviceDocuments else emptyList()
            val combined = cachedCopies + accessible.map {
                LibraryEntry(File(it.path), it.name, it.size, it.modified, true)
            }
            val comparator: Comparator<LibraryEntry> = when (librarySort) {
                LibrarySort.RECENT -> compareByDescending { it.time }
                LibrarySort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                LibrarySort.SIZE -> compareByDescending { it.size }
                LibrarySort.TYPE -> compareBy<LibraryEntry> { DocumentParser.extension(it.name) }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            }
            val baseList = if (recentOnly) {
                combined.sortedByDescending { it.time }.take(50)
            } else {
                combined.sortedWith(compareByDescending<LibraryEntry> { isPinned(it) }.then(comparator))
            }
            val q = search.text.toString()
            val filtered = baseList.filter { f ->
                (q.isBlank() || f.name.contains(q, true)) &&
                    LibraryFilters.matches(libraryFilter, f.name) &&
                    (recentOnly || libraryFolder == "All folders" || folderLabel(f) == libraryFolder)
            }
            if (filtered.isEmpty()) {
                val empty = column().apply {
                    background = AppTheme.card(this@MainActivity, 16)
                    setPadding(dp(20), dp(24), dp(20), dp(24))
                }
                empty.add(label(if (baseList.isEmpty()) "No documents yet" else "No matching documents", 18f, AppTheme.ink, true))
                empty.add(label("Tap Scan to find device documents, or + Open to choose one.\nPrivate, offline, and saved on this device.", 14f, AppTheme.muted))
                list.add(empty, margin = 2)
            }
            filtered.take(displayed).forEach { f ->
                val name = f.name
                val pinned = isPinned(f)
                val ext = DocumentParser.extension(name)
                val card = row().apply {
                    background = AppTheme.card(this@MainActivity, 16)
                    setPadding(dp(12), dp(11), dp(12), dp(11))
                    isClickable = true
                    isFocusable = true
                }
                AppTheme.attachPressEffect(card)
                card.addView(DocBadgeView(this, ext, sizeDp = 46, withTile = true),
                    LinearLayout.LayoutParams(dp(46), dp(46)))
                val info = column().apply { setPadding(dp(12), 0, dp(8), 0) }
                val displayName = if (pinned) "★ $name" else name
                info.add(label(displayName, 15f, AppTheme.ink, true).apply {
                    setSingleLine(); ellipsize = TextUtils.TruncateAt.END
                })
                val where = if (f.device) f.file.parentFile?.name ?: "Shared storage" else "Imported copy"
                val whenStr = formatRelativeDate(f.time)
                info.add(label("${formatSize(f.size)}  ·  $where  ·  $whenStr", 12f, AppTheme.muted).apply {
                    setSingleLine(); ellipsize = TextUtils.TruncateAt.END
                })
                card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(LineIconView(this, IconKind.CHEVRON, AppTheme.muted, sizeDp = 16, strokeDp = 1.8f),
                    LinearLayout.LayoutParams(dp(16), dp(16)))
                card.setOnClickListener { if (f.device) openDeviceFile(f.file) else open(f.file) }
                card.setOnLongClickListener {
                    if (f.device) showDeviceFileMenu(f, ::refresh)
                    else libraryMenu(f, ::refresh)
                    true
                }
                val lp = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) }
                list.addView(card, lp)
            }
            if (filtered.size > displayed) {
                val more = pillAction(null, "Show more (${filtered.size - displayed} remaining)", primary = false) {
                    displayed += 100; refresh()
                }
                list.addView(more, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(0, dp(8), 0, dp(4)) })
            }
            if (AppTheme.isGlass) {
                list.post {
                    if (!isDestroyed && libraryVisible) {
                        glassHeader?.notifyBackdropChanged()
                        glassNavBar?.notifyBackdropChanged()
                    }
                }
            }
        }

        LibraryFilters.labels.forEach { filter ->
            val selected = libraryFilter == filter
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = AppTheme.pill(this@MainActivity, active = selected, radiusDp = 20)
                setPadding(dp(if (filter == "All") 18 else 10), 0, dp(16), 0)
                minimumHeight = dp(36)
                isClickable = true
                isFocusable = true
            }
            if (filter != "All") {
                chip.addView(DocBadgeView(this, filter, sizeDp = 22, withTile = false, compactLabel = true),
                    LinearLayout.LayoutParams(dp(22), dp(22)).apply { setMargins(0, 0, dp(6), 0) })
            }
            val tv = label(filter, 13.5f, if (selected) AppTheme.pillActiveInk else AppTheme.ink, bold = selected).apply {
                setSingleLine()
            }
            chip.addView(tv)
            AppTheme.attachPressEffect(chip)
            chip.setOnClickListener {
                libraryFilter = filter
                displayed = 100
                styleChips()
                refresh()
            }
            chipButtons[filter] = chip to tv
            filters.addView(chip, LinearLayout.LayoutParams(-2, dp(36)).apply { setMargins(0, 0, dp(8), 0) })
        }
        filterScroll.addView(filters)
        filterScroll.post {
            val index = LibraryFilters.labels.indexOf(libraryFilter)
            if (index >= 0) filterScroll.scrollTo((filters.getChildAt(index).left - dp(8)).coerceAtLeast(0), 0)
        }
        content.addView(filterScroll, 1, LinearLayout.LayoutParams(-1, -2))

        // Compact Folder Filter Pills row (shown on Files when 2+ folders exist)
        if (!recentOnly) {
            val accessibleFolders = if (hasStorageAccess()) deviceDocuments else emptyList()
            val folderCounts = linkedMapOf<String, Int>()
            if (cachedCopies.isNotEmpty()) folderCounts["Imported"] = cachedCopies.size
            accessibleFolders.forEach { doc ->
                val parentName = File(doc.path).parentFile?.name?.takeIf { it.isNotBlank() } ?: "Shared storage"
                folderCounts[parentName] = (folderCounts[parentName] ?: 0) + 1
            }
            if (folderCounts.size > 1) {
                val sortedFolders = listOf("All folders") + folderCounts.entries
                    .sortedByDescending { it.value }
                    .take(24)
                    .map { it.key }
                if (libraryFolder !in sortedFolders) libraryFolder = "All folders"
                val folderScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
                val folderRow = row().apply { setPadding(0, 0, 0, dp(10)) }
                val folderButtons = mutableMapOf<String, Triple<LinearLayout, TextView, LineIconView?>>()

                fun folderPillBg(selected: Boolean): GradientDrawable {
                    val accent = AppTheme.accentBlue
                    return GradientDrawable().apply {
                        cornerRadius = AppTheme.dpf(this@MainActivity, 16f)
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
                        val sel = libraryFolder == fname
                        chip.background = folderPillBg(sel)
                        tv.setTextColor(if (sel) AppTheme.accentBlue else AppTheme.muted)
                        tv.setTypeface(Typeface.DEFAULT, if (sel) Typeface.BOLD else Typeface.NORMAL)
                        ic?.setTint(if (sel) AppTheme.accentBlue else AppTheme.muted)
                    }
                }

                sortedFolders.forEach { fname ->
                    val sel = libraryFolder == fname
                    val count = folderCounts[fname]
                    val display = if (count != null && fname != "All folders") "$fname · $count" else fname
                    val chip = LinearLayout(this).apply {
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
                            this, IconKind.FOLDER,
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
                        libraryFolder = fname
                        displayed = 100
                        styleFolderChips()
                        refresh()
                    }
                    folderButtons[fname] = Triple(chip, tv, ic)
                    folderRow.addView(chip, LinearLayout.LayoutParams(-2, dp(31)).apply { setMargins(0, 0, dp(7), 0) })
                }
                folderScroll.addView(folderRow)
                folderScroll.post {
                    val idx = sortedFolders.indexOf(libraryFolder)
                    if (idx >= 0) folderScroll.scrollTo((folderRow.getChildAt(idx).left - dp(8)).coerceAtLeast(0), 0)
                }
                content.addView(folderScroll, 2, LinearLayout.LayoutParams(-1, -2))
            } else {
                libraryFolder = "All folders"
            }
        }

        search.addTextChangedListener(watcher {
            librarySearch = search.text.toString()
            displayed = 100
            searchRunnable?.let { uiHandler.removeCallbacks(it) }
            val task = Runnable { if (!isDestroyed && libraryVisible) refresh() }
            searchRunnable = task
            uiHandler.postDelayed(task, 150L)
        })
        refresh()
    }

    private fun showSortPicker() {
        val items = LibrarySort.values().map { sort ->
            SettingsSheet.Item.Action(
                icon = IconKind.SORT,
                title = sort.label,
                checked = (sort == librarySort)
            ) {
                AppTheme.hapticTick(root)
                librarySort = sort
                prefs.edit().putInt("library_sort", sort.ordinal).apply()
                if (libraryVisible) showLibrary()
            }
        }
        SettingsSheet.showSheet(
            this, "Sort documents", "Pinned files always stay at the top",
            listOf(SettingsSheet.Group("Order by", items)),
            blurTarget = root
        )
    }

    private fun buildBottomNav(): View {
        val navItems = listOf(
            LiquidNavBar.NavItem(IconKind.FOLDER, "Files"),
            LiquidNavBar.NavItem(IconKind.CLOCK, "Recent"),
            LiquidNavBar.NavItem(IconKind.SETTINGS, "Settings")
        )
        val currentIdx = when (activeTab) {
            HomeTab.FILES -> 0
            HomeTab.RECENT -> 1
            HomeTab.SETTINGS -> 2
        }
        return LiquidNavBar(this, navItems, currentIdx) { index ->
            when (index) {
                0 -> swapLibraryTab(HomeTab.FILES)
                1 -> swapLibraryTab(HomeTab.RECENT)
                2 -> swapLibraryTab(HomeTab.SETTINGS)
            }
        }
    }

    private fun hasStorageAccess(): Boolean = if (Build.VERSION.SDK_INT >= 30)
        Environment.isExternalStorageManager()
    else checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun explainStorage() {
        prefs.edit().putBoolean("storage_explained", true).apply()
        AlertDialog.Builder(this).setTitle("Find documents on your device")
            .setMessage("Allow storage access to scan shared storage and readable mounted volumes for PDF, Office, and text documents.\n\nAndroid 11+ calls this “all files access.” FolioDock uses it to list and read documents, not delete or modify originals. Other apps’ protected folders cannot be scanned. Scans and the file index stay on this device.\n\nYou can decline and still use Open for individual files.")
            .setPositiveButton("Allow storage") { _, _ -> requestStorage() }
            .setNegativeButton("Not now", null).show()
    }

    private fun requestStorage() {
        if (hasStorageAccess()) { scanDevice(); return }
        if (Build.VERSION.SDK_INT >= 30) {
            prefs.edit().putBoolean("storage_pending", true).apply()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } catch (_: android.content.ActivityNotFoundException) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                catch (_: android.content.ActivityNotFoundException) {
                    prefs.edit().putBoolean("storage_pending", false).apply()
                    error("Storage settings unavailable", "Use Open to choose documents through Android's file picker.")
                }
            }
        } else requestPermissions(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 201)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 201) {
            if (hasStorageAccess()) scanDevice()
            else toast("Storage access denied. You can still use Open.")
        }
    }

    private fun storageRoots(): List<File> {
        val roots = mutableListOf(Environment.getExternalStorageDirectory())
        if (Build.VERSION.SDK_INT >= 30) {
            getSystemService(StorageManager::class.java).storageVolumes.mapNotNullTo(roots) { it.directory }
        } else getExternalFilesDirs(null).filterNotNull().forEach { directory ->
            var cursor: File? = directory
            while (cursor != null && cursor.name != "Android") cursor = cursor.parentFile
            cursor?.parentFile?.let { roots.add(it) }
        }
        return roots.distinctBy { it.absolutePath }
    }

    private fun scanDevice() {
        if (scanRunning || !hasStorageAccess()) return
        val roots = storageRoots()
        scanRunning = true
        cancelScan.set(false)
        scanStatus = "Scanning accessible storage…"
        if (libraryVisible) showLibrary()
        worker.execute {
            try {
                val result = StorageScanner.scan(roots, { cancelScan.get() || isDestroyed }) { inspected, foundCount ->
                    val status = "Scanning… $foundCount documents · $inspected files checked"
                    runOnUiThread {
                        if (!isDestroyed && scanRunning) {
                            scanStatus = status
                            if (libraryVisible) scanStatusView?.text = status
                        }
                    }
                }
                if (!result.cancelled) DeviceIndex.write(indexFile, result.documents)
                runOnUiThread {
                    if (!isDestroyed) {
                        scanRunning = false
                        if (!result.cancelled) deviceDocuments = result.documents
                        scanStatus = if (result.cancelled) "Scan stopped · Previous index retained" else
                            "${result.documents.size} documents · ${result.inspected} files checked" +
                            (if (result.skippedDirectories > 0) " · ${result.skippedDirectories} skipped" else "") +
                            (if (result.limitReached) " · 50k limit" else "")
                        if (libraryVisible) showLibrary()
                    }
                }
            } catch (failure: Exception) {
                runOnUiThread {
                    if (!isDestroyed) {
                        scanRunning = false
                        scanStatus = "Scan failed · Tap Scan to retry"
                        if (libraryVisible) showLibrary()
                        error("Device scan", failure.message ?: "Could not read storage.")
                    }
                }
            }
        }
    }

    private fun libraryOptions() {
        val groups = listOf(
            SettingsSheet.Group("Appearance", listOf(
                SettingsSheet.Item.Action(IconKind.PALETTE, "App theme", value = AppTheme.mode.label) {
                    showThemePicker()
                },
                SettingsSheet.Item.Action(
                    IconKind.DROPLET, "Accent color", value = AppTheme.accent.label,
                    swatchColor = AppTheme.accentBlue
                ) {
                    showAccentPicker()
                },
                SettingsSheet.Item.Action(IconKind.SETTINGS, "All settings") {
                    activeTab = HomeTab.SETTINGS
                    showLibrary()
                }
            )),
            SettingsSheet.Group("Library & Storage", listOf(
                SettingsSheet.Item.Action(IconKind.SCAN, if (scanRunning) "Stop scan" else "Scan device storage") {
                    if (scanRunning) { cancelScan.set(true); toast("Stopping scan…") }
                    else if (hasStorageAccess()) scanDevice() else explainStorage()
                },
                SettingsSheet.Item.Action(IconKind.CACHE, "Clear preview cache", value = formatSize(previewCacheBytes())) {
                    clearPreviewCache()
                },
                SettingsSheet.Item.Action(IconKind.TRASH, "Clear device index") {
                    if (scanRunning) { toast("Stop the scan before clearing the index."); return@Action }
                    indexFile.delete(); deviceDocuments = emptyList(); scanStatus = "Device index cleared · Originals unchanged"
                    showLibrary()
                }
            )),
            SettingsSheet.Group("Info", listOf(
                SettingsSheet.Item.Action(IconKind.INFO, "About FolioDock", value = "v${appVersionName()}") { about() },
                SettingsSheet.Item.Action(IconKind.UPDATE, "Check for updates", value = "Releases") { openUpdatePage() },
                SettingsSheet.Item.Action(IconKind.LICENSE, "Open-source licenses") { showLicenses() }
            ))
        )
        SettingsSheet.showSheet(this, "FolioDock", "v${appVersionName()} · Offline Reader", groups, blurTarget = root)
    }

    private fun showDeviceFileMenu(entry: LibraryEntry, onChanged: () -> Unit) {
        val groups = listOf(
            SettingsSheet.Group("Document", listOf(
                SettingsSheet.Item.Action(IconKind.EXTERNAL, "Open") { openDeviceFile(entry.file) },
                SettingsSheet.Item.Action(IconKind.STAR, if (isPinned(entry)) "Unpin" else "Pin to top") {
                    togglePinned(entry); onChanged()
                },
                SettingsSheet.Item.Action(IconKind.INFO, "File path") {
                    error(entry.name, entry.file.path)
                }
            ))
        )
        SettingsSheet.showSheet(this, entry.name, "${formatSize(entry.size)} · Device file", groups, blurTarget = root)
    }

    private fun openDeviceFile(source: File) {
        if (!hasStorageAccess()) { explainStorage(); return }
        cancelScan.set(true)
        token++
        val expected = token
        newScreen()
        root.add(label("Opening your document…", 22f, AppTheme.ink, true).apply { setPadding(dp(24), dp(40), dp(24), dp(20)) })
        root.add(ProgressBar(this))
        worker.execute {
            var partial: File? = null
            try {
                require(source.isFile && source.canRead()) { "This file is no longer available. Scan again to refresh the index." }
                require(source.length() <= DocumentParser.MAX_FILE) { "Files larger than 80 MB cannot be opened." }
                val key = java.security.MessageDigest.getInstance("SHA-256").digest(source.absolutePath.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                val ext = DocumentParser.extension(source.name).filter { it.isLetterOrDigit() }.take(10)
                val destination = File(directory, "scan-$key.$ext")
                partial = File(directory, "${UUID.randomUUID()}.part")
                source.inputStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= DocumentParser.MAX_FILE) { "Files larger than 80 MB cannot be opened." }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(partial.renameTo(destination)) { "Could not prepare the private preview copy." }
                prefs.edit().putString("name_${destination.name}", source.name).apply()
                trimPreviewCache()
                runOnUiThread { if (!isDestroyed && expected == token) open(destination) }
            } catch (failure: Exception) {
                partial?.delete()
                runOnUiThread {
                    if (!isDestroyed && expected == token) { showLibrary(); error("Could not open device file", failure.message ?: "Try scanning again.") }
                }
            }
        }
    }

    private fun pick() {
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }, 100)
    }

    @Deprecated("Uses platform activity result for zero runtime dependencies")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && resultCode == RESULT_OK) data?.data?.let { importDocument(it) }
    }

    private fun importDocument(uri: Uri) {
        if (uri.scheme != "content") { toast("Choose a document through Android’s document picker."); return }
        token++
        val expected = token
        newScreen()
        root.add(label("Opening your document…", 22f, AppTheme.ink, true).apply { setPadding(dp(24), dp(40), dp(24), dp(20)) })
        root.add(ProgressBar(this))
        worker.execute {
            var partial: File? = null
            try {
                var name = "Document"
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (n >= 0 && !c.isNull(n)) name = c.getString(n).take(180)
                        val s = c.getColumnIndex(OpenableColumns.SIZE)
                        require(s < 0 || c.isNull(s) || c.getLong(s) <= DocumentParser.MAX_FILE) { "Files larger than 80 MB are not supported." }
                    }
                }
                var ext = DocumentParser.extension(name)
                if (ext.isEmpty()) {
                    ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(uri)) ?: ""
                    if (ext.isNotEmpty()) name += ".$ext"
                }
                val safeExt = ext.filter { it.isLetterOrDigit() }.take(10)
                val file = File(directory, "${UUID.randomUUID()}${if (safeExt.isEmpty()) "" else ".$safeExt"}")
                partial = File(directory, "${file.name}.part")
                contentResolver.openInputStream(uri)?.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= DocumentParser.MAX_FILE) { "Files larger than 80 MB are not supported." }
                            output.write(buffer, 0, n)
                        }
                    }
                } ?: error("The selected document could not be read.")
                require(partial.renameTo(file)) { "Could not save the document." }
                prefs.edit().putString("name_${file.name}", name).putLong("time_${file.name}", System.currentTimeMillis()).apply()
                val copies = loadImportedCopies()
                runOnUiThread {
                    if (!isDestroyed) cachedCopies = copies
                    if (!isDestroyed && expected == token) open(file)
                }
            } catch (e: Exception) {
                partial?.delete()
                runOnUiThread { if (!isDestroyed && expected == token) { showLibrary(); error("Could not import document", e.message ?: "Please try another file.") } }
            }
        }
    }

    private fun open(
        file: File,
        textOnly: Boolean = false,
        searchAfter: Boolean = false,
        restoreSection: Int? = null,
        restoreRow: Int? = null,
        restoreQuery: String = ""
    ) {
        token++
        val expected = token
        currentFile = file
        currentTextOnly = textOnly
        chromeVisible = true
        currentName = prefs.getString("name_${file.name}", file.name) ?: file.name
        val originalName = currentName
        prefs.edit()
            .putLong("time_${file.name}", System.currentTimeMillis())
            .putString("last_opened_file", file.name)
            .apply()
        updateAppShortcuts()
        val initialPage = savedPosition(file)
        sectionIndex = restoreSection ?: 0
        rowStart = restoreRow ?: 0
        query = restoreQuery
        searchKey = ""
        matches = emptyList()
        searchResult = -1
        document = null
        newScreen()
        readerHeader()
        if (DocumentParser.extension(currentName) == "pdf") {
            pdf = PdfReaderView(
                this, file,
                initialPage = initialPage,
                onPageChanged = { page -> savePosition(file, page) },
                onToggleChrome = { toggleChrome() },
                bookmarkedPages = { bookmarksFor(file).toSet() },
                blurTarget = root,
                documentTitle = currentName
            ) { message -> error("PDF preview", message) }
            pdf?.setNightMode(nightPages)
            root.addView(pdf, LinearLayout.LayoutParams(-1, 0, 1f))
            return
        }
        if (!textOnly && OfficeFormats.supports(currentName)) {
            office = OfficeReaderView(
                this, file,
                initialPage = initialPage,
                onPageChanged = { page -> savePosition(file, page) },
                onToggleChrome = { toggleChrome() },
                bookmarkedPages = { bookmarksFor(file).toSet() },
                blurTarget = root,
                documentTitle = currentName
            ) { message ->
                if (expected == token && !isFinishing && !isDestroyed) {
                    val dialog = AlertDialog.Builder(this).setTitle("Layout preview unavailable")
                        .setMessage("$message\n\nThe original document has not been changed.")
                        .setNegativeButton("Close", null)
                        .setNeutralButton("Open externally") { _, _ -> external(file) }
                    if (DocumentParser.extension(originalName) in DocumentParser.supported)
                        dialog.setPositiveButton("Text preview") { _, _ -> open(file, textOnly = true) }
                    dialog.show()
                }
            }
            office?.setNightMode(nightPages)
            root.addView(office, LinearLayout.LayoutParams(-1, 0, 1f))
            return
        }
        if (DocumentParser.extension(currentName) !in DocumentParser.supported) {
            root.add(label("This format needs a dedicated app.", 23f, AppTheme.ink, true).apply { setPadding(dp(24), dp(34), dp(24), dp(16)) })
            root.add(label("This file has no text preview, or requires an unsupported importer. Encrypted or damaged documents may need another app. Your original file is unchanged.", 16f, AppTheme.muted).apply { setPadding(dp(24), 0, dp(24), dp(24)) })
            root.add(pillAction(IconKind.EXTERNAL, "Open externally", primary = true) { external(file) }, height = dp(48), margin = 20)
            return
        }
        val loading = ProgressBar(this)
        root.add(loading)
        worker.execute {
            try {
                val parsed = DocumentParser.parse(file, originalName)
                runOnUiThread {
                    if (!isDestroyed && expected == token) {
                        root.removeView(loading); document = parsed; createReader()
                        if (searchAfter) showFindDialog()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isDestroyed && expected == token) {
                        root.removeView(loading)
                        root.add(label("Preview unavailable", 23f, AppTheme.ink, true).apply { setPadding(dp(24), dp(32), dp(24), dp(8)) })
                        root.add(label(e.message ?: "This file may be encrypted, damaged, or unsupported.", 16f, AppTheme.muted).apply { setPadding(dp(24), dp(8), dp(24), dp(20)) })
                        root.add(pillAction(IconKind.EXTERNAL, "Open externally", primary = true) { external(file) }, height = dp(48), margin = 20)
                    }
                }
            }
        }
    }

    private fun readerHeader() {
        val header = row().apply {
            setBackgroundColor(AppTheme.headerBg)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        readerHeaderView = header
        header.addView(iconButton(IconKind.BACK, "Back to library", sizeDp = 22) { showLibrary() },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(label(currentName, 15.5f, AppTheme.ink, true).apply {
            setSingleLine(); ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(dp(4), 0, dp(4), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(iconButton(IconKind.SEARCH, "Find in document", sizeDp = 20) { showFindDialog() },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(iconButton(IconKind.MORE, "Reader options", sizeDp = 20) { readerMenu() },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        root.add(header, height = dp(56))
    }

    /** Photo 1 grouped-card Reader 3-dot sheet. */
    private fun readerMenu() {
        val file = currentFile ?: return
        val displayItems = mutableListOf<SettingsSheet.Item>()
        if (office != null || pdf != null) {
            displayItems += SettingsSheet.Item.Toggle(
                IconKind.MOON, "Night page colors", initial = nightPages
            ) { checked ->
                nightPages = checked
                prefs.edit().putBoolean("night_pages", checked).apply()
                office?.setNightMode(checked)
                pdf?.setNightMode(checked)
            }
        }
        if (office != null) {
            displayItems += SettingsSheet.Item.Action(IconKind.FIT_WIDTH, "Fit page width") { office?.fitWidth() }
        } else if (pdf != null) {
            displayItems += SettingsSheet.Item.Action(IconKind.FIT_WIDTH, "Reset zoom") { pdf?.resetZoom() }
        }
        displayItems += SettingsSheet.Item.Toggle(
            IconKind.BULB, "Keep screen on", initial = keepScreenOn
        ) { checked ->
            keepScreenOn = checked
            prefs.edit().putBoolean("keep_screen_on", checked).apply()
            applyKeepScreenOn()
        }
        if (office != null) {
            displayItems += SettingsSheet.Item.Action(IconKind.ZOOM_IN, "Zoom in") { office?.zoomIn() }
            displayItems += SettingsSheet.Item.Action(IconKind.ZOOM_OUT, "Zoom out") { office?.zoomOut() }
        }
        if (DocumentParser.extension(currentName) == "md" && document != null) {
            displayItems += SettingsSheet.Item.Toggle(
                IconKind.MARKDOWN, "Render Markdown", initial = renderMarkdown
            ) { checked ->
                renderMarkdown = checked
                prefs.edit().putBoolean("render_markdown", checked).apply()
                renderSection()
            }
        }
        if (document != null) {
            displayItems += SettingsSheet.Item.Action(IconKind.PALETTE, "Text size", value = "${textSizeSp.toInt()} pt") {
                val sizes = arrayOf("Small · 14", "Default · 17", "Large · 20", "Extra large · 24")
                val values = floatArrayOf(14f, 17f, 20f, 24f)
                AlertDialog.Builder(this).setTitle("Text size").setSingleChoiceItems(sizes, values.indexOfFirst { it == textSizeSp }) { dialog, index ->
                    textSizeSp = values[index]; renderSection(); dialog.dismiss()
                }.setNegativeButton("Close", null).show()
            }
        }

        val navItems = mutableListOf<SettingsSheet.Item>()
        val activePageIdx = when {
            office != null -> (office?.currentPage ?: 1) - 1
            pdf != null -> pdf?.currentPageIndex ?: 0
            else -> sectionIndex
        }
        val bms = bookmarksFor(file)
        val isBookmarked = activePageIdx in bms
        if (office != null || pdf != null || (document?.sections?.size ?: 0) > 1) {
            navItems += SettingsSheet.Item.Action(
                IconKind.BOOKMARK,
                if (isBookmarked) "Remove bookmark" else "Bookmark this page",
                value = "Page ${activePageIdx + 1}"
            ) {
                val added = toggleBookmark(file, activePageIdx)
                toast(if (added) "Bookmarked page ${activePageIdx + 1}." else "Removed bookmark.")
            }
            if (bms.isNotEmpty()) {
                navItems += SettingsSheet.Item.Action(
                    IconKind.BOOKMARK, "Bookmarks", value = "${bms.size}"
                ) {
                    val bmItems = bms.map { target ->
                        SettingsSheet.Item.Action(IconKind.BOOKMARK, "Page ${target + 1}") {
                            AppTheme.hapticTick(root)
                            when {
                                pdf != null -> pdf?.goToPage(target)
                                office != null -> office?.goToPage(target)
                                else -> { sectionIndex = target; rowStart = 0; renderSection() }
                            }
                        }
                    }
                    SettingsSheet.showSheet(
                        this, "Bookmarks", currentName,
                        listOf(SettingsSheet.Group("Saved pages", bmItems)),
                        blurTarget = root
                    )
                }
            }
        }
        if (office != null) {
            val cur = office?.currentPage ?: 1
            val tot = office?.pageCount ?: 1
            val ext = DocumentParser.extension(currentName)
            val isSheet = ext in setOf("xls", "xlsx", "xlsm", "xlt", "xltx", "xltm", "xlsb", "ods", "ots", "fods")
            if (!isSheet && tot > 1) {
                navItems += SettingsSheet.Item.Action(IconKind.GRID, "Thumbnail grid", value = "$tot") {
                    office?.showThumbnailGrid()
                }
            }
            navItems += SettingsSheet.Item.Action(IconKind.GO_TO, "Go to page / slide / sheet", value = "Page $cur") {
                office?.showPageChooser()
            }
            navItems += SettingsSheet.Item.Action(IconKind.PREV, "Previous page / part") { office?.previousPage() }
            navItems += SettingsSheet.Item.Action(IconKind.NEXT, "Next page / part") { office?.nextPage() }
        } else if (pdf != null) {
            val cur = (pdf?.currentPageIndex ?: 0) + 1
            val tot = pdf?.pageCount ?: 1
            if (tot > 1) {
                navItems += SettingsSheet.Item.Action(IconKind.GRID, "Page thumbnails", value = "$tot") {
                    pdf?.showThumbnailGrid()
                }
            }
            navItems += SettingsSheet.Item.Action(IconKind.GO_TO, "Go to page", value = "$cur / $tot") {
                pdf?.showPageChooser()
            }
            navItems += SettingsSheet.Item.Action(IconKind.PREV, "Previous page") { pdf?.previousPage() }
            navItems += SettingsSheet.Item.Action(IconKind.NEXT, "Next page") { pdf?.nextPage() }
        } else {
            val sections = document?.sections.orEmpty()
            if (sections.size > 1) {
                navItems += SettingsSheet.Item.Action(IconKind.GO_TO, "Go to section", value = "${sectionIndex + 1} / ${sections.size}") {
                    AlertDialog.Builder(this).setTitle("Go to section")
                        .setItems(sections.map { it.title }.toTypedArray()) { _, index ->
                            sectionIndex = index; rowStart = 0; renderSection()
                        }.show()
                }
                if (sectionIndex > 0) navItems += SettingsSheet.Item.Action(IconKind.PREV, "Previous section") {
                    sectionIndex--; rowStart = 0; renderSection()
                }
                if (sectionIndex < sections.lastIndex) navItems += SettingsSheet.Item.Action(IconKind.NEXT, "Next section") {
                    sectionIndex++; rowStart = 0; renderSection()
                }
            }
        }

        val toolItems = mutableListOf<SettingsSheet.Item>()
        if (office != null && DocumentParser.extension(currentName) in DocumentParser.supported) {
            toolItems += SettingsSheet.Item.Action(IconKind.TEXT_PREVIEW, "Text preview / search") {
                open(file, textOnly = true)
            }
        } else if (document != null && OfficeFormats.supports(currentName)) {
            toolItems += SettingsSheet.Item.Action(IconKind.FIT_WIDTH, "Full layout") { open(file) }
        }
        toolItems += SettingsSheet.Item.Action(IconKind.INFO, "Document info") {
            val modified = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(file.lastModified()))
            val pagesText = when {
                pdf != null -> "\nPages: ${pdf?.pageCount ?: 0}"
                office != null -> "\nPages / parts: ${office?.pageCount ?: 0}"
                document != null -> "\nSections: ${document?.sections?.size ?: 0}"
                else -> ""
            }
            error("Document info", "Name: $currentName\nSize: ${formatSize(file.length())}\nModified: $modified$pagesText\nFormat: ${DocumentParser.extension(currentName).uppercase()}")
        }
        toolItems += SettingsSheet.Item.Action(IconKind.DETAILS, "Preview details") {
            error("Preview details", when {
                office != null -> "Full layout is rendered offline by LibreOffice 26.2.6.3, including page geometry, styles, images, tables, and slide/sheet layouts. Pinch to zoom, drag to pan, and swipe between pages/slides. Read-only; macros are disabled."
                document != null -> document!!.notice
                else -> "PDF pages are rendered lazily with pinch-to-zoom (up to 5×), double-tap zoom, and page navigation. PDF text search and selection are not available in this viewer."
            })
        }

        val actionItems = mutableListOf<SettingsSheet.Item>()
        if (pdf != null) {
            actionItems += SettingsSheet.Item.Action(IconKind.IMAGE_EXPORT, "Share page as PNG") {
                pdf?.exportCurrentPageBitmap { bmp -> shareBitmapAsPng(bmp, "$currentName-page.png") }
            }
            actionItems += SettingsSheet.Item.Action(IconKind.PRINT, "Print PDF") { printPdf(file, currentName) }
        } else if (office != null) {
            actionItems += SettingsSheet.Item.Action(IconKind.IMAGE_EXPORT, "Share view as PNG") {
                shareBitmapAsPng(office?.captureSnapshot(), "$currentName-view.png")
            }
        }
        actionItems += SettingsSheet.Item.Action(IconKind.SHARE, "Share original") { share(file) }
        actionItems += SettingsSheet.Item.Action(IconKind.EXTERNAL, "Open externally") { external(file) }

        val subtitle = when {
            pdf != null -> "Page ${(pdf?.currentPageIndex ?: 0) + 1} of ${pdf?.pageCount ?: 1} · ${formatSize(file.length())}"
            office != null -> "${office?.status ?: ""} · ${formatSize(file.length())}"
            else -> formatSize(file.length())
        }
        SettingsSheet.showSheet(
            this, currentName, subtitle,
            listOf(
                SettingsSheet.Group("View & Display", displayItems),
                SettingsSheet.Group("Navigation", navItems),
                SettingsSheet.Group("Tools & Search", toolItems),
                SettingsSheet.Group("Actions", actionItems)
            ),
            blurTarget = root
        )
    }

    private fun showFindDialog() {
        if (office != null) {
            val file = currentFile ?: return
            if (DocumentParser.extension(currentName) in DocumentParser.supported) {
                open(file, textOnly = true, searchAfter = true)
            } else toast("Text search is unavailable for this format. You can use page navigation or open it externally.")
            return
        }
        if (document == null) {
            toast(if (pdf != null) "PDF text search is not available in this viewer." else "Wait for the document to open.")
            return
        }
        val panel = column().apply { setPadding(dp(20), dp(8), dp(20), dp(8)) }
        val input = EditText(this).apply {
            hint = "Find text"; setSingleLine(); setText(query); textSize = 16f
            setTextColor(AppTheme.ink); setHintTextColor(AppTheme.muted); contentDescription = "Find text in document"
        }
        panel.add(input, height = dp(48))
        resultLabel = label("", 12f, AppTheme.muted)
        panel.add(resultLabel)
        val dialog = AlertDialog.Builder(this).setTitle("Find in document").setView(panel)
            .setNegativeButton("Close", null).setNeutralButton("Clear", null).setPositiveButton("Find next", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { performSearch(input.text.toString()) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { input.setText(""); performSearch("") }
        }
        input.setOnEditorActionListener { _, _, _ -> performSearch(input.text.toString()); true }
        dialog.show()
    }

    private fun createReader() {
        if (document == null) return
        resultLabel = label("", 12f, AppTheme.muted)
        body = column()
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        renderSection()
    }

    private fun renderSection() {
        if (!::body.isInitialized) return
        body.removeAllViews()
        val sections = document?.sections.orEmpty()
        if (sections.isEmpty()) { body.add(label("No readable content was found.", 17f).apply { setPadding(dp(24), dp(24), dp(24), dp(24)) }); return }
        sectionIndex = sectionIndex.coerceIn(0, sections.lastIndex)
        val section = sections[sectionIndex]
        val scroll = ScrollView(this)
        body.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        if (section.rows.isNotEmpty()) {
            val horizontal = HorizontalScrollView(this)
            val table = column().apply { setPadding(dp(12), dp(8), dp(12), dp(24)) }
            horizontal.addView(table)
            scroll.addView(horizontal)
            val cols = section.rows.maxOfOrNull { it.size } ?: 0
            val heading = row()
            for (col in -1 until cols) heading.add(cell(if (col < 0) "#" else columnLabel(col), true), dp(if (col < 0) 48 else 150), dp(42))
            table.add(heading)
            for (r in rowStart until min(rowStart + 40, section.rows.size)) {
                val line = row()
                line.add(cell("${r + 1}", true), dp(48))
                for (c in 0 until cols) line.add(cell(section.rows[r].getOrNull(c) ?: "", r % 2 == 1), dp(150))
                table.add(line)
            }
            val pages = row().apply { setPadding(dp(8), 0, dp(8), 0) }
            pages.addView(iconButton(IconKind.BACK, "Earlier rows", sizeDp = 20) {
                rowStart = (rowStart - 40).coerceAtLeast(0); renderSection()
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            pages.addView(label("${rowStart + 1}–${min(rowStart + 40, section.rows.size)} / ${section.rows.size}", 12f, AppTheme.muted).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, -2, 1f))
            pages.addView(iconButton(IconKind.CHEVRON, "More rows", sizeDp = 20) {
                if (rowStart + 40 < section.rows.size) { rowStart += 40; renderSection() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            if (section.rows.size > 40) body.add(pages, height = dp(48))
        } else {
            val useMarkdown = DocumentParser.extension(currentName) == "md" && renderMarkdown && query.isBlank()
            val text = label("", textSizeSp).apply {
                text = if (useMarkdown) MarkdownFormatter.format(section.text.ifBlank { "No readable text in this section." })
                    else highlighted(section.text.ifBlank { "No readable text in this section." })
                setTextIsSelectable(true)
                setPadding(dp(18), dp(16), dp(18), dp(28))
                setLineSpacing(dp(4).toFloat(), 1.08f)
                setBackgroundColor(Color.TRANSPARENT)
            }
            scroll.addView(text)
        }
    }

    private fun cell(value: String, shaded: Boolean) = label("", 14f).apply {
        text = highlighted(value.take(10_000))
        setTextIsSelectable(true)
        setPadding(dp(10), dp(12), dp(10), dp(12))
        background = GradientDrawable().apply {
            setColor(if (shaded) AppTheme.cardFill else Color.TRANSPARENT)
            setStroke(dp(1), AppTheme.divider)
        }
        minHeight = dp(46)
    }

    private fun columnLabel(index: Int): String {
        var n = index + 1; var s = ""
        while (n > 0) { n--; s = ('A' + n % 26) + s; n /= 26 }
        return s
    }

    private fun highlighted(text: String): CharSequence {
        if (query.isBlank()) return text
        return SpannableString(text).apply {
            var from = 0
            var count = 0
            while (from < text.length && count++ < 2000) {
                val found = text.indexOf(query, from, true)
                if (found < 0) break
                setSpan(BackgroundColorSpan(Color.rgb(91, 67, 12)), found, found + query.length, 0)
                from = found + query.length
            }
        }
    }

    private fun performSearch(value: String) {
        query = value.trim().take(200)
        if (query.isBlank()) { matches = emptyList(); searchResult = -1; searchKey = ""; resultLabel.text = ""; renderSection(); return }
        if (query != searchKey) {
            searchKey = query
            val results = mutableListOf<Match>()
            document?.sections?.forEachIndexed { index, section ->
                if (section.rows.isNotEmpty()) section.rows.forEachIndexed { r, cells -> if (cells.any { it.contains(query, true) }) results.add(Match(index, r)) }
                else if (section.text.contains(query, true)) results.add(Match(index))
            }
            matches = results
            searchResult = -1
        }
        if (matches.isEmpty()) { resultLabel.text = "No matches for “$query”"; renderSection(); return }
        searchResult = (searchResult + 1) % matches.size
        val match = matches[searchResult]
        sectionIndex = match.section
        rowStart = match.row / 40 * 40
        resultLabel.text = "Matching section / row ${searchResult + 1} of ${matches.size} · tap Find for next"
        renderSection()
    }

    private fun watcher(action: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { action() }
        override fun afterTextChanged(s: Editable?) {}
    }

    private fun sharingUri(file: File) = Uri.Builder().scheme("content").authority("$packageName.documents").appendPath(file.name).build()
    private fun share(file: File) {
        val uri = sharingUri(file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = contentResolver.getType(uri)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Document", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivity(Intent.createChooser(send, "Share original document")) } catch (_: Exception) { toast("No sharing app is available.") }
    }

    private fun external(file: File) {
        val uri = sharingUri(file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri))
            clipData = ClipData.newRawUri("Document", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val options = packageManager.queryIntentActivities(intent, 0).filter { it.activityInfo.packageName != packageName }
        if (options.isEmpty()) { toast("Install an app that supports this file format to open it externally."); return }
        AlertDialog.Builder(this).setTitle("Open original with")
            .setItems(options.map { it.loadLabel(packageManager).toString() }.toTypedArray()) { _, index ->
                val selected = options[index].activityInfo
                try { startActivity(Intent(intent).setClassName(selected.packageName, selected.name)) }
                catch (_: Exception) { toast("That app could not open the document.") }
            }.show()
    }

    private fun printPdf(file: File, jobName: String) {
        val manager = getSystemService(PrintManager::class.java) ?: return toast("Printing is unavailable on this device.")
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?,
                cancellationSignal: android.os.CancellationSignal?,
                callback: LayoutResultCallback, extras: Bundle?
            ) {
                if (cancellationSignal?.isCanceled == true) { callback.onLayoutCancelled(); return }
                val info = PrintDocumentInfo.Builder(jobName)
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(pdf?.pageCount?.takeIf { it > 0 } ?: PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                    .build()
                callback.onLayoutFinished(info, true)
            }
            override fun onWrite(
                pages: Array<out PageRange>?, destination: ParcelFileDescriptor,
                cancellationSignal: android.os.CancellationSignal?,
                callback: WriteResultCallback
            ) {
                try {
                    FileInputStream(file).use { input ->
                        FileOutputStream(destination.fileDescriptor).use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (cancellationSignal?.isCanceled == true) callback.onWriteCancelled()
                    else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message ?: "Could not print PDF.")
                }
            }
        }
        try { manager.print(jobName, adapter, null) } catch (_: Exception) { toast("Could not start print job.") }
    }

    private fun libraryMenu(entry: LibraryEntry, onChanged: () -> Unit) {
        val file = entry.file
        val groups = listOf(
            SettingsSheet.Group("Document", listOf(
                SettingsSheet.Item.Action(IconKind.EXTERNAL, "Open") { open(file) },
                SettingsSheet.Item.Action(IconKind.STAR, if (isPinned(entry)) "Unpin" else "Pin to top") {
                    togglePinned(entry); onChanged()
                },
                SettingsSheet.Item.Action(IconKind.SHARE, "Share original") { share(file) }
            )),
            SettingsSheet.Group("Manage", listOf(
                SettingsSheet.Item.Action(IconKind.TRASH, "Remove local copy", subtitle = "Original file is not changed") {
                    AlertDialog.Builder(this).setTitle("Remove local copy?")
                        .setMessage("Only FolioDock’s copy is removed. The source document is not changed.")
                        .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ ->
                            if (file.delete()) {
                                prefs.edit().remove("name_${file.name}").remove("time_${file.name}").remove("pos_${file.name}").remove(entry.pinKey).apply()
                                refreshCopiesAsync { onChanged() }
                            } else toast("Could not remove this copy.")
                        }.show()
                }
            ))
        )
        SettingsSheet.showSheet(this, entry.name, "${formatSize(entry.size)} · Imported copy", groups, blurTarget = root)
    }

    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "4.4"
    } catch (_: Exception) { "4.4" }

    private fun about() {
        SettingsSheet.showMessageSheet(
            this,
            title = "FolioDock · ${appVersionName()}",
            subtitle = "Offline Document Reader",
            message = "An offline document reader with Default and iOS-inspired Liquid Glass themes plus customizable accent colors.\n\nOffice layout: LibreOffice 26.2.6.3 renders DOC / DOCX, XLS / XLSX, PPT / PPTX, OpenDocument, RTF, and related formats, with slide/page thumbnail grids. Read-only; macros are disabled.\n\nPDF: native multi-page rendering with pinch-to-zoom, double-tap zoom, thumbnail grid, bookmarks, PNG export, and printing.\n\nLibrary: folder filter pills, format chips, sorting, pinning, live scan progress, and home screen app shortcuts.\n\nNo network permission, tracking, ads, or cloud upload. Android backups are disabled. Originals remain unchanged.\n\nLimits: 80 MB import. 64-bit ARM and x86_64 Android 8.0+.",
            primaryLabel = "Licenses",
            onPrimary = { showLicenses() },
            blurTarget = root
        )
    }

    private fun showLicenses() {
        val choices = arrayOf("Notices and corresponding source", "Mozilla Public License 2.0", "GNU Lesser GPL", "GNU GPL", "Component licenses")
        val files = arrayOf("NOTICE.txt", "LibreOffice-COPYING.MPL", "LibreOffice-COPYING.LGPL", "LibreOffice-COPYING", "LibreOffice-components.xml")
        AlertDialog.Builder(this).setTitle("Open-source licenses").setItems(choices) { _, index ->
            val text = assets.open("licenses/${files[index]}").bufferedReader().use { it.readText() }
            val scroll = ScrollView(this).apply {
                addView(label("", 12f).apply {
                    this.text = if (index == 4) android.text.Html.fromHtml(text, android.text.Html.FROM_HTML_MODE_LEGACY) else text
                    setPadding(dp(20), dp(8), dp(20), dp(8)); setTextIsSelectable(true)
                })
            }
            AlertDialog.Builder(this).setTitle(choices[index]).setView(scroll).setPositiveButton("Close", null).show()
        }.setNegativeButton("Close", null).show()
    }

    private fun formatSize(bytes: Long) = if (bytes < 1024 * 1024) "${(bytes / 1024).coerceAtLeast(1)} KB" else String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)

    private fun formatRelativeDate(millis: Long): String {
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

    private fun error(title: String, message: String) {
        if (!isFinishing && !isDestroyed) {
            SettingsSheet.showMessageSheet(this, title = title, message = message, blurTarget = if (::root.isInitialized) root else null)
        }
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    @Deprecated("Platform back callback keeps support for Android 8+")
    override fun onBackPressed() {
        when {
            currentFile != null -> showLibrary()
            activeTab != HomeTab.FILES -> swapLibraryTab(HomeTab.FILES)
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        token++
        cancelScan.set(true)
        searchRunnable?.let { uiHandler.removeCallbacks(it) }
        pdf?.close()
        office?.close()
        worker.shutdown()
        super.onDestroy()
    }
}
