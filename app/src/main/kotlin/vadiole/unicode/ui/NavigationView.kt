package vadiole.unicode.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.Toast
import android.window.BackEvent
import androidx.annotation.RequiresApi
import androidx.core.view.doOnLayout
import androidx.core.view.doOnPreDraw
import vadiole.unicode.ui.common.LiveStatus
import vadiole.unicode.ui.common.StatusHost
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.hypot
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp.Companion.favoriteRepository
import vadiole.unicode.UnicodeApp.Companion.fontRepository
import vadiole.unicode.UnicodeApp.Companion.recentRepository
import vadiole.unicode.UnicodeApp.Companion.unicodeStorage
import vadiole.unicode.UnicodeApp.Companion.userConfig
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.config.FavoriteRepository
import vadiole.unicode.data.config.FontMessage
import vadiole.unicode.data.config.OpenedFile
import vadiole.unicode.data.config.FontRepository
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SpringAnimator
import vadiole.unicode.ui.common.TableReveal
import vadiole.unicode.ui.common.animatorsEnabled
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.isRtl
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.details.DetailsSheet
import vadiole.unicode.ui.favorites.FavoritesScreen
import androidx.core.view.isVisible
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService
import vadiole.unicode.ui.settings.AboutScreen
import vadiole.unicode.ui.settings.AdvancedScreen
import vadiole.unicode.ui.settings.KeyboardSetupScreen
import vadiole.unicode.ui.settings.SettingsScreen
import vadiole.unicode.ui.table.FavoriteLandingView
import vadiole.unicode.ui.table.TableController
import vadiole.unicode.ui.table.TableScreen
import vadiole.unicode.ui.table.dock.DockController
import vadiole.unicode.ui.table.dock.FlyOverlay
import vadiole.unicode.ui.table.search.SearchController

class NavigationView(context: Context) : FrameLayout(context), StatusHost {
    private val scaledTouchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val scaledMinimumFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val openAnimation = SpringAnimator(
        SPRING_STIFFNESS,
        onUpdate = { translationY ->
            detailsSheet?.let { sheet ->
                sheet.translationY = translationY
                updateDimBackground(translationY, sheet.measuredHeight)
            }
        },
        onEnd = { updateBackEnabled() },
    )
    private val scaleAnimation = SpringAnimator(
        SPRING_STIFFNESS,
        minVisibleChange = 0.002f,
        value = 1f,
        onUpdate = { scale ->
            detailsSheet?.let { sheet ->
                sheet.scaleX = scale
                sheet.scaleY = scale
            }
        },
    )
    private var isDetailsOpenOrOpening = false
    private var isBackGestureInProgress = false
    private var isNavBackInProgress = false
    private var isSearchBackInProgress = false
    private var isGestureIgnored = false
    private var isPointerDown = false
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var holdPick = HOLD_PICK_NONE
    private var holdPickX = 0f
    private var holdPickY = 0f
    private var holdPointer = MotionEvent.INVALID_POINTER_ID

    companion object {
        private const val HOLD_PICK_NONE = 0
        private const val HOLD_PICK_STARTED = 1
        private const val HOLD_PICK_WAITING = 2
        private const val HOLD_PICK_ACTIVE = 3
        private const val HOLD_PICK_DONE = 4
        private const val SPRING_STIFFNESS = 600f
        private const val MAX_DIM = 0.6f
        private const val FAVORITE_FADE_FROM = 0.85f
        private const val BACK_GESTURE_SCALE_FACTOR = 0.1f
        private const val BACK_GESTURE_TRANSLATION_FACTOR = 0.1f
        private const val SCREEN_SETTINGS = 1
        private const val SCREEN_ABOUT = 2
        private const val SCREEN_KEYBOARD = 3
        private const val SCREEN_FAVORITES = 4
        private const val SCREEN_ADVANCED = 5
        private const val START_WATCH = 5000L
        const val REQUEST_FONT = 1
        private const val DOWNLOADS_AUTHORITY = "com.android.providers.downloads.documents"
        private const val DOWNLOADS_ROOT = "downloads"
        private val FONT_MIME_TYPES = arrayOf(
            "font/*",
            "application/zip",
            "application/x-zip-compressed",
            "application/x-zip",
            "application/font-ttf",
            "application/font-otf",
            "application/x-font",
            "application/force-download",
            "application/download",
            "application/x-font-ttf",
            "application/x-font-otf",
            "application/x-font-truetype",
            "application/x-font-opentype",
            "application/font-sfnt",
            "application/vnd.ms-opentype",
            "application/octet-stream",
        )
    }
    private var touchDownX = -1f
    private var touchDownY = -1f
    private var touchDownTranslationY = -1f
    private var velocityTracker: VelocityTracker = VelocityTracker.obtain()
    private val maxOverdragY = 80f.dp(context)
    private var pendingCodePoint = CodePoint(-1)
    private var pendingCharSkipAnimation = false
    private val tableController = TableController(unicodeStorage, userConfig, fontRepository)
    private val searchController = SearchController(unicodeStorage, recentRepository, shown = tableController.shown)
    private val dockController = DockController(userConfig)
    private val tableDelegate = object : TableScreen.Delegate {
        override fun onShowDetails(codePoint: CodePoint, held: Boolean) {
            recentRepository.record(codePoint)
            showDetailsBottomSheet(codePoint)
            if (held && isPointerDown && detailsSheet != null) {
                holdPick = HOLD_PICK_STARTED
                holdPickX = lastRawX
                holdPickY = lastRawY
            }
        }

        override fun onItemAdded(codePoint: CodePoint) = recentRepository.record(codePoint)
        override fun onSearchShown() = updateBackEnabled()
        override fun onSearchHidden() = updateBackEnabled()
        override fun onSettingsClick() = showSettings()
        override fun onShowFavorites() = showFavorites()
    }
    private val tableScreen = TableScreen(context, tableController, searchController, dockController, tableDelegate)
    private val screenContainer = FrameLayout(context)
    private val nav = Nav(screenContainer)
    private val revealDelegate = object : TableReveal.Delegate {
        override fun onTableRevealStarted(onCancel: () -> Unit) = nav.peekRoot(onCancel)
        override fun onTableRevealEnded() = nav.endPeek()
    }
    private val settingsDelegate = object : SettingsScreen.Delegate, TableReveal.Delegate by revealDelegate {
        override fun onBack() = hideSettings()
        override fun onDockEnabledChanged() = applyDockEnabled()
        override fun onCharacterScaleChanged(value: Float) = tableScreen.setCharacterScale(value)
        override fun onCharacterScaleAdjusting(adjusting: Boolean) = tableScreen.setCharacterScaleAdjusting(adjusting)
        override fun onEnlargeSmallCharsChanged(enabled: Boolean) = tableScreen.setEnlargeSmallChars(enabled)
        override fun onAddFont() = openFontPicker()
        override fun onAdvanced() = showAdvanced()
        override fun onAbout() = showAbout()
        override fun onKeyboard() = showKeyboardSetup()
    }
    private val advancedDelegate = object : AdvancedScreen.Delegate, TableReveal.Delegate by revealDelegate {
        override fun onBack() = hideSettings()
        override fun onSearchEnabledChanged() = tableScreen.setSearchEnabled(userConfig.searchEnabled)
        override fun onBlockPickerEnabledChanged() = tableScreen.setBlockPickerEnabled(userConfig.blockPickerEnabled)
        override fun onFavoritesEnabledChanged() = applyFavoritesEnabled()
        override fun onFavoritesInTableChanged() = tableScreen.setFavoritesInTable(userConfig.favoritesInTable)
        override fun onFastScrollEnabledChanged() = tableScreen.setFastScrollEnabled(userConfig.fastScrollEnabled)
        override fun onTableZoomEnabledChanged() = tableScreen.setTableZoomEnabled(userConfig.tableZoomEnabled)
        override fun onBlockDividersEnabledChanged() = tableScreen.setBlockDividersEnabled(userConfig.blockDividersEnabled)
        override fun onZoomStepChanged(step: Int) = tableScreen.setZoomStep(step)
        override fun onCharacterScaleChanged(value: Float) = tableScreen.setCharacterScale(value)
        override fun onCharacterScaleAdjusting(adjusting: Boolean) = tableScreen.setCharacterScaleAdjusting(adjusting)
        override fun onShowUnsupportedCharsChanged() = tableScreen.reloadChars()
        override fun onTapCopiesChanged() = applyDockEnabled()
        override fun onKeyboardEnabledChanged() = UnicodeKeyboardService.setAvailable(context, userConfig.keyboardEnabled)
    }
    private val dimView = View(context).apply {
        layoutParams = frameParams(matchParent, matchParent)
        visibility = GONE
    }
    private val detailsDelegate = object : DetailsSheet.Delegate {
        override fun findInTable(codePoint: CodePoint) {
            hideDetailsBottomSheet()
            tableScreen.hideSearch()
            tableScreen.scrollToChar(codePoint)
            updateBackEnabled()
        }

        override fun isInTable(codePoint: CodePoint) = tableController.isInTable(codePoint)

        override fun addToDock(codePoint: CodePoint, source: View, centerX: Float, centerY: Float, glyphSize: Float): Boolean {
            if (!isDetailsOpenOrOpening) return false
            val flies = animatorsEnabled && nav.current() === tableScreen
            if (flies) {
                tableScreen.flyToDockFromSheet(codePoint, source, centerX, centerY, glyphSize)
            } else {
                tableScreen.addToDock(codePoint)
            }
            hideDetailsBottomSheet()
            return flies
        }

        override fun onFavoriteAdded(
            source: View,
            centerX: Float,
            centerY: Float,
            glyphSize: Float,
            label: String,
            isAbbreviation: Boolean,
            key: String,
        ): Boolean {
            val sheet = detailsSheet ?: return false
            if (nav.current() !== tableScreen || !tableScreen.favoritesRect(favoriteRect)) return false
            sheet.getLocationInWindow(favoriteLocation)
            sheetRect.set(favoriteLocation[0], favoriteLocation[1], favoriteLocation[0] + sheet.width, favoriteLocation[1] + sheet.height)
            if (Rect.intersects(favoriteRect, sheetRect)) return false
            if (!animatorsEnabled) {
                tableScreen.favoriteTick()
                return false
            }
            favoritesOverlay.launch(
                label = label,
                isAbbreviation = isAbbreviation,
                face = faceFor(key),
                source = source,
                centerX = centerX,
                centerY = centerY,
                glyphSize = glyphSize,
                slotLeft = 0f,
                slotRight = 0f,
                end = 0,
                key = key,
            )
            return true
        }

        override fun faceFor(text: String) = tableController.faceFor(text)
    }
    var detailsSheet: DetailsSheet? = null
    private val favoriteTarget = FloatArray(2)
    private val favoriteLocation = IntArray(2)
    private val favoriteRect = Rect()
    private val sheetRect = Rect()
    private val favoritesFlyDelegate = object : FlyOverlay.Delegate {
        override fun getSlotCenter(slotLeft: Float, slotRight: Float, out: FloatArray) {
            if (tableScreen.favoritesTarget(favoriteLocation)) {
                favoriteTarget[0] = favoriteLocation[0].toFloat()
                favoriteTarget[1] = favoriteLocation[1].toFloat()
            }
            out[0] = favoriteTarget[0]
            out[1] = favoriteTarget[1]
        }

        override fun onLanded(end: Int, key: String) = onFavoriteLanded(key)
    }
    private val favoritesOverlay = FlyOverlay(
        context, favoritesFlyDelegate, endGlyphSize = 12f.dp(context), fadeOutFrom = FAVORITE_FADE_FROM,
    )
    private val favoriteLandingView = FavoriteLandingView(context) {
        if (dimView.isVisible) dimView.alpha / MAX_DIM else 0f
    }
    private val status = LiveStatus(context)
    private val favoritesListener = FavoriteRepository.Listener {
        favoritesOverlay.dismiss { favoriteRepository.indexOf(it) < 0 }
    }

    private var appliedFaces: CharFaces? = tableController.faces
    private var wereFacesPreviewed = false
    private val fontsListener = object : FontRepository.Listener {
        override fun onFacesChanged() = applyFonts()
        override fun onFontMessage() = showFontMessage()
        override fun onNoFonts() = offerOtherApps()
    }
    private var importScreen: SettingsScreen? = null
    private val markFontsStarted = Runnable { fontRepository.onScreenStarted() }

    init {
        fontRepository.onScreenStarting()
        clipChildren = false
        isMotionEventSplittingEnabled = false
        addView(screenContainer, frameParams(matchParent, matchParent))
        addView(status, frameParams(1, 1))
        nav.setRoot(tableScreen)
        tableScreen.setDockEnabled(userConfig.dockEnabled)

        post {
            detailsSheet = DetailsSheet(context, detailsDelegate).also { detailsSheet ->
                addView(dimView)
                addView(detailsSheet)
                addView(tableScreen.sheetFlyOverlay, frameParams(matchParent, matchParent))
                addView(favoritesOverlay, frameParams(matchParent, matchParent))
                addView(favoriteLandingView, frameParams(matchParent, matchParent))
                detailsSheet.setDockEnabled(userConfig.dockEnabled)
                detailsSheet.setFavoritesEnabled(userConfig.favoritesEnabled)
                detailsSheet.doOnLayout {
                    if (!isDetailsOpenOrOpening) it.translationY = it.measuredHeight.toFloat()
                }
            }
            requestApplyInsets()
            if (pendingCodePoint.value >= 0) {
                showDetailsBottomSheet(pendingCodePoint, skipAnimation = pendingCharSkipAnimation)
            }
            dimView.setBackgroundColor(this.context.getColor(R.color.dialogDim))
        }

    }

    fun showDetailsBottomSheet(codePoint: CodePoint = CodePoint(-1), withVelocity: Float = 0f, skipAnimation: Boolean = false) {
        val detailsSheet = detailsSheet
        if (detailsSheet != null) {
            endSheetFlight()
            resetBackGestureState(detailsSheet)
            if (codePoint.value >= 0) {
                detailsSheet.bind(codePoint = codePoint, abbreviations = tableController.abbreviations)
            }
            dimView.visibility = VISIBLE
            isDetailsOpenOrOpening = true
            if (skipAnimation) {
                openAnimation.cancel()
                detailsSheet.translationY = 0f
                doOnLayout {
                    updateDimBackground(0f, detailsSheet.measuredHeight)
                }
            } else {
                startSpringAnimation(
                    view = detailsSheet,
                    toPosition = 0,
                    startVelocity = withVelocity,
                )
            }
        } else {
            pendingCodePoint = codePoint
            pendingCharSkipAnimation = skipAnimation
        }
        updateBackEnabled()
    }

    fun hideDetailsBottomSheet(withVelocity: Float = 0f) {
        if (!isDetailsOpenOrOpening) return
        val detailsSheet = detailsSheet ?: return
        isDetailsOpenOrOpening = false
        updateBackEnabled()
        startSpringAnimation(detailsSheet, detailsSheet.measuredHeight, withVelocity)
    }

    private fun applyDockEnabled() {
        val enabled = userConfig.dockEnabled
        tableScreen.setDockEnabled(enabled)
        val sheet = detailsSheet ?: return
        sheet.setDockEnabled(enabled)
        settleClosedSheet(sheet)
    }

    private fun applyFavoritesEnabled() {
        val enabled = userConfig.favoritesEnabled
        tableScreen.setFavoritesEnabled(enabled)
        val sheet = detailsSheet ?: return
        sheet.setFavoritesEnabled(enabled)
        settleClosedSheet(sheet)
    }

    private fun settleClosedSheet(sheet: DetailsSheet) {
        if (!isDetailsOpenOrOpening) sheet.doOnLayout { it.translationY = it.measuredHeight.toFloat() }
    }

    override fun announce(text: CharSequence) = status.say(text)

    fun saveState() {
        tableScreen.saveState()
        fontRepository.onScreenStarted()
    }

    private fun applyFonts() {
        val faces = fontRepository.faces
        val isPreview = fontRepository.isPreview
        if (faces === appliedFaces && !wereFacesPreviewed) return
        appliedFaces = faces
        wereFacesPreviewed = isPreview
        tableScreen.applyFonts(faces, isPreview) {
            detailsSheet?.refreshFace()
            for (screen in nav.screens()) if (screen is FavoritesScreen) screen.refreshFaces()
        }
    }

    private fun openFontPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, FONT_MIME_TYPES)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        if (Build.VERSION.SDK_INT >= 26) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(DOWNLOADS_AUTHORITY, DOWNLOADS_ROOT))
        try {
            (context as Activity).startActivityForResult(intent, REQUEST_FONT)
        } catch (e: ActivityNotFoundException) {
            fontRepository.show(FontMessage(R.string.fonts_error_picker))
        }
    }

    private fun showFontMessage() {
        val message = fontRepository.takeMessage() ?: return
        val text = message.text(context)
        val settings = nav.current() as? SettingsScreen
        if (settings != null) settings.showMessage(text) else Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    fun importFonts(uris: List<Uri>, opened: OpenedFile?, isColdStart: Boolean) {
        hideDetailsBottomSheet()
        val open = nav.screens().lastOrNull { it is SettingsScreen } as? SettingsScreen
        importScreen = null
        val settings = when {
            open == null -> SettingsScreen(context, userConfig, settingsDelegate).also {
                pushScreen(it, animate = !isColdStart)
                importScreen = it
            }
            open !== nav.current() -> open.also {
                dismissFlights()
                nav.popTo(it)
                updateBackEnabled()
            }
            else -> open
        }
        settings.revealFonts()
        fontRepository.import(uris, opened)
    }

    private fun offerOtherApps() {
        val file = fontRepository.takeNoFonts() ?: return
        Toast.makeText(context, R.string.fonts_error_no_fonts, Toast.LENGTH_LONG).show()
        val pushed = importScreen
        importScreen = null
        if (pushed != null && pushed === nav.current()) {
            nav.pop()
            updateBackEnabled()
        }
        (context as? UnicodeActivity)?.offerOtherApps(file)
    }

    fun screenStack(): IntArray = nav.screens().mapNotNull(::screenId).toIntArray()

    fun screenStates(): ArrayList<Bundle> = nav.screens().filter { screenId(it) != null }.mapTo(ArrayList()) { screen ->
        Bundle().also(screen::saveScreenState)
    }

    private fun screenId(screen: Screen): Int? = when (screen) {
        is SettingsScreen -> SCREEN_SETTINGS
        is AboutScreen -> SCREEN_ABOUT
        is AdvancedScreen -> SCREEN_ADVANCED
        is KeyboardSetupScreen -> SCREEN_KEYBOARD
        is FavoritesScreen -> SCREEN_FAVORITES
        else -> null
    }

    fun restoreScreenStack(screens: IntArray, states: List<Bundle>?) {
        for ((index, screen) in screens.withIndex()) {
            when (screen) {
                SCREEN_SETTINGS -> showSettings(animate = false)
                SCREEN_ABOUT -> showAbout(animate = false)
                SCREEN_KEYBOARD -> if (hasKeyboardSetup) showKeyboardSetup(animate = false) else continue
                SCREEN_FAVORITES -> if (userConfig.favoritesEnabled) showFavorites(animate = false) else continue
                SCREEN_ADVANCED -> showAdvanced(animate = false)
                else -> continue
            }
            states?.getOrNull(index)?.let { nav.current()?.restoreScreenState(it) }
        }
    }

    fun onUnhandledKey(event: KeyEvent) = !isBackEnabled && tableScreen.onZoomKey(event)

    private fun showSettings(animate: Boolean = true) {
        if (nav.current() is SettingsScreen) return
        pushScreen(SettingsScreen(context, userConfig, settingsDelegate), animate)
    }

    private fun showAdvanced(animate: Boolean = true) {
        pushScreen(AdvancedScreen(context, userConfig, advancedDelegate), animate)
    }

    private fun showAbout(animate: Boolean = true) {
        pushScreen(AboutScreen(context) { hideSettings() }, animate)
    }

    private val hasKeyboardSetup: Boolean
        get() = userConfig.keyboardEnabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.O

    fun showKeyboardSetup(animate: Boolean = true) {
        if (!hasKeyboardSetup || nav.current() is KeyboardSetupScreen) return
        hideDetailsBottomSheet()
        pushScreen(keyboardSetupScreen(), animate)
    }

    fun showFavorites(animate: Boolean = true) {
        if (!userConfig.favoritesEnabled || nav.current() is FavoritesScreen) return
        hideDetailsBottomSheet()
        pushScreen(favoritesScreen(), animate)
    }

    fun showFromKeyboard(favorites: Boolean) {
        if (favorites && !userConfig.favoritesEnabled || !favorites && !hasKeyboardSetup) return
        val open = nav.screens().lastOrNull { if (favorites) it is FavoritesScreen else it is KeyboardSetupScreen }
        if (open != null && open === nav.current()) return
        hideDetailsBottomSheet()
        if (open != null) {
            dismissFlights()
            nav.popTo(open)
            updateBackEnabled()
        } else {
            pushScreen(if (favorites) favoritesScreen() else keyboardSetupScreen(), animate = true, overRoot = true)
        }
    }

    private fun keyboardSetupScreen(): KeyboardSetupScreen {
        UnicodeKeyboardService.enable(context)
        return KeyboardSetupScreen(context, { nav.isBackInProgress }) { hideSettings() }
    }

    private fun favoritesScreen() = FavoritesScreen(context, favoriteRepository, userConfig, { tableController.abbreviations }, tableController::faceFor) { hideSettings() }

    private fun onFavoriteLanded(key: String) {
        if (favoriteRepository.indexOf(key) < 0 || nav.current() !== tableScreen) return
        if (!tableScreen.onFavoriteLanded(favoriteLocation)) return
        if (favoriteLandingView.icon == null) favoriteLandingView.icon = tableScreen.favoritesIcon()
        favoriteLandingView.pop(favoriteLocation[0], favoriteLocation[1])
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        favoriteRepository.addListener(favoritesListener)
        fontRepository.addListener(fontsListener)
        if (appliedFaces !== fontRepository.faces) applyFonts()
        post(::showFontMessage)
        post(::offerOtherApps)
        if (appliedFaces != null) doOnPreDraw { postDelayed(markFontsStarted, START_WATCH) }
    }

    override fun onDetachedFromWindow() {
        favoriteRepository.removeListener(favoritesListener)
        fontRepository.removeListener(fontsListener)
        if ((context as? Activity)?.isFinishing == true) fontRepository.forgetOpenedFiles()
        removeCallbacks(markFontsStarted)
        super.onDetachedFromWindow()
    }

    private fun endSheetFlight() {
        tableScreen.dismissSheetFlight()
        detailsSheet?.showGlyph()
    }

    private fun dismissFlights() {
        endSheetFlight()
        favoritesOverlay.dismiss { true }
        favoriteLandingView.fade()
    }

    private fun pushScreen(screen: Screen, animate: Boolean, overRoot: Boolean = false) {
        dismissFlights()
        nav.push(screen, animate, overRoot)
        screen.requestApplyInsets()
        updateBackEnabled()
    }

    private fun hideSettings() {
        isNavBackInProgress = false
        tableScreen.setSearchAtTop(userConfig.searchAtTop)
        tableScreen.refreshRecents()
        nav.pop()
        updateBackEnabled()
    }

    private fun startSpringAnimation(view: View, toPosition: Int, startVelocity: Float) {
        openAnimation.cancel()
        openAnimation.value = view.translationY
        openAnimation.velocity = startVelocity
        openAnimation.animateTo(toPosition.toFloat())
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        lastRawX = event.rawX
        lastRawY = event.rawY
        if (action == MotionEvent.ACTION_DOWN) {
            isPointerDown = true
            holdPick = HOLD_PICK_NONE
            holdPointer = event.getPointerId(0)
        }
        val isEnd = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (isEnd) isPointerDown = false
        if (holdPick == HOLD_PICK_NONE) return super.dispatchTouchEvent(event)
        pickHeld(event, isEnd)
        return true
    }

    private fun pickHeld(event: MotionEvent, isEnd: Boolean) {
        val sheet = detailsSheet
        if (holdPick == HOLD_PICK_STARTED) {
            holdPick = HOLD_PICK_WAITING
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        val pointer = event.findPointerIndex(holdPointer)
        val isLifted = event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == pointer
        if (sheet == null || !isDetailsOpenOrOpening || pointer < 0 || isLifted) {
            sheet?.endPick(commit = false)
            holdPick = if (isEnd) HOLD_PICK_NONE else HOLD_PICK_DONE
            return
        }
        val rawX = event.rawX - event.x + event.getX(pointer)
        val rawY = event.rawY - event.y + event.getY(pointer)
        if (holdPick == HOLD_PICK_WAITING && hypot(rawX - holdPickX, rawY - holdPickY) > scaledTouchSlop) holdPick = HOLD_PICK_ACTIVE
        if (holdPick == HOLD_PICK_ACTIVE) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> sheet.pick(rawX, rawY)
                MotionEvent.ACTION_UP -> {
                    sheet.pick(rawX, rawY)
                    sheet.endPick(commit = true)
                }

                MotionEvent.ACTION_CANCEL -> sheet.endPick(commit = false)
            }
        }
        if (isEnd) holdPick = HOLD_PICK_NONE
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (isBackGestureInProgress) return false
        val content = detailsSheet ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) isGestureIgnored = !isDetailsOpenOrOpening && !openAnimation.isRunning
        if (isGestureIgnored) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.rawX
                touchDownY = event.rawY
                touchDownTranslationY = content.translationY
                val isTouchOutside = event.rawY < content.top + content.translationY
                if (isTouchOutside) {
                    return isDetailsOpenOrOpening
                } else {
                    if (openAnimation.isRunning) {
                        openAnimation.cancel()
                        endSheetFlight()
                        isDetailsOpenOrOpening = true
                        return true
                    }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val isTouchOutside = event.rawY < content.top + content.translationY
                if (isTouchOutside) {
                    return isDetailsOpenOrOpening
                }
                val dX = event.rawX - touchDownX
                val dY = event.rawY - touchDownY

                val dTotal = hypot(dX, dY)
                if (dTotal > scaledTouchSlop) {
                    touchDownX = event.rawX
                    touchDownY = event.rawY
                    touchDownTranslationY = content.translationY
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isBackGestureInProgress) return false
        val content = detailsSheet ?: return false
        val deltaY = event.rawY - touchDownY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val isTouchOutside = event.rawY < content.top + content.translationY
                if (isTouchOutside) hideDetailsBottomSheet()
            }

            MotionEvent.ACTION_MOVE -> {
                if (isDetailsOpenOrOpening) {
                    val needOverdrag = content.translationY + deltaY < 0
                    content.translationY = if (needOverdrag) {
                        val realOverdrag = touchDownTranslationY + deltaY
                        -normalizeOverdrag(-realOverdrag, maxOverdragY)
                    } else {
                        touchDownTranslationY + deltaY
                    }
                    updateDimBackground(content.translationY, content.measuredHeight)
                    velocityTracker.addMovement(event)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDetailsOpenOrOpening) {
                    val pointerId: Int = event.getPointerId(event.actionIndex)
                    velocityTracker.computeCurrentVelocity(1000)
                    val velocity = velocityTracker.getYVelocity(pointerId)
                    if (abs(velocity) > scaledMinimumFlingVelocity) {
                        if (velocity > 0) {
                            hideDetailsBottomSheet(withVelocity = velocity)
                        } else {
                            val isOverdrag = content.translationY < 0
                            showDetailsBottomSheet(withVelocity = if (isOverdrag) 0f else velocity)
                        }
                    } else {
                        if (content.translationY > content.measuredHeight * 0.5f) {
                            hideDetailsBottomSheet()
                        } else {
                            showDetailsBottomSheet()
                        }
                    }
                }
                velocityTracker.clear()
            }
        }
        return true
    }

    private fun updateDimBackground(translationY: Float, height: Int) {
        if (height <= 0) return
        val percentDone = ((height - translationY) / height * MAX_DIM).coerceIn(0f, MAX_DIM)
        dimView.alpha = percentDone
        dimView.isVisible = percentDone > 0
    }

    private fun normalizeOverdrag(dy: Float, max: Float): Float {
        return (2 * max * atan(0.5 * PI * dy / max) / PI).toFloat()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        detailsSheet?.onApplyWindowInsets(insets)
        return super.onApplyWindowInsets(insets)
    }

    var isBackEnabled = false
        private set
    var onBackEnabledChanged: ((Boolean) -> Unit)? = null

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun onBackStarted(backEvent: BackEvent) {
        if (!isDetailsOpenOrOpening) {
            if (nav.canPop()) {
                isNavBackInProgress = true
                val startEdge = if (isRtl) BackEvent.EDGE_RIGHT else BackEvent.EDGE_LEFT
                nav.startBack(fromStart = backEvent.swipeEdge == startEdge, touchY = backEvent.touchY)
            } else if (tableScreen.isSearchVisible()) {
                isSearchBackInProgress = true
                tableScreen.startSearchBack()
            }
            return
        }
        val sheet = detailsSheet ?: return
        openAnimation.cancel()
        scaleAnimation.cancel()
        isBackGestureInProgress = true
        sheet.pivotX = sheet.measuredWidth / 2f
        sheet.pivotY = 0f
        sheet.scaleX = 1f
        sheet.scaleY = 1f
        sheet.translationY = 0f
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun onBackProgressed(backEvent: BackEvent) {
        if (isNavBackInProgress) {
            nav.progressBack(backEvent.progress, backEvent.touchY)
            return
        }
        if (isSearchBackInProgress) {
            tableScreen.progressSearchBack(backEvent.progress)
            return
        }
        if (!isBackGestureInProgress) return
        val sheet = detailsSheet ?: return
        val progress = backEvent.progress

        val scale = 1f - progress * BACK_GESTURE_SCALE_FACTOR
        sheet.scaleX = scale
        sheet.scaleY = scale

        val maxTranslation = sheet.measuredHeight * BACK_GESTURE_TRANSLATION_FACTOR
        sheet.translationY = progress * maxTranslation
        updateDimBackground(sheet.translationY, sheet.measuredHeight)
    }

    fun onBackCancelled() {
        if (isNavBackInProgress) {
            isNavBackInProgress = false
            nav.cancelBack()
            return
        }
        if (isSearchBackInProgress) {
            isSearchBackInProgress = false
            tableScreen.cancelSearchBack()
            return
        }
        if (!isBackGestureInProgress) return
        isBackGestureInProgress = false
        val sheet = detailsSheet ?: return
        startScaleSpring(sheet, 1f)
        startSpringAnimation(sheet, toPosition = 0, startVelocity = 0f)
    }

    fun onBackInvoked() {
        when {
            isDetailsOpenOrOpening -> {
                isBackGestureInProgress = false
                hideDetailsBottomSheet()
            }

            nav.canPop() -> hideSettings()

            tableScreen.isSearchVisible() -> {
                isSearchBackInProgress = false
                tableScreen.hideSearch()
                updateBackEnabled()
            }
        }
    }

    private fun resetBackGestureState(sheet: View) {
        if (isBackGestureInProgress) {
            isBackGestureInProgress = false
        }
        scaleAnimation.cancel()
        sheet.scaleX = 1f
        sheet.scaleY = 1f
    }

    private fun startScaleSpring(view: View, target: Float) {
        scaleAnimation.cancel()
        scaleAnimation.value = view.scaleX
        scaleAnimation.animateTo(target)
    }

    private fun updateBackEnabled() {
        val enabled = isDetailsOpenOrOpening || nav.canPop() || tableScreen.isSearchVisible()
        if (isBackEnabled == enabled) return
        isBackEnabled = enabled
        onBackEnabledChanged?.invoke(enabled)
    }
}
