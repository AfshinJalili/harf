package com.afshinjalili.harf.accessibility

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.LayoutDirection
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.afshinjalili.harf.HarfApp
import com.afshinjalili.harf.dictation.DictationController
import com.afshinjalili.harf.dictation.DictationState
import com.afshinjalili.harf.insertion.AndroidClipboard
import com.afshinjalili.harf.insertion.Insertion
import com.afshinjalili.harf.insertion.isSensitive
import com.afshinjalili.harf.microphone.AndroidMicrophone
import com.afshinjalili.harf.settings.BubbleOffset
import com.afshinjalili.harf.ui.dictation.Bubble
import com.afshinjalili.harf.ui.dictation.Card
import com.afshinjalili.harf.ui.dictation.CardActionDestination
import com.afshinjalili.harf.ui.dictation.openHarfIntent
import com.afshinjalili.harf.ui.dictation.performDictationHaptic
import com.afshinjalili.harf.ui.dictation.resolveAppLabel
import com.afshinjalili.harf.ui.dictation.toBubbleFace
import com.afshinjalili.harf.ui.theme.HarfTheme
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Harf's accessibility service: finds the Target field and hosts the Bubble and Card overlays.
 * Coordinates between platform accessibility events and the plain-Kotlin DictationController.
 */
class HarfAccessibilityService : AccessibilityService() {
    private val scope = MainScope()
    private lateinit var dictation: DictationController
    private var bubble: OverlayWindow? = null
    private var card: OverlayWindow? = null

    private var fieldBounds: Rect? = null
    private var currentPackage: String? = null
    private var dictationPackage: String? = null
    private var lastScreen: ScreenGeometry? = null
    private var lastPlacement: OverlayPlacement? = null

    private val app: HarfApp get() = application as HarfApp

    override fun onServiceConnected() {
        dictation = DictationController(
            scope = scope,
            engine = app.engine,
            microphone = AndroidMicrophone(this),
            insertion = Insertion(AndroidClipboard(this)),
            undoWindow = UNDO_TOAST_DURATION,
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
        )
        val bubbleDragHandler = object : OverlayDragHandler {
            override fun canStartDrag(): Boolean = dictation.state.value == DictationState.Ready

            override fun clampPosition(x: Int, y: Int): Pair<Int, Int> =
                clampBubblePosition(lastScreen ?: screen(), x, y)

            override fun onDragCommitted(x: Int, y: Int) {
                val pkg = currentPackage ?: return
                val base = lastPlacement ?: return
                app.settings.setBubbleOffset(pkg, BubbleOffset(x - base.bubbleX, y - base.bubbleY))
            }
        }
        bubble = OverlayWindow(this, dragHandler = bubbleDragHandler) {
            val settings by app.settings.state.collectAsState()
            HarfTheme(themeMode = settings.themeMode) {
                val state by dictation.state.collectAsState()
                val level = (state as? DictationState.Listening)?.level ?: 0.6f
                Bubble(
                    face = state.toBubbleFace(),
                    level = level,
                    gesture = settings.startGesture,
                    onTap = {
                        when (state) {
                            is DictationState.Listening -> dictation.finish()
                            is DictationState.Failed -> dictation.cancel()
                            else -> dictation.start()
                        }
                    },
                    onHoldStart = dictation::start,
                    onHoldRelease = dictation::finish,
                )
            }
        }
        card = OverlayWindow(this) {
            val settings by app.settings.state.collectAsState()
            HarfTheme(themeMode = settings.themeMode) {
                val state by dictation.state.collectAsState()
                Card(
                    state = state,
                    selectedLanguage = settings.language,
                    onSelectLanguage = app.settings::setLanguage,
                    onInsert = dictation::finish,
                    onCancel = dictation::cancel,
                    onUndo = { dictation.undoInsertion() },
                    onOpenHarf = ::openHarf,
                )
            }
        }
        scope.launch { dictation.state.collect { render() } }
        scope.launch { app.settings.state.collect { findTarget() } }
        scope.launch { app.settings.loaded.collect { if (it) findTarget() } }
        findTarget()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName == packageName) return
        findTarget()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        findTarget()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (::dictation.isInitialized) app.releaseActiveDictation(dictation)
        scope.cancel()
        bubble?.destroy()
        card?.destroy()
        super.onDestroy()
    }

    private fun findTarget() {
        if (!::dictation.isInitialized || !app.settings.loaded.value) return
        val settings = app.settings.current
        if (!settings.bubbleEnabled || isOwnVoiceKeyboardActive()) {
            fieldBounds = null
            currentPackage = null
            dictation.targetLost()
            return
        }
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val keyboardShowing = windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        val pkg = node?.packageName?.toString()
        if (node == null || !node.isEditable || pkg == packageName || pkg in settings.excludedPackages || !keyboardShowing) {
            fieldBounds = null
            currentPackage = null
            dictation.targetLost()
            render()
            return
        }
        val candidate = NodeTargetField(node)
        val kind = candidate.kind()
        if (kind == null || isSensitive(kind)) {
            fieldBounds = null
            currentPackage = null
            dictation.targetLost()
            render()
            return
        }
        currentPackage = pkg
        fieldBounds = Rect().also(node::getBoundsInScreen)
        dictation.targetFound(candidate)
        render()
    }

    private fun isOwnVoiceKeyboardActive(): Boolean {
        val currentIme = runCatching {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull().orEmpty()
        return currentIme.startsWith("$packageName/")
    }

    @SuppressLint("RtlHardcoded")
    private fun render() {
        val bounds = fieldBounds
        val state = dictation.state.value
        if (bounds == null || state == DictationState.Idle) {
            bubble?.hide()
            card?.hide()
            return
        }
        val geom = screen()
        val placement = placeOverlays(geom, ScreenBox(bounds.left, bounds.top, bounds.right, bounds.bottom))
        lastScreen = geom
        lastPlacement = placement
        if (bubble?.isDragging != true) {
            val savedOffset = currentPackage?.let { app.settings.current.bubbleOffsets[it] } ?: BubbleOffset(0, 0)
            val (bubbleX, bubbleY) = clampBubblePosition(
                geom,
                placement.bubbleX + savedOffset.dxPx,
                placement.bubbleY + savedOffset.dyPx,
            )
            bubble?.show(bubbleX, bubbleY)
        }

        val place = placement.card
        when {
            state == DictationState.Ready -> card?.hide()
            place.anchoredBelow -> card?.show(place.x, place.edge, Gravity.TOP or Gravity.LEFT, place.width)
            else -> card?.show(place.x, geom.height - place.edge, Gravity.BOTTOM or Gravity.LEFT, place.width)
        }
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
        val UNDO_TOAST_DURATION = 4.seconds
    }
}
