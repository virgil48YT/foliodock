package app.foliodock

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Html
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { AppPrefs(this) }
    private val directory by lazy { File(filesDir, "documents").apply { mkdirs() } }
    private val indexFile by lazy { File(filesDir, "device-documents.index") }

    private lateinit var root: LinearLayout
    private var readerHeaderView: View? = null
    private var chromeVisible = true
    private var pdf: PdfReaderView? = null
    private var office: OfficeReaderView? = null
    private var textReader: TextReaderView? = null

    private var nightPages = false
    private var keepScreenOn = false
    private var renderMarkdown = true
    private var textSizeSp = 17f

    private var currentFile: File? = null
    private var currentName = ""
    private var currentTextOnly = false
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
    private val cancelScan = AtomicBoolean(false)

    private var libraryScreen: LibraryScreen? = null
    private var glassHeader: GlassHeaderFrame? = null
    private var glassNavBar: LiquidNavBar? = null
    private var libraryBodyArea: FrameLayout? = null
    private var headerActionsView: LinearLayout? = null

    companion object {
        private const val ACTION_SHORTCUT_RESUME = "app.foliodock.action.RESUME"
        private const val ACTION_SHORTCUT_RECENT = "app.foliodock.action.RECENT"
        private const val ACTION_SHORTCUT_OPEN = "app.foliodock.action.OPEN"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppTheme.mode = prefs.themeMode
        AppTheme.accent = prefs.accentColor
        nightPages = prefs.nightPages
        keepScreenOn = prefs.keepScreenOn
        renderMarkdown = prefs.renderMarkdown
        librarySort = prefs.librarySort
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

        if (savedInstanceState == null && uri == null && shortcutAction == null && !prefs.storageExplained) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) explainStorage()
            }
        }
    }

    private fun handleShortcutAction(action: String) {
        when (action) {
            ACTION_SHORTCUT_RESUME -> {
                val lastFile = prefs.lastOpenedFile?.let { File(directory, it) }
                if (lastFile != null && lastFile.isFile) open(lastFile)
                else {
                    activeTab = HomeTab.FILES
                    showLibrary()
                    toast("No recent document to resume yet.")
                }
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
            val lastFile = prefs.lastOpenedFile?.let { File(directory, it) }
            if (lastFile != null && lastFile.isFile) {
                val lastName = prefs.displayName(lastFile).take(26)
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
            LibraryEntry(it, prefs.displayName(it), it.length(), prefs.lastModified(it), false)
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

    private fun loadCacheSizeAsync(onResult: (Long) -> Unit) {
        worker.execute {
            val bytes = directory.listFiles()
                ?.filter { it.isFile && it.name.startsWith("scan-") }
                ?.sumOf { it.length() } ?: 0L
            runOnUiThread {
                if (!isDestroyed) onResult(bytes)
            }
        }
    }

    private fun applyKeepScreenOn() {
        if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun togglePinned(entry: LibraryEntry) {
        AppTheme.hapticTick(root)
        val next = prefs.togglePinned(entry.pinKey)
        toast(if (next) "Pinned to top." else "Unpinned.")
    }

    private fun toggleBookmark(file: File, pageIndex: Int): Boolean {
        AppTheme.hapticTick(root)
        return prefs.toggleBookmark(file, pageIndex)
    }

    private fun shareBitmapAsPng(bitmap: Bitmap?, label: String) {
        if (bitmap == null) { toast("Could not capture current page."); return }
        worker.execute {
            try {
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
                    prefs.removeFileMetadata(f)
                    count++
                    bytes += len
                }
            }
            runOnUiThread {
                if (!isDestroyed) {
                    toast(if (count == 0) "Preview cache is already empty."
                    else "Cleared $count cached previews (${LibraryFormat.formatSize(bytes)}). Originals unchanged.")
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
        if (prefs.storagePending) {
            prefs.storagePending = false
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
            outState.putInt("sectionIndex", textReader?.sectionIndex ?: 0)
            outState.putInt("rowStart", textReader?.rowStart ?: 0)
            outState.putString("query", textReader?.query ?: "")
        }
        super.onSaveInstanceState(outState)
    }

    private fun dp(n: Int) = AppTheme.dp(this, n)
    private fun label(value: String, size: Float = 16f, color: Int = AppTheme.ink, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1f)
        }

    private fun pillAction(icon: IconKind?, value: String, primary: Boolean = false, action: () -> Unit) =
        LinearLayout(this).apply {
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

    private fun iconButton(icon: IconKind, description: String, sizeDp: Int = 22, action: () -> Unit) =
        FrameLayout(this).apply {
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
    private fun LinearLayout.add(view: View, width: Int = -1, height: Int = -2, margin: Int = 0) {
        addView(view, LinearLayout.LayoutParams(width, height).apply { setMargins(dp(margin), dp(margin), dp(margin), dp(margin)) })
    }

    private fun newScreen() {
        libraryVisible = false
        libraryScreen?.cleanup()
        libraryScreen = null
        readerHeaderView = null
        glassHeader = null
        glassNavBar = null
        libraryBodyArea = null
        headerActionsView = null
        pdf?.close(); pdf = null
        office?.close(); office = null
        textReader = null
        root = column().apply { background = AppTheme.screenBackground() }
        setContentView(root)
        window.statusBarColor = AppTheme.background
        window.navigationBarColor = if (currentFile != null) Color.BLACK else AppTheme.bottomBarBg
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars())
                .let { intArrayOf(it.left, it.top, it.right, it.bottom) }
            else @Suppress("DEPRECATION") intArrayOf(
                insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom
            )
            v.setPadding(bars[0], bars[1], bars[2], bars[3])
            insets
        }
        root.requestApplyInsets()
    }

    private fun showLibrary() {
        token++
        currentFile = null
        newScreen()
        libraryVisible = true

        val headerRow = row().apply { setPadding(dp(18), dp(8), dp(6), dp(8)) }
        headerRow.addView(label("FolioDock", 22f, AppTheme.ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        val actionsRow = row().apply {
            addView(pillAction(IconKind.SCAN, if (scanRunning) "Stop" else "Scan") {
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

            val gh = GlassHeaderFrame(this).apply { addView(headerRow, FrameLayout.LayoutParams(-1, -1)) }
            glassHeader = gh
            contentHost.addView(gh, FrameLayout.LayoutParams(-1, dp(58), Gravity.TOP))

            val lnb = navBar as? LiquidNavBar
            glassNavBar = lnb
            val pillWidth = min(resources.displayMetrics.widthPixels - dp(48), dp(316))
            contentHost.addView(navBar, FrameLayout.LayoutParams(pillWidth, dp(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(18)
            })

            mountActiveTab(bodyArea)
            gh.bindBackdrop(bodyArea)
            lnb?.bindBackdrop(bodyArea)
            notifyGlassBackdrops(bodyArea)
        } else {
            headerRow.setBackgroundColor(AppTheme.headerBg)
            root.add(headerRow, height = dp(58))
            root.addView(contentHost, LinearLayout.LayoutParams(-1, 0, 1f))
            contentHost.addView(bodyArea, FrameLayout.LayoutParams(-1, -1))
            mountActiveTab(bodyArea)
            glassNavBar = navBar as? LiquidNavBar
            root.add(navBar, height = dp(60))
        }
    }

    private fun mountActiveTab(bodyArea: FrameLayout) {
        libraryScreen?.cleanup()
        libraryScreen = null
        if (activeTab == HomeTab.SETTINGS) {
            SettingsScreen.build(
                this, bodyArea, root,
                SettingsScreen.Callbacks(
                    nightPages = nightPages,
                    keepScreenOn = keepScreenOn,
                    renderMarkdown = renderMarkdown,
                    hasStorageAccess = hasStorageAccess(),
                    deviceDocumentCount = deviceDocuments.size,
                    versionName = appVersionName(),
                    loadCacheSizeBytes = ::loadCacheSizeAsync,
                    onNightPagesChanged = { nightPages = it; prefs.nightPages = it },
                    onKeepScreenOnChanged = { keepScreenOn = it; prefs.keepScreenOn = it; applyKeepScreenOn() },
                    onRenderMarkdownChanged = { renderMarkdown = it; prefs.renderMarkdown = it },
                    onThemeChanged = { if (libraryVisible) showLibrary() },
                    onAccentChanged = { if (libraryVisible) showLibrary() },
                    onScanClick = {
                        if (hasStorageAccess()) { activeTab = HomeTab.FILES; scanDevice() }
                        else explainStorage()
                    },
                    onClearCache = { clearPreviewCache { if (libraryVisible && activeTab == HomeTab.SETTINGS) showLibrary() } },
                    onClearIndex = {
                        if (scanRunning) toast("Stop the scan before clearing the index.")
                        else {
                            indexFile.delete()
                            deviceDocuments = emptyList()
                            scanStatus = "Device index cleared · Originals unchanged"
                            toast("Device index cleared.")
                            showLibrary()
                        }
                    },
                    onAbout = ::about,
                    onCheckUpdates = ::openUpdatePage,
                    onPrivacy = {
                        error(
                            "Privacy & security",
                            "FolioDock declares zero network permissions, no analytics, no ads, and no cloud sync.\n\nOnly local storage permissions are used for scanning. LibreOffice runs offline with macros disabled and security set to Very High. Android backups are disabled."
                        )
                    },
                    onLicenses = ::showLicenses,
                    onScrollDelta = { y, dy ->
                        if (y <= dp(12)) glassNavBar?.setCompact(false)
                        else if (dy > dp(6)) glassNavBar?.setCompact(true)
                        else if (dy < -dp(6)) glassNavBar?.setCompact(false)
                        glassHeader?.notifyBackdropChanged()
                        glassNavBar?.notifyBackdropChanged()
                    }
                )
            )
        } else {
            val screen = LibraryScreen(
                activity = this,
                recentOnly = (activeTab == HomeTab.RECENT),
                prefs = prefs,
                directory = directory,
                initialSearch = librarySearch,
                initialFilter = libraryFilter,
                initialFolder = libraryFolder,
                initialSort = librarySort,
                scanStatus = scanStatus,
                hasStorageAccess = ::hasStorageAccess,
                getCopies = { cachedCopies },
                getDeviceDocuments = { deviceDocuments },
                onSearchChanged = { librarySearch = it },
                onFilterChanged = { libraryFilter = it },
                onFolderChanged = { libraryFolder = it },
                onSortClick = {
                    SettingsScreen.showSortPicker(this, root, librarySort) { sort ->
                        librarySort = sort
                        if (libraryVisible) showLibrary()
                    }
                },
                onOpenEntry = { f -> if (f.device) openDeviceFile(f.file) else open(f.file) },
                onEntryLongPress = { f, onChanged ->
                    if (f.device) showDeviceFileMenu(f, onChanged) else libraryMenu(f, onChanged)
                },
                onResumeFile = { open(it) },
                onBackdropDirty = {
                    glassHeader?.notifyBackdropChanged()
                    glassNavBar?.notifyBackdropChanged()
                },
                onScrollCompact = { compact -> glassNavBar?.setCompact(compact) }
            )
            libraryScreen = screen
            screen.build(bodyArea)
        }
    }

    private fun swapLibraryTab(target: HomeTab) {
        val body = libraryBodyArea
        if (!libraryVisible || body == null) {
            activeTab = target
            showLibrary()
            return
        }
        activeTab = target
        headerActionsView?.visibility = if (target == HomeTab.SETTINGS) View.GONE else View.VISIBLE
        body.removeAllViews()
        mountActiveTab(body)
        val tabIdx = when (target) {
            HomeTab.FILES -> 0
            HomeTab.RECENT -> 1
            HomeTab.SETTINGS -> 2
        }
        glassNavBar?.setSelectedIndex(tabIdx, animate = true)
        glassNavBar?.setCompact(false)
        if (AppTheme.isGlass) notifyGlassBackdrops(body)
    }

    private fun notifyGlassBackdrops(view: View) {
        view.post {
            if (!isDestroyed && libraryVisible) {
                glassHeader?.notifyBackdropChanged()
                glassNavBar?.notifyBackdropChanged()
            }
        }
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
        prefs.storageExplained = true
        SettingsSheet.showMessageSheet(
            this,
            title = "Find documents on your device",
            subtitle = "Optional local scan",
            message = "Allow storage access to scan shared storage and readable mounted volumes for PDF, Office, and text documents.\n\nAndroid 11+ calls this “all files access.” FolioDock uses it to list and read documents, not delete or modify originals. Other apps’ protected folders cannot be scanned. Scans and the file index stay on this device.\n\nYou can decline and still use Open for individual files.",
            primaryLabel = "Allow storage",
            onPrimary = ::requestStorage,
            secondaryLabel = "Not now",
            blurTarget = root
        )
    }

    private fun requestStorage() {
        if (hasStorageAccess()) { scanDevice(); return }
        if (Build.VERSION.SDK_INT >= 30) {
            prefs.storagePending = true
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } catch (_: android.content.ActivityNotFoundException) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                catch (_: android.content.ActivityNotFoundException) {
                    prefs.storagePending = false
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
        } else getExternalFilesDirs(null).filterNotNull().forEach { dir ->
            var cursor: File? = dir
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
                            if (libraryVisible) libraryScreen?.scanStatusView?.text = status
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
        loadCacheSizeAsync { cacheBytes ->
            val groups = listOf(
                SettingsSheet.Group("Appearance", listOf(
                    SettingsSheet.Item.Action(IconKind.PALETTE, "App theme", value = AppTheme.mode.label) {
                        SettingsScreen.showThemePicker(this, root) { if (libraryVisible) showLibrary() }
                    },
                    SettingsSheet.Item.Action(
                        IconKind.DROPLET, "Accent color", value = AppTheme.accent.label,
                        swatchColor = AppTheme.accentBlue
                    ) {
                        SettingsScreen.showAccentPicker(this, root) { if (libraryVisible) showLibrary() }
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
                    SettingsSheet.Item.Action(
                        IconKind.CACHE, "Clear preview cache",
                        value = LibraryFormat.formatSize(cacheBytes)
                    ) { clearPreviewCache() },
                    SettingsSheet.Item.Action(IconKind.TRASH, "Clear device index") {
                        if (scanRunning) { toast("Stop the scan before clearing the index."); return@Action }
                        indexFile.delete()
                        deviceDocuments = emptyList()
                        scanStatus = "Device index cleared · Originals unchanged"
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
    }

    private fun showDeviceFileMenu(entry: LibraryEntry, onChanged: () -> Unit) {
        val groups = listOf(
            SettingsSheet.Group("Document", listOf(
                SettingsSheet.Item.Action(IconKind.EXTERNAL, "Open") { openDeviceFile(entry.file) },
                SettingsSheet.Item.Action(IconKind.STAR, if (prefs.isPinned(entry.pinKey)) "Unpin" else "Pin to top") {
                    togglePinned(entry); onChanged()
                },
                SettingsSheet.Item.Action(IconKind.INFO, "File path") { error(entry.name, entry.file.path) }
            ))
        )
        SettingsSheet.showSheet(this, entry.name, "${LibraryFormat.formatSize(entry.size)} · Device file", groups, blurTarget = root)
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
                val key = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(source.absolutePath.toByteArray(Charsets.UTF_8))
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
                prefs.setDisplayName(destination, source.name)
                trimPreviewCache()
                runOnUiThread { if (!isDestroyed && expected == token) open(destination) }
            } catch (failure: Exception) {
                partial?.delete()
                runOnUiThread {
                    if (!isDestroyed && expected == token) {
                        showLibrary()
                        error("Could not open device file", failure.message ?: "Try scanning again.")
                    }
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
                prefs.recordImported(file, name)
                val copies = loadImportedCopies()
                runOnUiThread {
                    if (!isDestroyed) cachedCopies = copies
                    if (!isDestroyed && expected == token) open(file)
                }
            } catch (e: Exception) {
                partial?.delete()
                runOnUiThread {
                    if (!isDestroyed && expected == token) {
                        showLibrary()
                        error("Could not import document", e.message ?: "Please try another file.")
                    }
                }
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
        currentName = prefs.displayName(file)
        val originalName = currentName
        prefs.recordOpened(file)
        updateAppShortcuts()
        val initialPage = prefs.savedPosition(file)
        newScreen()
        readerHeader()

        if (DocumentParser.extension(currentName) == "pdf") {
            pdf = PdfReaderView(
                this, file,
                initialPage = initialPage,
                onPageChanged = { page -> prefs.savePosition(file, page) },
                onToggleChrome = ::toggleChrome,
                bookmarkedPages = { prefs.bookmarks(file).toSet() },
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
                onPageChanged = { page -> prefs.savePosition(file, page) },
                onToggleChrome = ::toggleChrome,
                bookmarkedPages = { prefs.bookmarks(file).toSet() },
                blurTarget = root,
                documentTitle = currentName
            ) { message ->
                if (expected == token && !isFinishing && !isDestroyed) {
                    val hasText = DocumentParser.extension(originalName) in DocumentParser.supported
                    SettingsSheet.showMessageSheet(
                        this,
                        title = "Layout preview unavailable",
                        subtitle = currentName,
                        message = "$message\n\nThe original document has not been changed.",
                        primaryLabel = if (hasText) "Text preview" else "Open externally",
                        onPrimary = { if (hasText) open(file, textOnly = true) else external(file) },
                        secondaryLabel = if (hasText) "Open externally" else "Close",
                        onSecondary = { if (hasText) external(file) },
                        blurTarget = root
                    )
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
                        root.removeView(loading)
                        val reader = TextReaderView(
                            activity = this,
                            document = parsed,
                            fileName = originalName,
                            initialSection = restoreSection ?: 0,
                            initialRowStart = restoreRow ?: 0,
                            initialQuery = restoreQuery,
                            renderMarkdown = renderMarkdown,
                            textSizeSp = textSizeSp,
                            blurTarget = root
                        )
                        textReader = reader
                        root.addView(reader, LinearLayout.LayoutParams(-1, 0, 1f))
                        if (searchAfter) reader.showFindDialog()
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

    private fun readerMenu() {
        val file = currentFile ?: return
        val tr = textReader
        val displayItems = mutableListOf<SettingsSheet.Item>()
        if (office != null || pdf != null) {
            displayItems += SettingsSheet.Item.Toggle(
                IconKind.MOON, "Night page colors", initial = nightPages
            ) { checked ->
                nightPages = checked
                prefs.nightPages = checked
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
            prefs.keepScreenOn = checked
            applyKeepScreenOn()
        }
        if (office != null) {
            displayItems += SettingsSheet.Item.Action(IconKind.ZOOM_IN, "Zoom in") { office?.zoomIn() }
            displayItems += SettingsSheet.Item.Action(IconKind.ZOOM_OUT, "Zoom out") { office?.zoomOut() }
        }
        if (DocumentParser.extension(currentName) == "md" && tr != null) {
            displayItems += SettingsSheet.Item.Toggle(
                IconKind.MARKDOWN, "Render Markdown", initial = renderMarkdown
            ) { checked ->
                renderMarkdown = checked
                prefs.renderMarkdown = checked
                tr.renderMarkdown = checked
                tr.render()
            }
        }
        if (tr != null) {
            displayItems += SettingsSheet.Item.Action(IconKind.PALETTE, "Text size", value = "${tr.textSizeSp.toInt()} pt") {
                tr.showTextSizePicker()
                textSizeSp = tr.textSizeSp
            }
        }

        val navItems = mutableListOf<SettingsSheet.Item>()
        val activePageIdx = when {
            office != null -> (office?.currentPage ?: 1) - 1
            pdf != null -> pdf?.currentPageIndex ?: 0
            else -> tr?.sectionIndex ?: 0
        }
        val bms = prefs.bookmarks(file)
        val isBookmarked = activePageIdx in bms
        if (office != null || pdf != null || (tr?.document?.sections?.size ?: 0) > 1) {
            navItems += SettingsSheet.Item.Action(
                IconKind.BOOKMARK,
                if (isBookmarked) "Remove bookmark" else "Bookmark this page",
                value = "Page ${activePageIdx + 1}"
            ) {
                val added = toggleBookmark(file, activePageIdx)
                toast(if (added) "Bookmarked page ${activePageIdx + 1}." else "Removed bookmark.")
            }
            if (bms.isNotEmpty()) {
                navItems += SettingsSheet.Item.Action(IconKind.BOOKMARK, "Bookmarks", value = "${bms.size}") {
                    val bmItems = bms.map { target ->
                        SettingsSheet.Item.Action(IconKind.BOOKMARK, "Page ${target + 1}") {
                            AppTheme.hapticTick(root)
                            when {
                                pdf != null -> pdf?.goToPage(target)
                                office != null -> office?.goToPage(target)
                                else -> tr?.goToSection(target)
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
        } else if (tr != null && tr.document.sections.size > 1) {
            val sections = tr.document.sections
            navItems += SettingsSheet.Item.Action(
                IconKind.GO_TO, "Go to section",
                value = "${tr.sectionIndex + 1} / ${sections.size}"
            ) { tr.showSectionPicker() }
            if (tr.sectionIndex > 0) navItems += SettingsSheet.Item.Action(IconKind.PREV, "Previous section") { tr.previousSection() }
            if (tr.sectionIndex < sections.lastIndex) navItems += SettingsSheet.Item.Action(IconKind.NEXT, "Next section") { tr.nextSection() }
        }

        val toolItems = mutableListOf<SettingsSheet.Item>()
        if (office != null && DocumentParser.extension(currentName) in DocumentParser.supported) {
            toolItems += SettingsSheet.Item.Action(IconKind.TEXT_PREVIEW, "Text preview / search") {
                open(file, textOnly = true)
            }
        } else if (tr != null && OfficeFormats.supports(currentName)) {
            toolItems += SettingsSheet.Item.Action(IconKind.FIT_WIDTH, "Full layout") { open(file) }
        }
        toolItems += SettingsSheet.Item.Action(IconKind.INFO, "Document info") {
            val modified = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(file.lastModified()))
            val pagesText = when {
                pdf != null -> "\nPages: ${pdf?.pageCount ?: 0}"
                office != null -> "\nPages / parts: ${office?.pageCount ?: 0}"
                tr != null -> "\nSections: ${tr.document.sections.size}"
                else -> ""
            }
            error(
                "Document info",
                "Name: $currentName\nSize: ${LibraryFormat.formatSize(file.length())}\nModified: $modified$pagesText\nFormat: ${DocumentParser.extension(currentName).uppercase()}"
            )
        }
        toolItems += SettingsSheet.Item.Action(IconKind.DETAILS, "Preview details") {
            error("Preview details", when {
                office != null -> "Full layout is rendered offline by LibreOffice 26.2.6.3, including page geometry, styles, images, tables, and slide/sheet layouts. Pinch to zoom, drag to pan, and swipe between pages/slides. Read-only; macros are disabled."
                tr != null -> tr.document.notice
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
            pdf != null -> "Page ${(pdf?.currentPageIndex ?: 0) + 1} of ${pdf?.pageCount ?: 1} · ${LibraryFormat.formatSize(file.length())}"
            office != null -> "${office?.status ?: ""} · ${LibraryFormat.formatSize(file.length())}"
            else -> LibraryFormat.formatSize(file.length())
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
        val tr = textReader
        if (tr == null) {
            toast(if (pdf != null) "PDF text search is not available in this viewer." else "Wait for the document to open.")
            return
        }
        tr.showFindDialog()
    }

    private fun sharingUri(file: File) =
        Uri.Builder().scheme("content").authority("$packageName.documents").appendPath(file.name).build()

    private fun share(file: File) {
        val uri = sharingUri(file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = contentResolver.getType(uri)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Document", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivity(Intent.createChooser(send, "Share original document")) }
        catch (_: Exception) { toast("No sharing app is available.") }
    }

    private fun external(file: File) {
        val uri = sharingUri(file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri))
            clipData = ClipData.newRawUri("Document", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val options = packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
        if (options.isEmpty()) {
            toast("Install an app that supports this file format to open it externally.")
            return
        }
        val items = options.map { info ->
            SettingsSheet.Item.Action(
                icon = IconKind.EXTERNAL,
                title = info.loadLabel(packageManager).toString()
            ) {
                val selected = info.activityInfo
                try { startActivity(Intent(intent).setClassName(selected.packageName, selected.name)) }
                catch (_: Exception) { toast("That app could not open the document.") }
            }
        }
        SettingsSheet.showSheet(
            this, "Open original with", currentName,
            listOf(SettingsSheet.Group("Apps", items)),
            blurTarget = root
        )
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
                        FileOutputStream(destination.fileDescriptor).use { output -> input.copyTo(output) }
                    }
                    if (cancellationSignal?.isCanceled == true) callback.onWriteCancelled()
                    else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message ?: "Could not print PDF.")
                }
            }
        }
        try { manager.print(jobName, adapter, null) }
        catch (_: Exception) { toast("Could not start print job.") }
    }

    private fun libraryMenu(entry: LibraryEntry, onChanged: () -> Unit) {
        val file = entry.file
        val groups = listOf(
            SettingsSheet.Group("Document", listOf(
                SettingsSheet.Item.Action(IconKind.EXTERNAL, "Open") { open(file) },
                SettingsSheet.Item.Action(IconKind.STAR, if (prefs.isPinned(entry.pinKey)) "Unpin" else "Pin to top") {
                    togglePinned(entry); onChanged()
                },
                SettingsSheet.Item.Action(IconKind.SHARE, "Share original") { share(file) }
            )),
            SettingsSheet.Group("Manage", listOf(
                SettingsSheet.Item.Action(IconKind.TRASH, "Remove local copy", subtitle = "Original file is not changed") {
                    SettingsSheet.showMessageSheet(
                        this,
                        title = "Remove local copy?",
                        subtitle = entry.name,
                        message = "Only FolioDock’s copy is removed. The source document is not changed.",
                        primaryLabel = "Remove",
                        onPrimary = {
                            if (file.delete()) {
                                prefs.removeFileMetadata(file, entry.pinKey)
                                refreshCopiesAsync { onChanged() }
                            } else toast("Could not remove this copy.")
                        },
                        secondaryLabel = "Cancel",
                        blurTarget = root
                    )
                }
            ))
        )
        SettingsSheet.showSheet(this, entry.name, "${LibraryFormat.formatSize(entry.size)} · Imported copy", groups, blurTarget = root)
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
            onPrimary = ::showLicenses,
            blurTarget = root
        )
    }

    private fun showLicenses() {
        val entries = listOf(
            "Notices and corresponding source" to "NOTICE.txt",
            "Mozilla Public License 2.0" to "LibreOffice-COPYING.MPL",
            "GNU Lesser GPL" to "LibreOffice-COPYING.LGPL",
            "GNU GPL" to "LibreOffice-COPYING",
            "Component licenses" to "LibreOffice-components.xml"
        )
        val items = entries.mapIndexed { index, (title, fileName) ->
            SettingsSheet.Item.Action(IconKind.LICENSE, title) {
                val text = assets.open("licenses/$fileName").bufferedReader().use { it.readText() }
                val scroll = ScrollView(this).apply {
                    addView(label("", 12f, AppTheme.ink).apply {
                        this.text = if (index == 4) Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY) else text
                        setPadding(dp(16), dp(8), dp(16), dp(16))
                        setTextIsSelectable(true)
                    })
                }
                SettingsSheet.showCustomSheet(
                    this,
                    title = title,
                    subtitle = "Open-source license",
                    content = scroll,
                    blurTarget = root
                )
            }
        }
        SettingsSheet.showSheet(
            this, "Open-source licenses", "Bundled third-party notices",
            listOf(SettingsSheet.Group("Licenses", items)),
            blurTarget = root
        )
    }

    private fun error(title: String, message: String) {
        if (!isFinishing && !isDestroyed) {
            SettingsSheet.showMessageSheet(
                this,
                title = title,
                message = message,
                blurTarget = if (::root.isInitialized) root else null
            )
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
        libraryScreen?.cleanup()
        pdf?.close()
        office?.close()
        worker.shutdown()
        super.onDestroy()
    }
}
