package app.foliodock

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Build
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
import android.content.pm.PackageManager
import android.text.Editable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.TextUtils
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
import java.util.Date
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

class MainActivity : Activity() {
    private val ink = Color.rgb(245, 245, 245)
    private val muted = Color.rgb(155, 155, 155)
    private val paper = Color.BLACK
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
    private var libraryFilter = "All"
    private var librarySort = LibrarySort.RECENT
    private var librarySearch = ""
    private var cachedCopies = emptyList<LibraryEntry>()
    private var deviceDocuments = emptyList<DeviceDocument>()
    private var scanRunning = false
    private var libraryVisible = false
    private var scanStatus = "Scan storage to find documents on this device."
    private var scanStatusView: TextView? = null
    private var searchRunnable: Runnable? = null
    private val cancelScan = AtomicBoolean(false)
    private val indexFile by lazy { File(filesDir, "device-documents.index") }
    private data class LibraryEntry(val file: File, val name: String, val size: Long, val time: Long, val device: Boolean) {
        val pinKey: String get() = if (device) "pin_dev_${file.absolutePath.hashCode()}" else "pin_${file.name}"
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nightPages = prefs.getBoolean("night_pages", false)
        keepScreenOn = prefs.getBoolean("keep_screen_on", false)
        renderMarkdown = prefs.getBoolean("render_markdown", true)
        librarySort = LibrarySort.values().getOrNull(prefs.getInt("library_sort", 0)) ?: LibrarySort.RECENT
        applyKeepScreenOn()
        showLibrary()
        val initialToken = token
        worker.execute {
            val saved = try { DeviceIndex.read(indexFile) } catch (_: Exception) { emptyList() }
            val copies = loadImportedCopies()
            runOnUiThread {
                if (!isDestroyed) {
                    deviceDocuments = saved
                    cachedCopies = copies
                    if (saved.isNotEmpty()) scanStatus = "${saved.size} device documents indexed. Tap Scan to refresh."
                    if (token == initialToken) showLibrary()
                }
            }
        }
        val uri = intent.takeIf { it.action == Intent.ACTION_VIEW }?.data
        if (uri != null) importDocument(uri)
        else savedInstanceState?.getString("file")?.let { file ->
            val f = File(directory, file)
            if (f.isFile && f.canonicalFile.parentFile == directory.canonicalFile) {
                val restoreTextOnly = savedInstanceState.getBoolean("textOnly", false)
                val restoreSection = savedInstanceState.getInt("sectionIndex", 0)
                val restoreRow = savedInstanceState.getInt("rowStart", 0)
                val restoreQuery = savedInstanceState.getString("query", "") ?: ""
                open(f, textOnly = restoreTextOnly, restoreSection = restoreSection, restoreRow = restoreRow, restoreQuery = restoreQuery)
            }
        }
        if (savedInstanceState == null && uri == null && !prefs.getBoolean("storage_explained", false)) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) explainStorage()
            }
        }
    }
    private fun loadImportedCopies(): List<LibraryEntry> =
        directory.listFiles()?.filter {
            it.isFile && !it.name.endsWith(".part") && !it.name.startsWith("scan-")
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
    private fun applyKeepScreenOn() {
        if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    private fun isPinned(entry: LibraryEntry) = prefs.getBoolean(entry.pinKey, false)
    private fun togglePinned(entry: LibraryEntry) {
        val next = !isPinned(entry)
        prefs.edit().putBoolean(entry.pinKey, next).apply()
        toast(if (next) "Pinned to top." else "Unpinned.")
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
    private fun clearPreviewCache() {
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
        if (intent.action == Intent.ACTION_VIEW) intent.data?.let { importDocument(it) }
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
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun round(color: Int, radius: Int = 16) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun outlined() = round(Color.BLACK, 10).apply { setStroke(dp(1), Color.rgb(38, 38, 43)) }
    private fun label(value: String, size: Float = 16f, color: Int = ink, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(dp(3).toFloat(), 1f)
    }
    private fun button(value: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply {
        text = value; isAllCaps = false; textSize = 14f
        setTextColor(android.content.res.ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(Color.rgb(80, 80, 80), if (primary) Color.BLACK else ink)
        ))
        background = if (primary) round(Color.WHITE, 12) else round(Color.BLACK, 12)
        minHeight = dp(48); minimumHeight = dp(48)
        minWidth = 0; minimumWidth = 0
        setPadding(dp(8), 0, dp(8), 0)
        setSingleLine()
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
        pdf?.close(); pdf = null
        office?.close(); office = null
        root = column().apply { setBackgroundColor(paper) }
        setContentView(root)
        // Target 35 uses edge-to-edge. Keep all interactive content outside system bars.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = if (android.os.Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars())
                .let { intArrayOf(it.left, it.top, it.right, it.bottom) }
            else @Suppress("DEPRECATION") intArrayOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            v.setPadding(bars[0], bars[1], bars[2], bars[3])
            insets
        }
        root.requestApplyInsets()
    }
    private fun showLibrary() {
        token++
        currentFile = null; document = null
        newScreen()
        libraryVisible = true
        val header = row().apply { setPadding(dp(16), dp(4), dp(4), dp(4)); setBackgroundColor(Color.BLACK) }
        header.addView(label("FolioDock", 20f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        header.add(button(if (scanRunning) "Stop" else "Scan") {
            if (scanRunning) { cancelScan.set(true); toast("Stopping scan…") }
            else if (hasStorageAccess()) scanDevice() else explainStorage()
        }, dp(60), dp(48))
        header.add(button("＋ Open", true) { pick() }, dp(88), dp(48))
        header.add(button("⋮") { libraryOptions() }.apply { contentDescription = "Library options" }, dp(48), dp(48))
        root.add(header, height = dp(56))
        val scroll = ScrollView(this)
        val content = column().apply { setPadding(dp(16), dp(8), dp(16), dp(20)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val search = EditText(this).apply {
            hint = "Search your documents"; textSize = 15f; setSingleLine(); contentDescription = "Search library"
            setTextColor(ink); setHintTextColor(muted)
            setPadding(dp(16), 0, dp(16), 0); background = round(Color.rgb(18, 18, 18), 14)
            setText(librarySearch)
        }
        content.add(search, height = dp(48))
        val filterScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val filters = row().apply { setPadding(0, dp(10), 0, dp(10)) }
        val chipButtons = mutableMapOf<String, Button>()
        fun styleChips() {
            chipButtons.forEach { (label, btn) ->
                val selected = libraryFilter == label
                btn.setTextColor(if (selected) Color.BLACK else ink)
                btn.background = if (selected) round(Color.WHITE, 12) else outlined()
            }
        }
        val titleRow = row()
        titleRow.addView(label("Your documents", 21f, ink, true).apply { setPadding(dp(2), dp(4), 0, dp(4)) }, LinearLayout.LayoutParams(0, -2, 1f))
        val sortButton = button("⇅ ${librarySort.label}") {
            AlertDialog.Builder(this).setTitle("Sort documents")
                .setSingleChoiceItems(LibrarySort.values().map { it.label }.toTypedArray(), librarySort.ordinal) { dialog, idx ->
                    librarySort = LibrarySort.values()[idx]
                    prefs.edit().putInt("library_sort", librarySort.ordinal).apply()
                    dialog.dismiss()
                    showLibrary()
                }.setNegativeButton("Close", null).show()
        }.apply { textSize = 12f; setPadding(dp(10), 0, dp(10), 0) }
        titleRow.add(sortButton, -2, dp(40))
        content.add(titleRow)
        val statusView = label(scanStatus, 12f, muted).apply { setPadding(dp(4), dp(4), dp(4), dp(8)) }
        scanStatusView = statusView
        content.add(statusView)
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
            val files = combined.sortedWith(compareByDescending<LibraryEntry> { isPinned(it) }.then(comparator))
            val q = search.text.toString()
            val filtered = files.filter { f ->
                (q.isBlank() || f.name.contains(q, true)) && LibraryFilters.matches(libraryFilter, f.name)
            }
            if (filtered.isEmpty()) {
                val empty = column().apply { background = outlined(); setPadding(dp(18), dp(22), dp(18), dp(22)) }
                empty.add(label(if (files.isEmpty()) "No documents yet" else "No matching documents", 18f, ink, true))
                empty.add(label("Tap Scan to find device documents, or Open to choose one.\nPrivate, offline, and saved on this device.", 14f, muted))
                list.add(empty, margin = 2)
            }
            filtered.take(displayed).forEach { f ->
                val name = f.name
                val pinned = isPinned(f)
                val card = row().apply { background = outlined(); setPadding(dp(12), dp(10), dp(10), dp(10)); isClickable = true; isFocusable = true }
                val ext = DocumentParser.extension(name).uppercase().ifBlank { "FILE" }
                card.add(label(ext.take(5), 10f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; background = round(Color.rgb(24, 24, 24), 10)
                    contentDescription = "$ext file"
                }, dp(44), dp(48))
                val info = column().apply { setPadding(dp(12), 0, dp(6), 0) }
                val displayName = if (pinned) "★ $name" else name
                info.add(label(displayName, 15f, ink, true).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END })
                info.add(label("${formatSize(f.size)}  ·  ${if (f.device) f.file.parentFile?.name ?: "Shared storage" else "Imported copy"}", 12f, muted)
                    .apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END })
                card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                card.add(label("›", 29f, muted), dp(22))
                card.setOnClickListener { if (f.device) openDeviceFile(f.file) else open(f.file) }
                card.setOnLongClickListener {
                    if (f.device) {
                        val pinLabel = if (isPinned(f)) "Unpin" else "Pin to top"
                        AlertDialog.Builder(this).setTitle(name)
                            .setItems(arrayOf("Open", pinLabel, "File path")) { _, which ->
                                when (which) {
                                    0 -> openDeviceFile(f.file)
                                    1 -> { togglePinned(f); refresh() }
                                    2 -> error(name, f.file.path)
                                }
                            }.show()
                    } else libraryMenu(f, ::refresh)
                    true
                }
                list.add(card, margin = 3)
            }
            if (filtered.size > displayed) list.add(button("Show more (${filtered.size - displayed} remaining)") {
                displayed += 100; refresh()
            })
        }
        LibraryFilters.labels.forEach { filter ->
            val chip = button(filter, libraryFilter == filter) {
                libraryFilter = filter
                displayed = 100
                styleChips()
                refresh()
            }.apply {
                minWidth = dp(64)
                setPadding(dp(16), 0, dp(16), 0)
                if (libraryFilter != filter) background = outlined()
            }
            chipButtons[filter] = chip
            filters.addView(chip, LinearLayout.LayoutParams(-2, dp(48)).apply { setMargins(0, 0, dp(8), 0) })
        }
        filterScroll.addView(filters)
        filterScroll.post {
            val index = LibraryFilters.labels.indexOf(libraryFilter)
            if (index >= 0) filterScroll.scrollTo((filters.getChildAt(index).left - dp(8)).coerceAtLeast(0), 0)
        }
        content.addView(filterScroll, 1, LinearLayout.LayoutParams(-1, -2))
        search.addTextChangedListener(watcher {
            librarySearch = search.text.toString()
            displayed = 100
            searchRunnable?.let { uiHandler.removeCallbacks(it) }
            val task = Runnable { if (!isDestroyed && libraryVisible) refresh() }
            searchRunnable = task
            uiHandler.postDelayed(task, 150L)
        })
        refresh()
        content.add(label("Long-press to pin, share, or view details. Imported copies can be removed.", 12f, muted), margin = 10)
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
        scanStatus = "Scanning accessible storage… You can stop this at any time."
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
                        scanStatus = if (result.cancelled) "Scan stopped. Previous index retained." else
                            "${result.documents.size} documents · ${result.inspected} files checked" +
                            (if (result.skippedDirectories > 0) " · ${result.skippedDirectories} folders unreadable" else "") +
                            (if (result.limitReached) " · 50,000-document index limit reached" else "")
                        if (libraryVisible) showLibrary()
                    }
                }
            } catch (failure: Exception) {
                runOnUiThread {
                    if (!isDestroyed) {
                        scanRunning = false; scanStatus = "Scan failed. Tap Scan to retry."
                        if (libraryVisible) showLibrary()
                        error("Device scan", failure.message ?: "Could not read storage.")
                    }
                }
            }
        }
    }
    private fun libraryOptions() {
        AlertDialog.Builder(this).setTitle("Library options")
            .setItems(arrayOf("Storage access / scan", "Clear preview cache", "Clear device index", "About FolioDock")) { _, which ->
                when (which) {
                    0 -> explainStorage()
                    1 -> clearPreviewCache()
                    2 -> {
                        if (scanRunning) { toast("Stop the scan before clearing the index."); return@setItems }
                        indexFile.delete(); deviceDocuments = emptyList(); scanStatus = "Device index cleared. Originals are unchanged."
                        showLibrary()
                    }
                    else -> about()
                }
            }.show()
    }
    private fun openDeviceFile(source: File) {
        if (!hasStorageAccess()) { explainStorage(); return }
        cancelScan.set(true)
        token++
        val expected = token
        newScreen()
        root.add(label("Opening your document…", 22f, ink, true).apply { setPadding(dp(24), dp(40), dp(24), dp(20)) })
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
        root.add(label("Opening your document…", 22f, ink, true).apply { setPadding(dp(24), dp(40), dp(24), dp(20)) })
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
        prefs.edit().putLong("time_${file.name}", System.currentTimeMillis()).apply()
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
                onToggleChrome = { toggleChrome() }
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
                onToggleChrome = { toggleChrome() }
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
            root.add(label("This format needs a dedicated app.", 23f, ink, true).apply { setPadding(dp(24), dp(34), dp(24), dp(16)) })
            root.add(label("This file has no text preview, or requires an unsupported importer. Encrypted or damaged documents may need another app. Your original file is unchanged.", 16f, muted).apply { setPadding(dp(24), 0, dp(24), dp(24)) })
            root.add(button("Open externally") { external(file) }, margin = 20)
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
                        root.add(label("Preview unavailable", 23f, ink, true).apply { setPadding(dp(24), dp(32), dp(24), dp(8)) })
                        root.add(label(e.message ?: "This file may be encrypted, damaged, or unsupported.", 16f, muted).apply { setPadding(dp(24), dp(8), dp(24), dp(20)) })
                        root.add(button("Open externally") { external(file) }, margin = 20)
                    }
                }
            }
        }
    }
    private fun readerHeader() {
        val header = row().apply { setBackgroundColor(Color.BLACK); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        readerHeaderView = header
        header.add(button("‹") { showLibrary() }.apply { textSize = 30f; contentDescription = "Back to library" }, dp(48), dp(48))
        header.addView(label(currentName, 15f, ink, true).apply {
            setSingleLine(); ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(dp(4), 0, dp(4), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.add(button("⌕") { showFindDialog() }.apply { textSize = 26f; contentDescription = "Find in document" }, dp(48), dp(48))
        header.add(button("⋮") { readerMenu() }.apply { textSize = 23f; contentDescription = "Reader options" }, dp(48), dp(48))
        root.add(header, height = dp(56))
    }
    private fun readerMenu() {
        val file = currentFile ?: return
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (office != null || pdf != null) {
            items += (if (nightPages) "Original page colors" else "Night page colors") to {
                nightPages = !nightPages
                prefs.edit().putBoolean("night_pages", nightPages).apply()
                office?.setNightMode(nightPages)
                pdf?.setNightMode(nightPages)
            }
        }
        if (office != null) {
            items += "Go to page / slide / sheet" to { office?.showPageChooser(); Unit }
            items += "Previous page / part" to { office?.previousPage(); Unit }
            items += "Next page / part" to { office?.nextPage(); Unit }
            items += "Fit page width" to { office?.fitWidth(); Unit }
            items += "Zoom in" to { office?.zoomIn(); Unit }
            items += "Zoom out" to { office?.zoomOut(); Unit }
            if (DocumentParser.extension(currentName) in DocumentParser.supported)
                items += "Text preview / search" to { open(file, textOnly = true) }
        } else if (document != null && OfficeFormats.supports(currentName)) {
            items += "Full layout" to { open(file) }
        }
        if (pdf != null) {
            items += "Go to page" to { pdf?.showPageChooser(); Unit }
            items += "Previous page" to { pdf?.previousPage(); Unit }
            items += "Next page" to { pdf?.nextPage(); Unit }
            items += "Reset zoom" to { pdf?.resetZoom(); Unit }
            items += "Print PDF" to { printPdf(file, currentName) }
        }
        if (DocumentParser.extension(currentName) == "md" && document != null) {
            items += (if (renderMarkdown) "Raw Markdown source" else "Rendered Markdown") to {
                renderMarkdown = !renderMarkdown
                prefs.edit().putBoolean("render_markdown", renderMarkdown).apply()
                renderSection()
            }
        }
        items += (if (keepScreenOn) "Allow screen sleep" else "Keep screen on") to {
            keepScreenOn = !keepScreenOn
            prefs.edit().putBoolean("keep_screen_on", keepScreenOn).apply()
            applyKeepScreenOn()
            toast(if (keepScreenOn) "Screen will stay on." else "Default screen sleep restored.")
        }
        val sections = document?.sections.orEmpty()
        if (sections.size > 1) {
            items += "Go to section · ${sectionIndex + 1} / ${sections.size}" to {
                AlertDialog.Builder(this).setTitle("Go to section")
                    .setItems(sections.map { it.title }.toTypedArray()) { _, index ->
                        sectionIndex = index; rowStart = 0; renderSection()
                    }.show()
                Unit
            }
            if (sectionIndex > 0) items += "Previous section" to { sectionIndex--; rowStart = 0; renderSection() }
            if (sectionIndex < sections.lastIndex) items += "Next section" to { sectionIndex++; rowStart = 0; renderSection() }
        }
        if (document != null) {
            items += "Text size" to {
                val sizes = arrayOf("Small · 14", "Default · 17", "Large · 20", "Extra large · 24")
                val values = floatArrayOf(14f, 17f, 20f, 24f)
                AlertDialog.Builder(this).setTitle("Text size").setSingleChoiceItems(sizes, values.indexOfFirst { it == textSizeSp }) { dialog, index ->
                    textSizeSp = values[index]; renderSection(); dialog.dismiss()
                }.setNegativeButton("Close", null).show()
                Unit
            }
        }
        items += "Preview details" to {
            error("Preview details", when {
                office != null -> "Full layout is rendered offline by LibreOffice 26.2.6.3, including page geometry, styles, images, tables, and slide/sheet layouts. Pinch to zoom and drag to pan. Fonts and advanced features can differ from Microsoft Office. This is a read-only viewer; macros are not enabled. Use Text preview for searchable extracted text."
                document != null -> document!!.notice
                else -> "PDF pages retain their original colors. PDF text search and text selection are not available in this viewer."
            })
        }
        items += "Document info" to {
            val modified = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(file.lastModified()))
            val pagesText = when {
                pdf != null -> "\nPages: ${pdf?.pageCount ?: 0}"
                office != null -> "\nPages / parts: ${office?.pageCount ?: 0}"
                document != null -> "\nSections: ${document?.sections?.size ?: 0}"
                else -> ""
            }
            error("Document info", "Name: $currentName\nSize: ${formatSize(file.length())}\nModified: $modified$pagesText\nFormat: ${DocumentParser.extension(currentName).uppercase()}")
        }
        items += "Share original" to { share(file) }
        items += "Open externally" to { external(file) }
        AlertDialog.Builder(this).setItems(items.map { it.first }.toTypedArray()) { _, index -> items[index].second() }.show()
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
            setTextColor(ink); setHintTextColor(muted); contentDescription = "Find text in document"
        }
        panel.add(input, height = dp(48))
        resultLabel = label("", 12f, muted)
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
        resultLabel = label("", 12f, muted)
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
            pages.add(button("‹") { rowStart = (rowStart - 40).coerceAtLeast(0); renderSection() }.apply { isEnabled = rowStart > 0; contentDescription = "Earlier rows" }, dp(48), dp(48))
            pages.addView(label("${rowStart + 1}–${min(rowStart + 40, section.rows.size)} / ${section.rows.size}", 12f).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f))
            pages.add(button("›") { rowStart += 40; renderSection() }.apply { isEnabled = rowStart + 40 < section.rows.size; contentDescription = "More rows" }, dp(48), dp(48))
            if (section.rows.size > 40) body.add(pages, height = dp(48))
        } else {
            val useMarkdown = DocumentParser.extension(currentName) == "md" && renderMarkdown && query.isBlank()
            val text = label("", textSizeSp).apply {
                text = if (useMarkdown) MarkdownFormatter.format(section.text.ifBlank { "No readable text in this section." })
                    else highlighted(section.text.ifBlank { "No readable text in this section." })
                setTextIsSelectable(true)
                setPadding(dp(18), dp(16), dp(18), dp(28))
                setLineSpacing(dp(4).toFloat(), 1.08f)
                setBackgroundColor(Color.BLACK)
            }
            scroll.addView(text)
        }
    }
    private fun cell(value: String, shaded: Boolean) = label("", 14f).apply {
        text = highlighted(value.take(10_000))
        setTextIsSelectable(true)
        setPadding(dp(10), dp(12), dp(10), dp(12))
        background = round(Color.BLACK, 0).apply { setStroke(dp(1), if (shaded) Color.rgb(48, 48, 56) else Color.rgb(28, 28, 32)) }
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
        // Exclude FolioDock to avoid a chooser loop when another app is requested.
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
        val name = entry.name
        val pinLabel = if (isPinned(entry)) "Unpin" else "Pin to top"
        AlertDialog.Builder(this).setTitle(name).setItems(arrayOf("Open", pinLabel, "Share original", "Remove local copy")) { _, which ->
            when (which) {
                0 -> open(file)
                1 -> { togglePinned(entry); onChanged() }
                2 -> share(file)
                3 -> AlertDialog.Builder(this).setTitle("Remove local copy?")
                    .setMessage("Only FolioDock’s copy is removed. The source document is not changed.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ ->
                        if (file.delete()) {
                            prefs.edit().remove("name_${file.name}").remove("time_${file.name}").remove("pos_${file.name}").remove(entry.pinKey).apply()
                            refreshCopiesAsync { onChanged() }
                        } else toast("Could not remove this copy.")
                    }.show()
            }
        }.show()
    }
    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "3.0"
    } catch (_: Exception) { "3.0" }
    private fun about() {
        AlertDialog.Builder(this).setTitle("FolioDock · ${appVersionName()}")
            .setMessage("An offline document reader with AMOLED-black chrome and a compact toolbar.\n\nOffice layout: LibreOffice 26.2.6.3 renders DOC / DOCX, XLS / XLSX, PPT / PPTX, OpenDocument, RTF, and related template formats, including formatting and images. Fonts, advanced charts, and complex documents may differ from Microsoft Office. Read-only; macros are disabled.\n\nPDF: native page rendering. Text / Markdown / CSV / TSV: searchable text and table previews. Optional text preview is available for modern Office files.\n\nNo network permission, tracking, ads, or cloud upload. Android backups are disabled. Imported copies stay on this device; originals remain unchanged.\n\nLibreOffice is MPL-2.0 licensed software. Corresponding engine source, notices, and original build provenance are documented in the repository's THIRD_PARTY_NOTICES.md. FolioDock is not affiliated with The Document Foundation.\n\nLimits: 80 MB import. Only 64-bit ARM and x86 Android devices are supported. Password-protected files require an external app.")
            .setNeutralButton("Licenses") { _, _ -> showLicenses() }
            .setPositiveButton("Close", null).show()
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
    private fun formatSize(bytes: Long) = if (bytes < 1024 * 1024) "${(bytes / 1024).coerceAtLeast(1)} KB" else String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1048576.0)
    private fun error(title: String, message: String) { if (!isFinishing) AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show() }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    @Deprecated("Platform back callback keeps support for Android 8+")
    override fun onBackPressed() { if (currentFile != null) showLibrary() else super.onBackPressed() }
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
