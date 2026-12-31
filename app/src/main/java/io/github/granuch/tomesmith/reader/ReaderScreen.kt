package io.github.granuch.tomesmith.reader

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.granuch.tomesmith.MainActivity
import io.github.granuch.tomesmith.R
import io.github.granuch.tomesmith.book.FoundWord
import io.github.granuch.tomesmith.book.ReadingDirection
import io.github.granuch.tomesmith.book.SearchResult
import io.github.granuch.tomesmith.book.foundWord
import io.github.granuch.tomesmith.data.QuoteColor
import io.github.granuch.tomesmith.library.ReviewEditor
import io.github.granuch.tomesmith.settings.LineItem
import io.github.granuch.tomesmith.settings.PageLines
import io.github.granuch.tomesmith.settings.TapAction
import io.github.granuch.tomesmith.settings.TapZones
import io.github.granuch.tomesmith.settings.TextSettings
import io.github.granuch.tomesmith.stats.Speed
import io.github.granuch.tomesmith.ui.ActionButton
import io.github.granuch.tomesmith.ui.PageColors
import io.github.granuch.tomesmith.ui.browse
import io.github.granuch.tomesmith.ui.isDark
import io.github.granuch.tomesmith.ui.message
import io.github.granuch.tomesmith.ui.pageText
import io.github.granuch.tomesmith.ui.pages
import io.github.granuch.tomesmith.ui.shareFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** What is shown over the page. */
private enum class Overlay { NONE, MENU, TEXT, CONTENTS, NOTES, QUOTE, SHARE, EDITOR, LOOK_UP, NOTE, SEARCH, FOUND, GO_TO, LINK, END, REVIEW, PICTURE, AUTO, LINES, ZONES }

/** How long the screen stays on without a page turn. After that the phone's own timeout applies. */
private const val SCREEN_ON_MS = 5 * 60_000L

/** As high as the bar of chapters and the line below it. */
private val BAR_HEIGHT = 50.dp

/** The book was opened at a place where [query] was found: the [nth] one that begins at [start]. */
data class Arrival(val query: String, val start: Int, val nth: Int)

@Composable
fun ReaderScreen(
    state: ReaderState,
    place: Place,
    speed: Speed?,
    look: Look,
    direction: ReadingDirection,
    arrival: Arrival?,
    @StringRes fontError: Int?,
    fonts: FontStore,
    onPage: (Page, Boolean) -> Unit,
    onRest: (Page, Boolean) -> Unit,
    onRead: (Page, Boolean) -> Unit,
    onJump: (Int) -> Unit,
    onJumpBack: () -> Int?,
    onJumpForward: () -> Int?,
    onFailure: () -> Unit,
    onPassword: (String) -> Unit,
    onText: ((TextSettings) -> TextSettings) -> Unit,
    onOwnText: (Boolean) -> Unit,
    readToday: Flow<Long>,
    onLines: ((PageLines) -> PageLines) -> Unit,
    onZones: ((TapZones) -> TapZones) -> Unit,
    onBrightness: (Float?) -> Unit,
    onDirection: (ReadingDirection) -> Unit,
    onChooseFont: () -> Unit,
    notes: BookNotes,
    actions: NoteActions,
    end: EndActions,
    onBack: () -> Unit,
) = PageColors(look.text.theme) {
    BarSigns(isDark(look.text.theme, isSystemInDarkTheme()))
    when (state) {
        ReaderState.Loading -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        is ReaderState.Failed -> Failure(state, onBack)
        is ReaderState.Locked -> PasswordScreen(state, onPassword, onBack)
        is ReaderState.Ready -> OpenedBook(state, place, speed, look, direction, arrival, fontError, fonts, onPage, onRest, onRead, onJump, onJumpBack, onJumpForward, onFailure, onText, onOwnText, readToday, onLines, onZones, onBrightness, onDirection, onChooseFont, notes, actions, end, onBack)
    }
}

@Composable
private fun Failure(state: ReaderState.Failed, onBack: () -> Unit) {
    Column(
        // The page may be dark while the rest of the app is light.
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.open_failed), style = MaterialTheme.typography.headlineMedium)
        val reason = when {
            state.error != null -> state.error.message
            state.engine -> R.string.open_failed_engine
            state.changed -> R.string.open_failed_changed
            else -> R.string.open_failed_file
        }
        Text(stringResource(reason), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ActionButton(stringResource(R.string.back_to_library), onBack, Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun OpenedBook(
    state: ReaderState.Ready,
    place: Place,
    speed: Speed?,
    look: Look,
    direction: ReadingDirection,
    arrival: Arrival?,
    @StringRes fontError: Int?,
    fonts: FontStore,
    onPage: (Page, Boolean) -> Unit,
    onRest: (Page, Boolean) -> Unit,
    onRead: (Page, Boolean) -> Unit,
    onJump: (Int) -> Unit,
    onJumpBack: () -> Int?,
    onJumpForward: () -> Int?,
    onFailure: () -> Unit,
    onText: ((TextSettings) -> TextSettings) -> Unit,
    onOwnText: (Boolean) -> Unit,
    readToday: Flow<Long>,
    onLines: ((PageLines) -> PageLines) -> Unit,
    onZones: ((TapZones) -> TapZones) -> Unit,
    onBrightness: (Float?) -> Unit,
    onDirection: (ReadingDirection) -> Unit,
    onChooseFont: () -> Unit,
    notes: BookNotes,
    actions: NoteActions,
    end: EndActions,
    onBack: () -> Unit,
) {
    val text = look.text
    val rightToLeft = direction == ReadingDirection.RIGHT_TO_LEFT
    var overlay by rememberSaveable { mutableStateOf(Overlay.NONE) }
    val resolver = LocalContext.current.contentResolver
    val brightness = remember { BrightnessControl(look.brightness, { phoneBrightness(resolver) }, onBrightness) }
    ScreenBrightness(brightness.level)
    HoldRotation(text.rotation)
    /** The name of the footnote that is shown. */
    var note by rememberSaveable { mutableStateOf("") }
    /** The picture that is shown on the whole screen. */
    var picture by rememberSaveable { mutableStateOf("") }
    /** The address of the link that was tapped in a PDF. */
    var address by rememberSaveable { mutableStateOf("") }
    val words = rememberTextFieldState(arrival?.query.orEmpty())
    val query = words.text.toString()
    // A chosen place belongs to the words it was found with.
    var chosenHit by rememberSaveable { mutableIntStateOf(-1) }
    var chosenFor by rememberSaveable { mutableStateOf("") }
    val selectedHit = if (chosenFor == query) chosenHit else -1
    val searched by produceState<SearchResult?>(null, state, query) {
        // Not after every letter of a quickly typed word.
        delay(200)
        if (state.pagesText != null) state.pagesText.find(query).collect { value = it } else value = state.text.find(query)
    }
    val found = searched?.takeIf { it.query == query }
    var pager by remember { mutableStateOf<Pager?>(null) }
    /** The page of a text, whose pages are counted by the view that lays them out. */
    var number by remember { mutableStateOf<PageNumber?>(null) }
    val jump: (Int) -> Unit = { offset ->
        onJump(offset)
        pager?.goTo(offset)
    }
    val jumpBack: () -> Unit = { onJumpBack()?.let { pager?.goTo(it) } }
    val jumpForward: () -> Unit = { onJumpForward()?.let { pager?.goTo(it) } }
    val selectHit: (Int) -> Unit = { i ->
        found?.hits?.getOrNull(i)?.let {
            chosenHit = i
            chosenFor = query
            jump(it.start)
        }
    }
    /** The found place that the book was opened with has still to be marked. */
    var arriving by rememberSaveable { mutableStateOf(arrival != null) }
    LaunchedEffect(found) {
        if (!arriving || arrival == null || found == null) return@LaunchedEffect
        val i = found.hits.indexOfFirst { it.start == arrival.start && it.nth == arrival.nth }
        if (i >= 0 && overlay == Overlay.NONE) {
            chosenHit = i
            chosenFor = query
            overlay = Overlay.FOUND
        }
        // In a PDF the places come one after another.
        if (i >= 0 || found.searched == null) arriving = false
    }
    var selection by remember { mutableStateOf<Selection?>(null) }
    BackHandler(enabled = selection != null) { pager?.clearSelection() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    /** The words that were selected when a panel was opened over them, and their place. */
    var selected by rememberSaveable { mutableStateOf("") }
    var selectedPlace by rememberSaveable(stateSaver = PlaceSaver) { mutableStateOf(QuotePlace(0, 0)) }
    /** The word that is looked up, with its sentence; null for a longer piece of the text. */
    var word by rememberSaveable(stateSaver = WordSaver) { mutableStateOf<FoundWord?>(null) }
    /** The quote that was tapped; null while a new one is made. */
    var quoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    val quote = notes.quotes.find { it.id == quoteId }
    val withSelected: ((QuotePlace, String) -> Unit) -> Unit = { action ->
        selection?.let { now ->
            scope.launch {
                action(now.place, now.words ?: state.text.text(now.range.start, now.range.end))
                pager?.clearSelection()
            }
        }
    }
    val onQuote: (Long) -> Unit = { id ->
        quoteId = id
        overlay = Overlay.QUOTE
    }
    val onSelection: (Selection?) -> Unit = { now ->
        selection = now
        if (now != null) overlay = Overlay.NONE
    }
    val onBookmark: () -> Unit = { place.page?.let { actions.toggleBookmark(it, if (state.book.pages == null) state.text else null) } }
    /** Null when there are no words, as in a comic. */
    val onSearch: (() -> Unit)? = when {
        state.book.pages == null || state.pagesText != null -> ({ overlay = Overlay.SEARCH })
        state.book.pages.isArt -> null
        else -> ({ Toast.makeText(context, R.string.pdf_words_android, Toast.LENGTH_LONG).show() })
    }
    /** What a part of the page does besides turning it and opening the menu. */
    val onTapAction: (TapAction) -> Unit = { action ->
        val chapters = state.book.content.chapters
        when (action) {
            TapAction.BOOKMARK -> onBookmark()
            TapAction.CONTENTS -> overlay = Overlay.CONTENTS
            TapAction.SEARCH -> onSearch?.invoke()
            TapAction.NEXT_CHAPTER -> chapterAfter(chapters, place, state.book.content.length)?.let(jump)
            TapAction.PREVIOUS_CHAPTER -> chapterBefore(chapters, place)?.let(jump)
            TapAction.BACK -> jumpBack()
            TapAction.NEXT_PAGE, TapAction.PREVIOUS_PAGE, TapAction.MENU, TapAction.NOTHING -> Unit
        }
    }
    /** A tap beside a menu or a panel only closes it. While found places are looked through, the pages go on turning. */
    val closeOverlay: () -> Boolean = { (overlay != Overlay.NONE && overlay != Overlay.FOUND).also { if (it) overlay = Overlay.NONE } }
    BackHandler(enabled = overlay != Overlay.NONE && overlay != Overlay.MENU) {
        // The list that led here may be the one of all books.
        if (overlay == Overlay.FOUND && query == arrival?.query) onBack() else overlay = when (overlay) {
            Overlay.FOUND -> Overlay.SEARCH
            Overlay.REVIEW -> Overlay.END
            else -> Overlay.NONE
        }
    }
    FullScreen(barsVisible = overlay == Overlay.MENU || overlay == Overlay.CONTENTS || overlay == Overlay.NOTES || overlay == Overlay.SEARCH)
    KeepScreenOn(place.page)
    var autoPercent by rememberSaveable { mutableIntStateOf(100) }
    if (overlay == Overlay.AUTO) AutoReading(pager, place.page, speed, autoPercent, state.book.pages != null, onStop = { overlay = Overlay.NONE })
    // A panel over the page or selected words come first.
    if (text.volumeKeys && overlay == Overlay.NONE && selection == null) TurnWithVolumeKeys { pager?.turn(it) }
    // While somebody tries the lines out, the page keeps its height, or it would be laid out again after every tap.
    val before = remember(overlay == Overlay.LINES) { look.lines }
    val lines = if (overlay == Overlay.LINES) before else look.lines
    val today by produceState<Long?>(null, LineItem.READ_TODAY in look.lines) { if (LineItem.READ_TODAY in look.lines) readToday.collect { value = it } }
    val values = LineValues(state, place, number, speed, today, rememberPhoneSigns())
    val bookmarked = hasBookmark(notes.bookmarks, place.page)
    val colors = MaterialTheme.colorScheme
    val style = PageStyle(css(colors.pageText), css(colors.background), css(colors.primary), text, colors.isDark)
    val pageMarks = remember(notes.quotes) { notes.quotes.mapNotNull { quote -> quote.place.letters?.let { PageMark(quote.id, quote.startOffset, it, quote.text, quote.note != null, quote.color) } } }
    val marks = remember(notes.quotes) { notes.quotes.map { QuoteMark(it.id, TextRange(it.startOffset, it.endOffset), it.note != null, it.color) } }
    val latestOnPage by rememberUpdatedState(onPage)
    val latestOnRest by rememberUpdatedState(onRest)
    val latestOnRead by rememberUpdatedState(onRead)
    val latestOnFailure by rememberUpdatedState(onFailure)
    Box(Modifier.fillMaxSize().background(colors.background)) {
        // Only the camera cutout moves the text. The system bars appear over it, so that opening the
        // menu does not lay out the pages again.
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            TopLine(lines, values, bookmarked)
            val pages = state.book.pages
            if (pages != null) {
                val pagesLook = PagesLook(colors.background.toArgb(), colors.pageText.toArgb(), text.animation, rightToLeft, colors.primary.toArgb(), text.cropMargins, colors.isDark)
                val broken = stringResource(R.string.page_broken)
                // The drawings of a comic are pages and nothing else.
                val scrolled = text.scrollPages && !pages.isArt
                key(scrolled) {
                    AndroidView(
                        factory = { context ->
                            val view = if (scrolled) FixedScrollView(context) else FixedPagerView(context)
                            view.apply {
                                this.onPage = { shown, turned -> latestOnPage(shown, turned) }
                                this.onEdgeSlide = brightness::slide
                                brokenPage = broken
                                open(pages, pagesLook, place.offset, PagesMemory(state.book.sizes))
                                pager = this
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onRelease = {
                            // The other view may be there already.
                            if (pager === it) pager = null
                            it.release()
                        },
                        update = {
                            it.onTap = closeOverlay
                            it.onCenterTap = { overlay = Overlay.MENU }
                            it.zones = look.zones
                            it.onAction = onTapAction
                            it.onQuote = onQuote
                            it.onSelection = onSelection
                            it.onEnd = { overlay = Overlay.END }
                            it.onLink = { link ->
                                overlay = Overlay.NONE
                                // A footnote on the same page is there already.
                                link.page?.let { page -> if (page != place.offset) jump(page) }
                                link.address?.let { target ->
                                    address = target
                                    overlay = Overlay.LINK
                                }
                            }
                            it.onNoWords = {
                                // Nobody expects words to select in a drawing.
                                if (!pages.isArt) Toast.makeText(context, if (pages.hasLetters) R.string.pdf_no_words else R.string.pdf_words_android, Toast.LENGTH_LONG).show()
                            }
                            it.restyle(pagesLook)
                            it.markQuotes(pageMarks)
                            it.markFound(if (overlay == Overlay.FOUND) query else "", if (overlay == Overlay.FOUND) found?.hits?.getOrNull(selectedHit)?.let { hit -> hit.start to hit.nth } else null)
                        },
                    )
                }
            } else key(text.scroll) {
                AndroidView(
                    factory = { context ->
                        val view: BookView = if (text.scroll) {
                            BookScrollView(context).apply {
                                this.onRest = { shown, moved -> latestOnRest(shown, moved) }
                                this.onRead = { piece, moved -> latestOnRead(piece, moved) }
                            }
                        } else {
                            BookPagerView(context).apply { this.onPage = { shown, turned -> latestOnPage(shown, turned) } }
                        }
                        view.apply {
                            this.onFailure = { latestOnFailure() }
                            this.onEdgeSlide = brightness::slide
                            this.onNumber = { number = it }
                            this.fonts = fonts::open
                            open(state.book, style, place.offset)
                            pager = this
                        }
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onRelease = {
                        // The other view may be there already.
                        if (pager === it) pager = null
                        it.release()
                    },
                    update = {
                        it.onTap = closeOverlay
                        it.onCenterTap = { overlay = Overlay.MENU }
                        it.zones = look.zones
                        it.onAction = onTapAction
                        it.onPicture = { held ->
                            picture = held
                            overlay = Overlay.PICTURE
                        }
                        it.onLink = { target ->
                            overlay = Overlay.NONE
                            if (target in state.book.content.notes) {
                                note = target
                                overlay = Overlay.NOTE
                            } else {
                                state.book.content.places[target]?.let(jump)
                            }
                        }
                        it.onQuote = onQuote
                        it.onSelection = onSelection
                        it.onEnd = { overlay = Overlay.END }
                        it.restyle(style)
                        it.markQuotes(marks)
                        it.mark(if (overlay == Overlay.FOUND) found?.hits.orEmpty() else emptyList(), selectedHit)
                    },
                )
            }
            Box {
                BottomLine(lines, values, rightToLeft, jumpBack)
                val over = if (lines.hasBottom && lines.chapterBar) Modifier.matchParentSize() else lifted(BAR_HEIGHT)
                if (overlay == Overlay.FOUND) {
                    FoundBar(
                        selected = selectedHit,
                        count = found?.hits?.size ?: 0,
                        onList = { overlay = Overlay.SEARCH },
                        onSelect = selectHit,
                        onClose = { overlay = Overlay.NONE },
                        modifier = over,
                    )
                }
                if (overlay == Overlay.AUTO) AutoBar(autoPercent, { autoPercent = it }, { overlay = Overlay.NONE }, over)
            }
        }
        selection?.takeIf { it.settled }?.let { now ->
            SelectionBar(
                top = now.below,
                actions = listOf(
                    PanelAction(R.drawable.ic_quote, R.string.quote) { withSelected { place, words -> actions.saveQuote(place, words, null) } },
                    PanelAction(R.drawable.ic_note, R.string.note) {
                        withSelected { place, words ->
                            selected = words
                            selectedPlace = place
                            // The same words may be a quote already.
                            quoteId = notes.quotes.find { it.place == place }?.id
                            overlay = Overlay.EDITOR
                        }
                    },
                    PanelAction(R.drawable.ic_copy, R.string.copy) { withSelected { _, words -> copy(context, words) } },
                    PanelAction(R.drawable.ic_look_up, R.string.look_up) {
                        selection?.let { now ->
                            scope.launch {
                                selected = now.words ?: state.text.text(now.range.start, now.range.end)
                                selectedPlace = now.place
                                val around = if (now.page == null) state.text.around(now.range.start, now.range.end) else pager?.aroundSelection()
                                word = around?.let { foundWord(it, state.book.content.language) }
                                overlay = Overlay.LOOK_UP
                                pager?.clearSelection()
                            }
                        }
                    },
                    PanelAction(R.drawable.ic_share, R.string.share) {
                        withSelected { place, words ->
                            selected = words
                            // The same words may be a quote already, and then they have a color.
                            quoteId = notes.quotes.find { it.place == place }?.id
                            overlay = Overlay.SHARE
                        }
                    },
                ),
                modifier = Modifier.align(if (now.below) Alignment.TopCenter else Alignment.BottomCenter),
            )
        }
        val ownFont = remember(text.ownFont) { text.ownFont?.let { fonts.ownFile(it.file) } }
        when (overlay) {
            Overlay.NONE, Overlay.FOUND, Overlay.AUTO -> Unit
            Overlay.SEARCH -> SearchPanel(
                words = words,
                result = found,
                selected = selectedHit,
                content = state.book.content,
                page = if (state.book.pages != null) R.string.page_number else null,
                onChoose = {
                    overlay = Overlay.FOUND
                    selectHit(it)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.QUOTE -> quote?.let {
                QuotePanel(
                    quote = it,
                    text = text,
                    ownFont = ownFont,
                    onColor = { color -> actions.setColor(it.id, color) },
                    onNote = { overlay = Overlay.EDITOR },
                    onCopy = {
                        overlay = Overlay.NONE
                        copy(context, it.text)
                    },
                    onShare = {
                        selected = it.text
                        overlay = Overlay.SHARE
                    },
                    onDelete = {
                        overlay = Overlay.NONE
                        actions.removeQuote(it.id)
                    },
                    onClose = { overlay = Overlay.NONE },
                )
            }
            Overlay.SHARE -> SharePanel(
                onText = {
                    overlay = Overlay.NONE
                    share(context, sharedQuote(selected, state.book.title, notes.author))
                },
                onPicture = {
                    overlay = Overlay.NONE
                    if (selected.length > LONGEST_QUOTE_PICTURE) {
                        Toast.makeText(context, R.string.share_picture_too_long, Toast.LENGTH_LONG).show()
                    } else {
                        val book = QuotedBook(notes.bookId, state.book.title, notes.author, notes.cover)
                        scope.launch { shareFile(context, R.string.picture_not_shared) { pictureFile(it, quotePicture(context, selected.trim(), book, quote?.color ?: QuoteColor.BLUE, colors)) } }
                    }
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.EDITOR -> if (quoteId == null || quote != null) {
                NoteEditor(
                    quoted = quote?.text ?: selected,
                    note = quote?.note,
                    onSave = {
                        overlay = Overlay.NONE
                        if (quote != null) actions.setNote(quote.id, it) else actions.saveQuote(selectedPlace, selected, it)
                    },
                    onClose = { overlay = Overlay.NONE },
                )
            }
            Overlay.PICTURE -> PictureViewer(state.book.pictures, picture, text.animation, onClose = { overlay = Overlay.NONE })
            Overlay.GO_TO -> PageDialog(
                page = place.offset + 1,
                count = state.book.content.length,
                onChoose = {
                    overlay = Overlay.NONE
                    if (it != place.offset + 1) jump(it - 1)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.LINK -> LinkDialog(
                address = address,
                onOpen = {
                    overlay = Overlay.NONE
                    browse(context, address)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.END -> EndPanel(end, notes.review, actions::rate, onReview = { overlay = Overlay.REVIEW }, onClose = { overlay = Overlay.NONE })
            Overlay.REVIEW -> ReviewEditor(
                title = state.book.title,
                review = notes.review?.review,
                onSave = {
                    overlay = Overlay.END
                    actions.review(it)
                },
                onClose = { overlay = Overlay.END },
            )
            Overlay.LOOK_UP -> {
                val found = word
                val language = state.book.content.language
                // Once for the word: a new one would translate again.
                val sentence = remember(found, language) {
                    found?.let { word ->
                        LookedSentence(word.sentence, word.at until word.at + word.word.length) { mark -> actions.translate(language, word.sentence, mark.first, mark.last + 1) }
                    }
                }
                LookUpPanel(
                    words = selected,
                    last = notes.lookUpApp,
                    // Only the words that were selected have a sentence around them, not a similar word that is tapped afterwards.
                    look = { actions.look(it, state.book.content.language, found.takeIf { _ -> it == selected }) },
                    onUsed = { app ->
                        actions.usedToLookUp(app)
                        if (found != null && notes.keepWords) actions.keepWord(selectedPlace, found)
                    },
                    onClose = { overlay = Overlay.NONE },
                    onFound = { entry -> if (found != null && notes.keepWords) actions.keepWord(selectedPlace, found, entry) },
                    sentence = sentence,
                    below = if (found == null) null else ({ entry ->
                        KeepWordSwitch(entry?.word ?: found.word, entry?.short != null, notes.keepWords) { on ->
                            actions.setKeepWords(on)
                            // With a dictionary of its own the word was kept as soon as it was found.
                            if (entry != null) if (on) actions.keepWord(selectedPlace, found, entry) else actions.dropWord(selectedPlace)
                        }
                    }),
                )
            }
            Overlay.NOTE -> NotePanel(
                note = state.book.content.notes[note].orEmpty(),
                text = text,
                ownFont = ownFont,
                onShow = state.book.content.places[note]?.let { place ->
                    {
                        overlay = Overlay.NONE
                        jump(place)
                    }
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.MENU -> {
                Menu(
                    title = state.book.title,
                    bookmarked = bookmarked,
                    onBookmark = onBookmark,
                    onSearch = onSearch,
                    onText = { overlay = Overlay.TEXT },
                    onBack = onBack,
                )
                MenuBottom(
                    state = state,
                    place = place,
                    number = number,
                    rightToLeft = rightToLeft,
                    onJump = jump,
                    onJumpBack = jumpBack,
                    onJumpForward = jumpForward,
                    onContents = { overlay = Overlay.CONTENTS },
                    onNotes = { overlay = Overlay.NOTES },
                    onAuto = {
                        autoPercent = 100
                        overlay = Overlay.AUTO
                    },
                    onPage = { overlay = Overlay.GO_TO },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            Overlay.CONTENTS, Overlay.NOTES -> ContentsPanel(
                first = when {
                    overlay == Overlay.CONTENTS -> ContentsTab.CHAPTERS
                    notes.quotes.isEmpty() -> ContentsTab.BOOKMARKS
                    else -> ContentsTab.QUOTES
                },
                book = state.book,
                offset = place.offset,
                notes = notes,
                actions = actions,
                onChoose = {
                    overlay = Overlay.NONE
                    jump(it)
                },
                onClose = { overlay = Overlay.NONE },
            )
            Overlay.ZONES -> ZonesEditor(look.zones, rightToLeft, onZones, onClose = { overlay = Overlay.NONE })
            Overlay.LINES -> LinesEditor(look.lines, values, rightToLeft, onLines, onClose = { overlay = Overlay.NONE })
            Overlay.TEXT -> TextPanel(text, rightToLeft.takeIf { state.book.pages != null }, state.book.pages?.isArt == false, onDirection, ownFont, fontError, look.own, onOwnText, onText, onChooseFont, { overlay = Overlay.LINES }, { overlay = Overlay.ZONES }, brightness, Modifier.align(Alignment.BottomCenter))
        }
        lightFilter(text.warmth, brightness.level)?.let { LightFilter(it, Modifier.matchParentSize()) }
        // Far enough from the edge that the finger does not cover it, and above the filter: it shows the way back from the dark.
        if (brightness.isSliding) BrightnessMeter(brightness.level ?: 0f, Modifier.align(Alignment.CenterStart).padding(start = 88.dp))
    }
}

@Composable
private fun FullScreen(barsVisible: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(controller, barsVisible) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (barsVisible) controller.show(WindowInsetsCompat.Type.systemBars()) else controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { }
    }
    DisposableEffect(controller) {
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** The clock and the buttons of the phone. The page, and the screen for a password, may be dark while the rest of the app is light. */
@Composable
private fun BarSigns(darkPage: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(controller, darkPage) {
        val before = controller.isAppearanceLightStatusBars
        controller.isAppearanceLightStatusBars = !darkPage
        controller.isAppearanceLightNavigationBars = !darkPage
        onDispose {
            controller.isAppearanceLightStatusBars = before
            controller.isAppearanceLightNavigationBars = before
        }
    }
}

@Composable
private fun TurnWithVolumeKeys(onTurn: (Int) -> Unit) {
    val keys = (LocalActivity.current as? MainActivity)?.volumeKeys ?: return
    val turn by rememberUpdatedState(onTurn)
    DisposableEffect(keys) {
        val mine: (Int) -> Unit = { turn(it) }
        keys.onTurn = mine
        // When another book is opened over this one, its page may be there before this one is gone.
        onDispose { if (keys.onTurn === mine) keys.onTurn = null }
    }
}

/** Reading a page can take longer than the screen timeout of the phone. */
@Composable
private fun KeepScreenOn(page: Page?) {
    val view = LocalView.current
    LaunchedEffect(view, page) {
        view.keepScreenOn = true
        delay(SCREEN_ON_MS)
        view.keepScreenOn = false
    }
    DisposableEffect(view) {
        onDispose { view.keepScreenOn = false }
    }
}

private val WordSaver = listSaver<FoundWord?, Any>(
    save = { word -> word?.let { listOf(it.word, it.sentence, it.at) }.orEmpty() },
    restore = { if (it.isEmpty()) null else FoundWord(it[0] as String, it[1] as String, it[2] as Int) },
)

private val PlaceSaver = listSaver<QuotePlace, Int>(
    save = { listOf(it.start, it.end) + it.letters?.let { letters -> listOf(letters.start, letters.end) }.orEmpty() },
    restore = { QuotePlace(it[0], it[1], if (it.size > 2) TextRange(it[2], it[3]) else null) },
)

private fun css(color: Color): String = "#%06x".format(color.toArgb() and 0xFFFFFF)
