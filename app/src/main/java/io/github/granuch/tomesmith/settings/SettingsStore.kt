package io.github.granuch.tomesmith.settings

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.granuch.tomesmith.data.QuoteColor
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

enum class AppTheme { SYSTEM, LIGHT, DARK }

enum class LibraryGroup { ALL, FAVORITES, AUTHORS, SERIES, SHELVES, GENRES, STATUS }

enum class BookOrder { RECENT, ADDED, TITLE, AUTHOR }

/** How words are repeated: at most [newPerDay] new ones a day, or all of them when it is null, in turn or [mixed]. */
data class RepetitionSettings(val newPerDay: Int? = 10, val mixed: Boolean = false)

/** How the library is shown; [list] means lines instead of covers. */
data class LibraryView(val group: LibraryGroup = LibraryGroup.ALL, val order: BookOrder = BookOrder.RECENT, val list: Boolean = false)

class SettingsStore(private val store: DataStore<Preferences>) {
    /** Address of the folder with the books, or null until the user has chosen one. */
    val folder: Flow<String?> = store.data.map { it[FOLDER] }.distinctUntilChanged()

    val theme: Flow<AppTheme> = store.data.map { it.enum(THEME, AppTheme.SYSTEM) }.distinctUntilChanged()

    val text: Flow<TextSettings> = store.data.map(::readText).distinctUntilChanged()

    /** What a tap on every part of the page does, for all books. */
    val tapZones: Flow<TapZones> = store.data.map { TapZones.decode(it[TAP_ZONES]) }.distinctUntilChanged()

    suspend fun updateTapZones(change: (TapZones) -> TapZones) {
        store.edit { it[TAP_ZONES] = change(TapZones.decode(it[TAP_ZONES])).encode() }
    }

    /** The lines above and below the page, for all books. */
    val lines: Flow<PageLines> = store.data.map { PageLines.decode(it[PAGE_LINES]) }.distinctUntilChanged()

    suspend fun updateLines(change: (PageLines) -> PageLines) {
        store.edit { it[PAGE_LINES] = change(PageLines.decode(it[PAGE_LINES])).encode() }
    }

    /** A level of `BrightnessControl` while reading, or null for the brightness of the phone. It belongs to this screen, so it is not in a backup. */
    val brightness: Flow<Float?> = store.data.map { it[BRIGHTNESS] }.distinctUntilChanged()

    /** The key of the user for Google Books. A secret: it is in no backup and in no log. */
    val googleKey: Flow<String?> = store.data.map { it[GOOGLE_KEY] }.distinctUntilChanged()

    /** The app that was used last to look up a word. */
    val lookUpApp: Flow<String?> = store.data.map { it[LOOK_UP_APP] }.distinctUntilChanged()

    /** The color that a new quote gets: the one that was chosen last. */
    val quoteColor: Flow<QuoteColor> = store.data.map { it.enum(QUOTE_COLOR, QuoteColor.BLUE) }.distinctUntilChanged()

    val library: Flow<LibraryView> = store.data.map(::readLibrary).distinctUntilChanged()

    val backupFolder: Flow<String?> = store.data.map { it[BACKUP_FOLDER] }.distinctUntilChanged()

    val lastBackupAt: Flow<Long?> = store.data.map { it[LAST_BACKUP] }.distinctUntilChanged()

    /** Every book that came before this time and that only the app has is in the backup folder. */
    val booksSavedAt: Flow<Long?> = store.data.map { it[BOOKS_SAVED] }.distinctUntilChanged()

    /** The version whose news the user has seen, or with which the app came to the phone. It belongs to this phone, so it is not in a backup. */
    val seenVersion: Flow<String?> = store.data.map { it[SEEN_VERSION] }.distinctUntilChanged()

    /** The version that Android was asked to install, until it is known how that has ended. */
    val expectedVersion: Flow<String?> = store.data.map { it[EXPECTED_VERSION] }.distinctUntilChanged()

    /** Whether GitHub is asked for a new version once a day. */
    val checkUpdates: Flow<Boolean> = store.data.map { it[CHECK_UPDATES] ?: true }.distinctUntilChanged()

    /** What GitHub has told the last time, and when. It belongs to this phone, so it is not in a backup. */
    val newestVersion: Flow<String?> = store.data.map { it[NEWEST_VERSION] }.distinctUntilChanged()
    val updatesCheckedAt: Flow<Long?> = store.data.map { it[UPDATES_CHECKED] }.distinctUntilChanged()

    suspend fun setCheckUpdates(on: Boolean) {
        store.edit { it[CHECK_UPDATES] = on }
    }

    suspend fun setNewestVersion(version: String, checkedAt: Long) {
        store.edit {
            it[NEWEST_VERSION] = version
            it[UPDATES_CHECKED] = checkedAt
        }
    }

    suspend fun setSeenVersion(version: String) {
        store.edit { it[SEEN_VERSION] = version }
    }

    suspend fun setExpectedVersion(version: String?) {
        store.edit { if (version == null) it.remove(EXPECTED_VERSION) else it[EXPECTED_VERSION] = version }
    }

    suspend fun setFolder(folder: String) {
        store.edit { it[FOLDER] = folder }
    }

    suspend fun setTheme(theme: AppTheme) {
        store.edit { it[THEME] = theme.name }
    }

    suspend fun setBrightness(level: Float?) {
        store.edit { if (level == null) it.remove(BRIGHTNESS) else it[BRIGHTNESS] = level }
    }

    suspend fun setGoogleKey(key: String) {
        store.edit { if (key.isBlank()) it.remove(GOOGLE_KEY) else it[GOOGLE_KEY] = key.trim() }
    }

    suspend fun setLookUpApp(app: String) {
        store.edit { it[LOOK_UP_APP] = app }
    }

    /** Whether a word goes to the user's own list when it is looked up. */
    val keepWords: Flow<Boolean> = store.data.map { it[KEEP_WORDS] ?: true }.distinctUntilChanged()

    suspend fun setKeepWords(on: Boolean) {
        store.edit { it[KEEP_WORDS] = on }
    }

    val repetition: Flow<RepetitionSettings> = store.data.map(::readRepetition).distinctUntilChanged()

    suspend fun updateRepetition(change: (RepetitionSettings) -> RepetitionSettings) {
        store.edit {
            val new = change(readRepetition(it))
            it[NEW_WORDS] = new.newPerDay ?: ALL_NEW_WORDS
            it[REPEAT_MIXED] = new.mixed
        }
    }

    private fun readRepetition(settings: Preferences): RepetitionSettings {
        val default = RepetitionSettings()
        return RepetitionSettings(settings[NEW_WORDS].let { if (it == null) default.newPerDay else newPerDay(it) }, settings[REPEAT_MIXED] ?: default.mixed)
    }

    private fun newPerDay(stored: Int): Int? = stored.takeIf { it >= 0 }

    /** The dictionaries in the order of the user, and whether each of them is used. Their files belong to this phone, so this is not in a backup. */
    val dictionaries: Flow<Map<String, Boolean>> = store.data.map { settings ->
        settings[DICTIONARIES].orEmpty().lines().filter { it.isNotEmpty() }.associate { it.drop(1) to it.startsWith("+") }
    }.distinctUntilChanged()

    suspend fun setDictionaries(order: Map<String, Boolean>) {
        store.edit { it[DICTIONARIES] = order.entries.joinToString("\n") { (id, on) -> (if (on) "+" else "-") + id } }
    }

    suspend fun setQuoteColor(color: QuoteColor) {
        store.edit { it[QUOTE_COLOR] = color.name }
    }

    suspend fun updateLibrary(change: (LibraryView) -> LibraryView) {
        store.edit {
            val view = change(readLibrary(it))
            it[LIBRARY_GROUP] = view.group.name
            it[LIBRARY_ORDER] = view.order.name
            it[LIBRARY_LIST] = view.list
        }
    }

    private fun readLibrary(settings: Preferences): LibraryView {
        val default = LibraryView()
        return LibraryView(settings.enum(LIBRARY_GROUP, default.group), settings.enum(LIBRARY_ORDER, default.order), settings[LIBRARY_LIST] ?: default.list)
    }

    /** The time belongs to the folder: a new folder has no backup yet. */
    suspend fun setBackupFolder(folder: String) {
        store.edit {
            if (it[BACKUP_FOLDER] != folder) it.remove(LAST_BACKUP)
            it[BACKUP_FOLDER] = folder
        }
    }

    suspend fun setLastBackupAt(time: Long) {
        store.edit { it[LAST_BACKUP] = time }
    }

    suspend fun setBooksSavedAt(time: Long) {
        store.edit { it[BOOKS_SAVED] = time }
    }

    /** Changes are given as a function, so that two quick taps on "larger" are never counted as one. */
    suspend fun updateText(change: (TextSettings) -> TextSettings) {
        store.edit { writeText(it, change(readText(it)).valid()) }
    }

    private fun readText(settings: Preferences): TextSettings {
        val default = TextSettings()
        val ownFile = settings[OWN_FONT]
        return TextSettings(
            font = settings.enum(FONT, default.font),
            ownFont = ownFile?.let { OwnFont(it, settings[OWN_FONT_TITLE] ?: it) },
            size = settings[SIZE] ?: default.size,
            lineHeight = settings[LINE_HEIGHT] ?: default.lineHeight,
            margin = settings[MARGIN] ?: default.margin,
            paragraphGap = settings[PARAGRAPH_GAP] ?: default.paragraphGap,
            indent = settings[INDENT] ?: default.indent,
            thickness = settings[THICKNESS] ?: default.thickness,
            letterSpacing = settings[LETTER_SPACING] ?: default.letterSpacing,
            justify = settings[JUSTIFY] ?: default.justify,
            hyphens = settings[HYPHENS] ?: default.hyphens,
            theme = settings.enum(PAGE_THEME, default.theme),
            animation = settings[ANIMATION] ?: default.animation,
            scroll = settings[SCROLL] ?: default.scroll,
            volumeKeys = settings[VOLUME_KEYS] ?: default.volumeKeys,
            cropMargins = settings[CROP_MARGINS] ?: default.cropMargins,
            scrollPages = settings[SCROLL_PAGES] ?: default.scrollPages,
            warmth = settings[WARMTH] ?: default.warmth,
            rotation = settings.enum(ROTATION, default.rotation),
        ).valid()
    }

    private fun writeText(settings: MutablePreferences, text: TextSettings) {
        settings[FONT] = text.font.name
        text.ownFont?.let {
            settings[OWN_FONT] = it.file
            settings[OWN_FONT_TITLE] = it.title
        }
        settings[SIZE] = text.size
        settings[LINE_HEIGHT] = text.lineHeight
        settings[MARGIN] = text.margin
        settings[PARAGRAPH_GAP] = text.paragraphGap
        settings[INDENT] = text.indent
        settings[THICKNESS] = text.thickness
        settings[LETTER_SPACING] = text.letterSpacing
        settings[JUSTIFY] = text.justify
        settings[HYPHENS] = text.hyphens
        settings[PAGE_THEME] = text.theme.name
        settings[ANIMATION] = text.animation
        settings[SCROLL] = text.scroll
        settings[VOLUME_KEYS] = text.volumeKeys
        settings[CROP_MARGINS] = text.cropMargins
        settings[SCROLL_PAGES] = text.scrollPages
        settings[WARMTH] = text.warmth
        settings[ROTATION] = text.rotation.name
    }

    /** Settings that make sense on another phone. Folders and font files do not. */
    suspend fun export(): JSONObject {
        val text = text.first()
        val library = library.first()
        val repetition = repetition.first()
        return JSONObject()
            .put("libraryGroup", library.group.name)
            .put("libraryOrder", library.order.name)
            .put("libraryList", library.list)
            .put("theme", theme.first().name)
            .put("font", text.font.name)
            .put("size", text.size)
            .put("lineHeight", text.lineHeight)
            .put("margin", text.margin)
            .put("paragraphGap", text.paragraphGap)
            .put("indent", text.indent)
            .put("thickness", text.thickness)
            .put("letterSpacing", text.letterSpacing)
            .put("justify", text.justify)
            .put("hyphens", text.hyphens)
            .put("pageTheme", text.theme.name)
            .put("animation", text.animation)
            .put("scroll", text.scroll)
            .put("volumeKeys", text.volumeKeys)
            .put("cropMargins", text.cropMargins)
            .put("scrollPages", text.scrollPages)
            .put("warmth", text.warmth)
            .put("rotation", text.rotation.name)
            .put("pageLines", lines.first().encode())
            .put("tapZones", tapZones.first().encode())
            .put("keepWords", keepWords.first())
            .put("newWordsPerDay", repetition.newPerDay ?: ALL_NEW_WORDS)
            .put("repeatMixed", repetition.mixed)
            .put("checkUpdates", checkUpdates.first())
    }

    /** What is missing in [saved], for example because the backup is older, keeps its current value. */
    suspend fun import(saved: JSONObject) {
        AppTheme.entries.find { it.name == saved.optString("theme") }?.let { setTheme(it) }
        if (saved.has("keepWords")) setKeepWords(saved.getBoolean("keepWords"))
        updateRepetition { now ->
            RepetitionSettings(if (saved.has("newWordsPerDay")) newPerDay(saved.getInt("newWordsPerDay")) else now.newPerDay, saved.optBoolean("repeatMixed", now.mixed))
        }
        if (saved.has("checkUpdates")) setCheckUpdates(saved.getBoolean("checkUpdates"))
        if (saved.has("tapZones")) updateTapZones { TapZones.decode(saved.getString("tapZones")) }
        if (saved.has("pageLines")) updateLines { PageLines.decode(saved.getString("pageLines")) }
        updateLibrary { now ->
            LibraryView(
                group = LibraryGroup.entries.find { it.name == saved.optString("libraryGroup") } ?: now.group,
                order = BookOrder.entries.find { it.name == saved.optString("libraryOrder") } ?: now.order,
                list = saved.optBoolean("libraryList", now.list),
            )
        }
        updateText { now ->
            now.copy(
                font = TextFont.entries.find { it.name == saved.optString("font") } ?: now.font,
                size = saved.optInt("size", now.size),
                lineHeight = saved.optInt("lineHeight", now.lineHeight),
                margin = saved.optInt("margin", now.margin),
                paragraphGap = saved.optInt("paragraphGap", now.paragraphGap),
                indent = saved.optInt("indent", now.indent),
                thickness = saved.optInt("thickness", now.thickness),
                letterSpacing = saved.optInt("letterSpacing", now.letterSpacing),
                justify = saved.optBoolean("justify", now.justify),
                hyphens = saved.optBoolean("hyphens", now.hyphens),
                theme = PageTheme.entries.find { it.name == saved.optString("pageTheme") } ?: now.theme,
                animation = saved.optBoolean("animation", now.animation),
                scroll = saved.optBoolean("scroll", now.scroll),
                volumeKeys = saved.optBoolean("volumeKeys", now.volumeKeys),
                cropMargins = saved.optBoolean("cropMargins", now.cropMargins),
                scrollPages = saved.optBoolean("scrollPages", now.scrollPages),
                warmth = saved.optInt("warmth", now.warmth),
                rotation = PageRotation.entries.find { it.name == saved.optString("rotation") } ?: now.rotation,
            )
        }
    }

    companion object {
        private const val TAG = "SettingsStore"
        private val FOLDER = stringPreferencesKey("folder")
        private val BACKUP_FOLDER = stringPreferencesKey("backupFolder")
        private val LAST_BACKUP = longPreferencesKey("lastBackupAt")
        private val BOOKS_SAVED = longPreferencesKey("booksSavedAt")
        private val THEME = stringPreferencesKey("theme")
        private val FONT = stringPreferencesKey("font")
        private val OWN_FONT = stringPreferencesKey("ownFont")
        private val OWN_FONT_TITLE = stringPreferencesKey("ownFontTitle")
        private val SIZE = intPreferencesKey("size")
        private val LINE_HEIGHT = intPreferencesKey("lineHeight")
        private val MARGIN = intPreferencesKey("margin")
        private val PARAGRAPH_GAP = intPreferencesKey("paragraphGap")
        private val INDENT = intPreferencesKey("indent")
        private val THICKNESS = intPreferencesKey("thickness")
        private val LETTER_SPACING = intPreferencesKey("letterSpacing")
        private val JUSTIFY = booleanPreferencesKey("justify")
        private val HYPHENS = booleanPreferencesKey("hyphens")
        private val PAGE_THEME = stringPreferencesKey("pageTheme")
        private val LIBRARY_GROUP = stringPreferencesKey("libraryGroup")
        private val LIBRARY_ORDER = stringPreferencesKey("libraryOrder")
        private val LIBRARY_LIST = booleanPreferencesKey("libraryList")
        private val BRIGHTNESS = floatPreferencesKey("brightness")
        private val GOOGLE_KEY = stringPreferencesKey("googleBooksKey")
        private val LOOK_UP_APP = stringPreferencesKey("lookUpApp")
        private val QUOTE_COLOR = stringPreferencesKey("quoteColor")
        private val KEEP_WORDS = booleanPreferencesKey("keepWords")
        private val NEW_WORDS = intPreferencesKey("newWordsPerDay")
        private val REPEAT_MIXED = booleanPreferencesKey("repeatMixed")

        /** Instead of a number of new words a day: no limit. */
        private const val ALL_NEW_WORDS = -1
        private val DICTIONARIES = stringPreferencesKey("dictionaries")
        private val SEEN_VERSION = stringPreferencesKey("seenVersion")
        private val CHECK_UPDATES = booleanPreferencesKey("checkUpdates")
        private val NEWEST_VERSION = stringPreferencesKey("newestVersion")
        private val UPDATES_CHECKED = longPreferencesKey("updatesCheckedAt")
        private val EXPECTED_VERSION = stringPreferencesKey("expectedVersion")
        private val SCROLL = booleanPreferencesKey("scroll")
        private val VOLUME_KEYS = booleanPreferencesKey("volumeKeys")
        private val CROP_MARGINS = booleanPreferencesKey("cropMargins")
        private val SCROLL_PAGES = booleanPreferencesKey("scrollPages")
        private val WARMTH = intPreferencesKey("warmth")
        private val TAP_ZONES = stringPreferencesKey("tapZones")
        private val PAGE_LINES = stringPreferencesKey("pageLines")
        private val ROTATION = stringPreferencesKey("rotation")
        private val ANIMATION = booleanPreferencesKey("animation")

        /** An unknown name, for example from a newer version, counts as not set. */
        private inline fun <reified T : Enum<T>> Preferences.enum(key: Preferences.Key<String>, default: T): T =
            enumValues<T>().find { it.name == this[key] } ?: default

        /** [file] must end with `.preferences_pb`, and only one store may use it at a time. */
        fun open(file: File) = SettingsStore(
            PreferenceDataStoreFactory.create(
                // Without this a damaged file would stop the app from starting at all. The user sees
                // the loss, because the app asks for the book folder again.
                corruptionHandler = ReplaceFileCorruptionHandler {
                    Log.e(TAG, "The settings file is damaged and was reset", it)
                    emptyPreferences()
                },
                produceFile = { file },
            ),
        )
    }
}
