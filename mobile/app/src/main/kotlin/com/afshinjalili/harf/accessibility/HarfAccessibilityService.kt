package com.afshinjalili.harf.accessibility

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.util.DisplayMetrics
import android.util.LayoutDirection
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.afshinjalili.harf.HarfApp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.dictation.DictationController
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.insertion.AndroidClipboard
import com.afshinjalili.harf.insertion.FieldKind
import com.afshinjalili.harf.insertion.FieldSnapshot
import com.afshinjalili.harf.insertion.Insertion
import com.afshinjalili.harf.insertion.TargetField
import com.afshinjalili.harf.insertion.isSensitive
import com.afshinjalili.harf.microphone.AndroidMicrophone
import com.afshinjalili.harf.settings.BubbleVisibility
import com.afshinjalili.harf.ui.dictation.Bubble
import com.afshinjalili.harf.ui.dictation.BubbleDockEdge
import com.afshinjalili.harf.ui.dictation.BubbleDragAction
import com.afshinjalili.harf.ui.dictation.Card
import com.afshinjalili.harf.ui.dictation.CardActionDestination
import com.afshinjalili.harf.ui.dictation.DragActionBar
import com.afshinjalili.harf.ui.dictation.hitTestBubbleDragAction
import com.afshinjalili.harf.ui.dictation.openHarfIntent
import com.afshinjalili.harf.ui.dictation.performDictationHaptic
import com.afshinjalili.harf.ui.dictation.resolveAppLabel
import com.afshinjalili.harf.ui.dictation.toBubbleFace
import com.afshinjalili.harf.ui.theme.HarfTheme
import kotlin.time.Duration
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Harf's accessibility service: finds the Target field and hosts the Bubble, Card, and
 * DragActionBar overlays. Coordinates between platform accessibility events and the plain-Kotlin
 * DictationController.
 */
class HarfAccessibilityService : AccessibilityService() {
    private val scope = MainScope()
    private lateinit var dictation: DictationController
    private var bubble: OverlayWindow? = null
    private var card: OverlayWindow? = null
    private var dragBar: OverlayWindow? = null

    private var fieldBounds: Rect? = null
    private var currentPackage: String? = null
    private var dictationPackage: String? = null
    private var dragSourcePackage: String? = null
    private var lastScreen: ScreenGeometry? = null
    private var cardCustomPosition: Pair<Int, Int>? = null
    private var bubbleDragging by mutableStateOf(false)
    private var bubbleDockEdge by mutableStateOf(BubbleDockEdge.Right)
    private var hasEditableTarget by mutableStateOf(false)
    private var hoveredDragAction by mutableStateOf<BubbleDragAction?>(null)
    private var dragShowHideInApp by mutableStateOf(false)
    private val clipboardOnlyField = ClipboardOnlyTargetField()
    private val keyguardManager by lazy { getSystemService(KeyguardManager::class.java) }
    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private var screenReceiverRegistered = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (::dictation.isInitialized) {
                        val s = dictation.state.value
                        if (s is DictationState.Listening || s is DictationState.Failed) {
                            dictation.cancel()
                        }
                    }
                    fieldBounds = null
                    currentPackage = null
                    hasEditableTarget = false
                    hoveredDragAction = null
                    if (::dictation.isInitialized) dictation.targetLost()
                    bubble?.hide(immediate = true)
                    card?.hide(immediate = true)
                    dragBar?.hide(immediate = true)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> findTarget()
            }
        }
    }

    private val app: HarfApp get() = application as HarfApp

    override fun onServiceConnected() {
        dictation = DictationController(
            scope = scope,
            engine = app.engine,
            microphone = AndroidMicrophone(this),
            insertion = Insertion(AndroidClipboard(this)),
            undoWindow = Duration.ZERO,
            autoInsertOnPause = { app.settings.current.autoInsertOnPause },
            onClaimExclusive = app::claimActiveDictation,
            onDictationStarted = {
                dictationPackage = currentPackage
                performDictationHaptic(app.settings.current.soundsAndHapticsEnabled)
            },
            onFinalText = { text, mode ->
                app.historyStore.record(
                    text = text,
                    appLabel = resolveAppLabel(dictationPackage ?: currentPackage),
                    mode = mode,
                )
            },
            onInserted = {
                performDictationHaptic(app.settings.current.soundsAndHapticsEnabled)
            },
            onCopyOnly = ::copyToClipboard,
        )
        val bubbleDragHandler = object : OverlayDragHandler {
            override fun canStartDrag(): Boolean =
                dictation.state.value == DictationState.Ready || dictation.state.value is DictationState.Failed

            override fun clampPosition(x: Int, y: Int, width: Int, height: Int, gravity: Int): Pair<Int, Int> =
                clampBubblePosition(lastScreen ?: screen(), x, y, app.settings.current.bubbleSize)

            override fun snapTargetOnRelease(
                x: Int,
                y: Int,
                width: Int,
                height: Int,
                gravity: Int,
                velocityX: Float,
            ): Pair<Int, Int> {
                val geom = lastScreen ?: screen()
                val size = app.settings.current.bubbleSize
                val target = snapBubbleToEdge(geom, x, y, velocityX, size)
                bubbleDockEdge = if (isBubbleDockedLeft(geom, target.first, size)) {
                    BubbleDockEdge.Left
                } else {
                    BubbleDockEdge.Right
                }
                return target
            }

            override fun onDragStateChanged(dragging: Boolean) {
                bubbleDragging = dragging
                if (dragging) {
                    val geom = screen()
                    lastScreen = geom
                    dragSourcePackage = currentPackage?.takeIf { it != packageName }
                    dragShowHideInApp = dragSourcePackage != null
                    hoveredDragAction = null
                    dragBar?.show(
                        x = 0,
                        y = 0,
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                        width = WindowManager.LayoutParams.MATCH_PARENT,
                    )
                } else {
                    hoveredDragAction = null
                    dragBar?.hide()
                }
            }

            override fun onDragMove(rawX: Float, rawY: Float) {
                val geom = lastScreen ?: screen()
                val hit = hitTestBubbleDragAction(geom, rawX, rawY, dragShowHideInApp)
                if (hit != hoveredDragAction) {
                    hoveredDragAction = hit
                    if (hit != null) {
                        performDictationHaptic(app.settings.current.soundsAndHapticsEnabled)
                    }
                }
            }

            override fun onDragRelease(rawX: Float, rawY: Float): Boolean {
                val geom = lastScreen ?: screen()
                val hit = hitTestBubbleDragAction(geom, rawX, rawY, dragShowHideInApp) ?: return false
                performDictationHaptic(app.settings.current.soundsAndHapticsEnabled)
                hoveredDragAction = null
                dragBar?.hide(immediate = true)
                when (hit) {
                    BubbleDragAction.Settings -> openHarf(CardActionDestination.Settings)
                    BubbleDragAction.Hide -> {
                        app.settings.setBubbleEnabled(false)
                        Toast.makeText(
                            this@HarfAccessibilityService,
                            R.string.bubble_toast_hidden,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    BubbleDragAction.HideInApp -> {
                        val targetPkg = dragSourcePackage
                        if (targetPkg != null && targetPkg != packageName) {
                            app.settings.toggleExcludedPackage(targetPkg)
                            val label = resolveAppLabel(targetPkg)
                            val msg = if (label.isNotBlank()) {
                                getString(R.string.bubble_toast_hidden_in_app, label)
                            } else {
                                getString(R.string.bubble_toast_hidden_in_this_app)
                            }
                            Toast.makeText(this@HarfAccessibilityService, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                return true
            }

            override fun onDragCommitted(x: Int, y: Int) {
                val geom = lastScreen ?: screen()
                val size = app.settings.current.bubbleSize
                bubbleDockEdge = if (isBubbleDockedLeft(geom, x, size)) {
                    BubbleDockEdge.Left
                } else {
                    BubbleDockEdge.Right
                }
                app.settings.setBubblePosition(createBubblePosition(geom, x, y, size))
            }
        }
        val cardDragHandler = object : OverlayDragHandler {
            override fun canStartDrag(): Boolean {
                val s = dictation.state.value
                return s !is DictationState.Idle && s !is DictationState.Ready
            }

            override fun clampPosition(x: Int, y: Int, width: Int, height: Int, gravity: Int): Pair<Int, Int> =
                clampCardPosition(
                    screen = lastScreen ?: screen(),
                    cardWidth = width,
                    cardHeight = height,
                    x = x,
                    y = y,
                    anchoredBelow = (gravity and Gravity.BOTTOM) != Gravity.BOTTOM,
                )

            override fun onDragCommitted(x: Int, y: Int) {
                cardCustomPosition = x to y
            }
        }
        bubble = OverlayWindow(
            this,
            dragHandler = bubbleDragHandler,
            excludeSystemGestures = true,
        ) {
            val settings by app.settings.state.collectAsState()
            HarfTheme(themeMode = settings.themeMode) {
                val state by dictation.state.collectAsState()
                val level = (state as? DictationState.Listening)?.level ?: 0.6f
                Bubble(
                    face = state.toBubbleFace(),
                    level = level,
                    gesture = settings.startGesture,
                    dockedEdge = bubbleDockEdge,
                    isDragging = bubbleDragging,
                    bubbleSize = settings.bubbleSize,
                    onTap = {
                        when (state) {
                            is DictationState.Listening -> finishCurrentDictation()
                            is DictationState.Failed -> dictation.cancel()
                            else -> startCurrentDictation()
                        }
                    },
                    onHoldStart = ::startCurrentDictation,
                    onHoldRelease = ::finishCurrentDictation,
                )
            }
        }
        dragBar = OverlayWindow(
            this,
            animateVisibility = true,
            touchable = false,
        ) {
            val settings by app.settings.state.collectAsState()
            HarfTheme(themeMode = settings.themeMode) {
                DragActionBar(
                    hoveredAction = hoveredDragAction,
                    showHideInApp = dragShowHideInApp,
                )
            }
        }
        card = OverlayWindow(this, dragHandler = cardDragHandler, animateVisibility = true) {
            val settings by app.settings.state.collectAsState()
            val modelsState by app.speechModelDownloader.state.collectAsState()
            HarfTheme(themeMode = settings.themeMode) {
                val state by dictation.state.collectAsState()
                // Hold the last visible Card content while the overlay animates out so the Card
                // closes cleanly in one piece instead of shrinking to an empty line first.
                var displayedState by remember { mutableStateOf<DictationState?>(null) }
                if (state !is DictationState.Idle && state !is DictationState.Ready) {
                    displayedState = state
                }
                val renderState = displayedState
                if (renderState != null) {
                    val installedModelId = modelsState.installed[settings.activeModelId]?.modelId
                        ?: modelsState.installed.keys.firstOrNull()
                    Card(
                        state = renderState,
                        selectedLanguage = settings.language,
                        spokenLanguages = settings.spokenLanguages,
                        onSelectLanguage = app.settings::setLanguage,
                        canInsert = hasEditableTarget,
                        onInsert = dictation::finish,
                        onCopy = dictation::finishToClipboard,
                        onCancel = dictation::cancel,
                        onUndo = { dictation.undoInsertion() },
                        onOpenHarf = ::openHarf,
                        modelTransfer = modelsState.activeTransfer,
                        hasInstalledModel = modelsState.installed.isNotEmpty(),
                        installedModelId = installedModelId,
                        onRetrySpeak = {
                            dictation.cancel()
                            startCurrentDictation()
                        },
                    )
                }
            }
        }
        scope.launch { dictation.state.collect { render() } }
        scope.launch {
            app.settings.state
                .map { Triple(it.bubbleEnabled, it.bubbleVisibility, it.excludedPackages) }
                .distinctUntilChanged()
                .collect { findTarget() }
        }
        scope.launch {
            app.settings.state
                .map { it.bubblePosition to it.bubbleSize }
                .distinctUntilChanged()
                .collect { render() }
        }
        scope.launch { app.settings.loaded.collect { if (it) findTarget() } }
        registerScreenStateReceiver()
        findTarget()
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(screenStateReceiver, filter)
        }
        screenReceiverRegistered = true
    }

    private fun isDeviceUnlocked(): Boolean {
        val interactive = powerManager?.isInteractive ?: true
        val locked = keyguardManager?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName == packageName && app.settings.current.bubbleVisibility != BubbleVisibility.Always) {
            return
        }
        findTarget()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-snap Bubble flush to its docked edge on screen rotation and clear stale Card offset.
        cardCustomPosition = null
        lastScreen = screen()
        findTarget()
        render()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            screenReceiverRegistered = false
        }
        if (::dictation.isInitialized) app.releaseActiveDictation(dictation)
        scope.cancel()
        bubble?.destroy()
        card?.destroy()
        dragBar?.destroy()
        super.onDestroy()
    }

    private fun startCurrentDictation() {
        // Refresh the focused input field right before starting so late SMS/EditText focus is caught.
        findTarget()
        dictation.start()
    }

    private fun findTarget() {
        if (!::dictation.isInitialized || !app.settings.loaded.value) return
        val settings = app.settings.current
        if (!isDeviceUnlocked() || !settings.bubbleEnabled || isOwnVoiceKeyboardActive()) {
            fieldBounds = null
            currentPackage = null
            hasEditableTarget = false
            dictation.targetLost()
            render()
            return
        }

        val activeAppPkg = resolveActiveAppPackage()
        val keyboardShowing = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val editableNode = findFocusedEditableNode(keyboardShowing)
        val pkg = editableNode?.packageName?.toString() ?: activeAppPkg

        if (pkg in settings.excludedPackages) {
            fieldBounds = null
            currentPackage = null
            hasEditableTarget = false
            dictation.targetLost()
            render()
            return
        }

        if (pkg == packageName) {
            if (settings.bubbleVisibility == BubbleVisibility.Always) {
                currentPackage = pkg
                fieldBounds = null
                hasEditableTarget = false
                dictation.targetFound(clipboardOnlyField)
                render()
            } else {
                fieldBounds = null
                currentPackage = null
                hasEditableTarget = false
                dictation.targetLost()
                render()
            }
            return
        }

        val state = dictation.state.value
        val activeSession = state is DictationState.Listening || state is DictationState.Finishing

        // In Always mode, accept any focused/active editable field even if the soft keyboard was
        // dismissed; in WhenTyping mode, show when typing (keyboard visible or field explicitly focused).
        val activeEditableNode = editableNode?.takeIf {
            settings.bubbleVisibility == BubbleVisibility.Always ||
                keyboardShowing ||
                it.isFocused
        }
        val editableCandidate = activeEditableNode?.let(::NodeTargetField)
        val kind = editableCandidate?.kind()
        if (activeEditableNode != null && editableCandidate != null && kind != null) {
            if (isSensitive(kind)) {
                fieldBounds = null
                currentPackage = null
                hasEditableTarget = false
                dictation.targetLost()
                render()
                return
            }
            currentPackage = pkg
            fieldBounds = Rect().also(activeEditableNode::getBoundsInScreen)
            hasEditableTarget = true
            dictation.targetFound(editableCandidate)
            render()
            return
        }

        // Do not clobber an active editable target during dictation on transient accessibility events.
        if (activeSession && hasEditableTarget && (pkg == null || pkg == currentPackage)) {
            render()
            return
        }

        if (settings.bubbleVisibility == BubbleVisibility.Always) {
            currentPackage = pkg
            fieldBounds = null
            hasEditableTarget = false
            dictation.targetFound(clipboardOnlyField)
            render()
            return
        }

        fieldBounds = null
        currentPackage = null
        hasEditableTarget = false
        dictation.targetLost()
        render()
    }

    private fun resolveActiveAppPackage(): String? {
        val activeRootPkg = rootInActiveWindow?.packageName?.toString()
        if (!activeRootPkg.isNullOrBlank()) return activeRootPkg
        val appWindow = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedWith(
                compareByDescending<AccessibilityWindowInfo> { it.isFocused }
                    .thenByDescending { it.isActive }
                    .thenByDescending { it.layer },
            )
            .firstOrNull()
        return appWindow?.root?.packageName?.toString()
    }

    /**
     * Locates the currently focused editable field reliably across Samsung Messages, Google
     * Messages, Compose/WebView inputs, and multi-window overlay states where
     * `findFocus(FOCUS_INPUT)` alone often returns null or a non-editable wrapper container.
     */
    private fun findFocusedEditableNode(keyboardShowing: Boolean): AccessibilityNodeInfo? {
        findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?.let(::resolveEditableFrom)
            ?.takeIf { it.packageName?.toString() != packageName }
            ?.let { return it }

        rootInActiveWindow
            ?.takeIf { it.packageName?.toString() != packageName }
            ?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?.let(::resolveEditableFrom)
            ?.let { return it }

        val appWindows = windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedWith(
                compareByDescending<AccessibilityWindowInfo> { it.isFocused }
                    .thenByDescending { it.isActive }
                    .thenByDescending { it.layer },
            )

        for (win in appWindows) {
            val root = win.root ?: continue
            if (root.packageName?.toString() == packageName) continue
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?.let(::resolveEditableFrom)
                ?.let { return it }
        }

        // Fallback: walk the top active app window for a focused editable node (or, when the soft
        // keyboard is visibly open, the bottom-most visible enabled composer field in SMS/chat apps).
        val topRoot = rootInActiveWindow?.takeIf { it.packageName?.toString() != packageName }
            ?: appWindows.firstNotNullOfOrNull { win ->
                win.root?.takeIf { it.packageName?.toString() != packageName }
            }
            ?: return null

        return findEditableInTree(topRoot, allowUnfocusedWhenKeyboardOpen = keyboardShowing)
    }

    private fun resolveEditableFrom(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (isEditableNode(node)) return node

        // Walk up a few ancestors (custom EditText wrappers sometimes focus an inner child).
        var parent = node.parent
        var hops = 0
        while (parent != null && hops < 3) {
            if (isEditableNode(parent)) return parent
            parent = parent.parent
            hops++
        }

        // Walk down shallow descendants (container views like TextInputLayout / Samsung SMS composer).
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(node to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_TREE_SCAN_NODES) {
            val (cur, depth) = queue.removeFirst()
            visited++
            if (isEditableNode(cur)) return cur
            if (depth >= 4) continue
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it to (depth + 1)) }
            }
        }
        return null
    }

    private fun findEditableInTree(
        root: AccessibilityNodeInfo,
        allowUnfocusedWhenKeyboardOpen: Boolean,
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var fallbackEditable: AccessibilityNodeInfo? = null
        var fallbackBottom = Int.MIN_VALUE
        val rect = Rect()

        while (queue.isNotEmpty() && visited < MAX_TREE_SCAN_NODES) {
            val cur = queue.removeFirst()
            visited++
            if (isEditableNode(cur) && cur.isEnabled && cur.isVisibleToUser) {
                if (cur.isFocused) return cur
                if (allowUnfocusedWhenKeyboardOpen) {
                    cur.getBoundsInScreen(rect)
                    if (rect.width() > 0 && rect.height() > 0 && rect.bottom >= fallbackBottom) {
                        fallbackBottom = rect.bottom
                        fallbackEditable = cur
                    }
                }
            }
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it) }
            }
        }
        return fallbackEditable
    }

    private fun isOwnVoiceKeyboardActive(): Boolean {
        val currentIme = runCatching {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull().orEmpty()
        return currentIme.startsWith("$packageName/")
    }

    @SuppressLint("RtlHardcoded")
    private fun render() {
        if (!isDeviceUnlocked()) {
            cardCustomPosition = null
            bubble?.hide(immediate = true)
            card?.hide(immediate = true)
            dragBar?.hide(immediate = true)
            return
        }
        val bounds = fieldBounds
        val state = dictation.state.value
        val settings = app.settings.current
        val alwaysVisible = settings.bubbleVisibility == BubbleVisibility.Always
        if ((bounds == null && !alwaysVisible) || state == DictationState.Idle) {
            cardCustomPosition = null
            bubble?.hide()
            card?.hide()
            dragBar?.hide(immediate = true)
            return
        }
        val geom = screen()
        lastScreen = geom
        val (bubbleX, bubbleY) = resolveDockedBubblePosition(geom, settings.bubblePosition, settings.bubbleSize)
        if (bubble?.isDragging != true) {
            bubbleDockEdge = if (isBubbleDockedLeft(geom, bubbleX, settings.bubbleSize)) {
                BubbleDockEdge.Left
            } else {
                BubbleDockEdge.Right
            }
            bubble?.show(bubbleX, bubbleY)
        }

        val anchorBox = if (bounds != null) {
            ScreenBox(bounds.left, bounds.top, bounds.right, bounds.bottom)
        } else {
            // Standalone (no focused input field): anchor card comfortably in the lower third.
            val anchorY = (geom.height * 0.78f).toInt()
            ScreenBox(0, anchorY, geom.width, anchorY)
        }
        val place = placeCard(geom, anchorBox, bubbleY)
        if (state == DictationState.Ready) {
            cardCustomPosition = null
            card?.hide()
        } else if (card?.isDragging != true) {
            val defaultX = place.x
            val defaultY = if (place.anchoredBelow) place.edge else geom.height - place.edge
            val (cardX, cardY) = cardCustomPosition ?: (defaultX to defaultY)
            val gravity = if (place.anchoredBelow) Gravity.TOP or Gravity.LEFT else Gravity.BOTTOM or Gravity.LEFT
            card?.show(cardX, cardY, gravity, place.width)
        }
    }

    private fun finishCurrentDictation() {
        if (hasEditableTarget) {
            dictation.finish()
        } else {
            dictation.finishToClipboard()
        }
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
        Toast.makeText(this, R.string.home_copied, Toast.LENGTH_SHORT).show()
    }

    private class ClipboardOnlyTargetField : TargetField {
        override fun kind(): FieldKind = FieldKind(isPassword = false, inputType = InputType.TYPE_CLASS_TEXT)
        override fun read(): FieldSnapshot = FieldSnapshot("", 0, 0, kind())
        override fun paste(): Boolean = false
        override fun setText(text: String): Boolean = true
        override fun setCursor(cursor: Int): Boolean = true
    }

    private fun screen(): ScreenGeometry {
        val windowManager = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        val rtl = resources.configuration.layoutDirection == LayoutDirection.RTL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val top = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout(),
            ).top
            return ScreenGeometry(metrics.bounds.width(), metrics.bounds.height(), top, density, rtl)
        }
        @Suppress("DEPRECATION")
        val real = DisplayMetrics().also { windowManager.defaultDisplay.getRealMetrics(it) }
        return ScreenGeometry(real.widthPixels, real.heightPixels, (STATUS_BAR_DP * density).toInt(), density, rtl)
    }

    private fun openHarf(destination: CardActionDestination) {
        dictation.cancel()
        startActivity(openHarfIntent(destination))
    }

    private companion object {
        const val STATUS_BAR_DP = 24f
        const val MAX_TREE_SCAN_NODES = 160
    }
}
