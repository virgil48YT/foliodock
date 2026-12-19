package app.foliodock

import android.content.Context
import android.content.SharedPreferences
import java.io.File

/**
 * Typed wrapper around app-private SharedPreferences.
 * Centralizes every key so metadata cleanup (delete copy / clear cache) is atomic.
 */
class AppPrefs(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = ThemeMode.fromId(prefs.getString(KEY_THEME, ThemeMode.DEFAULT.id))
        set(value) = prefs.edit().putString(KEY_THEME, value.id).apply()

    var accentColor: AccentColor
        get() = AccentColor.fromId(prefs.getString(KEY_ACCENT, AccentColor.BLUE.id))
        set(value) = prefs.edit().putString(KEY_ACCENT, value.id).apply()

    var nightPages: Boolean
        get() = prefs.getBoolean(KEY_NIGHT_PAGES, false)
        set(value) = prefs.edit().putBoolean(KEY_NIGHT_PAGES, value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()

    var renderMarkdown: Boolean
        get() = prefs.getBoolean(KEY_RENDER_MARKDOWN, true)
        set(value) = prefs.edit().putBoolean(KEY_RENDER_MARKDOWN, value).apply()

    var librarySort: LibrarySort
        get() = LibrarySort.values().getOrNull(prefs.getInt(KEY_LIBRARY_SORT, 0)) ?: LibrarySort.RECENT
        set(value) = prefs.edit().putInt(KEY_LIBRARY_SORT, value.ordinal).apply()

    var storageExplained: Boolean
        get() = prefs.getBoolean(KEY_STORAGE_EXPLAINED, false)
        set(value) = prefs.edit().putBoolean(KEY_STORAGE_EXPLAINED, value).apply()

    var storagePending: Boolean
        get() = prefs.getBoolean(KEY_STORAGE_PENDING, false)
        set(value) = prefs.edit().putBoolean(KEY_STORAGE_PENDING, value).apply()

    var lastOpenedFile: String?
        get() = prefs.getString(KEY_LAST_OPENED, null)
        set(value) = prefs.edit().putString(KEY_LAST_OPENED, value).apply()

    fun displayName(file: File): String = prefs.getString(nameKey(file.name), file.name) ?: file.name

    fun setDisplayName(file: File, name: String) {
        prefs.edit().putString(nameKey(file.name), name).apply()
    }

    fun lastModified(file: File): Long = prefs.getLong(timeKey(file.name), file.lastModified())

    fun recordOpened(file: File, now: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong(timeKey(file.name), now)
            .putString(KEY_LAST_OPENED, file.name)
            .apply()
    }

    fun recordImported(file: File, displayName: String, now: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(nameKey(file.name), displayName)
            .putLong(timeKey(file.name), now)
            .apply()
    }

    fun savedPosition(file: File): Int = prefs.getInt(posKey(file.name), 0).coerceAtLeast(0)

    fun savePosition(file: File, page: Int) {
        if (page >= 0) prefs.edit().putInt(posKey(file.name), page).apply()
    }

    fun pinKey(file: File, device: Boolean): String =
        if (device) "pin_dev_${file.absolutePath.hashCode()}" else "pin_${file.name}"

    fun isPinned(pinKey: String): Boolean = prefs.getBoolean(pinKey, false)

    fun togglePinned(pinKey: String): Boolean {
        val next = !isPinned(pinKey)
        prefs.edit().putBoolean(pinKey, next).apply()
        return next
    }

    fun bookmarks(file: File): List<Int> =
        prefs.getStringSet(bmKey(file.name), null)
            ?.mapNotNull { it.toIntOrNull() }?.sorted() ?: emptyList()

    fun toggleBookmark(file: File, pageIndex: Int): Boolean {
        val current = bookmarks(file).toMutableSet()
        val added = if (pageIndex in current) {
            current.remove(pageIndex); false
        } else {
            current.add(pageIndex); true
        }
        prefs.edit().putStringSet(bmKey(file.name), current.map { it.toString() }.toSet()).apply()
        return added
    }

    /** Remove all persisted metadata associated with an app-private document or preview copy. */
    fun removeFileMetadata(file: File, pinKey: String? = null) {
        prefs.edit().apply {
            remove(nameKey(file.name))
            remove(timeKey(file.name))
            remove(posKey(file.name))
            remove(bmKey(file.name))
            if (pinKey != null) remove(pinKey)
        }.apply()
    }

    companion object {
        private const val KEY_THEME = "app_theme"
        private const val KEY_ACCENT = "accent_color"
        private const val KEY_NIGHT_PAGES = "night_pages"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_RENDER_MARKDOWN = "render_markdown"
        private const val KEY_LIBRARY_SORT = "library_sort"
        private const val KEY_STORAGE_EXPLAINED = "storage_explained"
        private const val KEY_STORAGE_PENDING = "storage_pending"
        private const val KEY_LAST_OPENED = "last_opened_file"

        private fun nameKey(fileName: String) = "name_$fileName"
        private fun timeKey(fileName: String) = "time_$fileName"
        private fun posKey(fileName: String) = "pos_$fileName"
        private fun bmKey(fileName: String) = "bm_$fileName"
    }
}
