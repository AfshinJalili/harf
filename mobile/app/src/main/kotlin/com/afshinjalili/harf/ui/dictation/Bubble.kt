package com.afshinjalili.harf.ui.dictation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.settings.BubbleSize
import com.afshinjalili.harf.settings.StartGesture
import com.afshinjalili.harf.ui.theme.HarfDuration
import com.afshinjalili.harf.ui.theme.HarfEasing
import com.afshinjalili.harf.ui.theme.HarfElevation
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import com.afshinjalili.harf.ui.theme.HarfTheme

/** The Bubble's faces. */
enum class BubbleFace {
    Ready,
    Listening,
    Busy,
    Error,
}

/** Which screen edge the floating Bubble hugs at rest (Design #2: Edge Tab). */
enum class BubbleDockEdge {
    Left,
    Right,
    Floating,
}

/**
 * Harf's Edge Tab Bubble (Design #2): hugs the left or right screen edge as a slim smoked-Ink
 * half-pill at rest, smoothly spring-morphs into a full floating pebble while dragged, and blooms
 * into a luminous Firuzeh orb while listening — all inside a fixed-size overlay window so Android
 * WindowManager never relayouts or glitches mid-animation.
 */
@Composable
fun Bubble(
    face: BubbleFace,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    level: Float = 0.6f,
    gesture: StartGesture = StartGesture.TapAndHold,
    dockedEdge: BubbleDockEdge = BubbleDockEdge.Floating,
    isDragging: Boolean = false,
    bubbleSize: BubbleSize = BubbleSize.Medium,
    onHoldStart: () -> Unit = onTap,
    onHoldRelease: () -> Unit = {},
) {
    val currentFace by rememberUpdatedState(face)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldRelease by rememberUpdatedState(onHoldRelease)
    var pressed by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val reduceMotion = remember(context) { context.isReduceMotionEnabled() }
    val morphSpringDp = spring<androidx.compose.ui.unit.Dp>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMedium,
    )
    val morphSpringFloat = spring<Float>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMedium,
    )

    val isRestingTab = face == BubbleFace.Ready && !isDragging && dockedEdge != BubbleDockEdge.Floating
    val isOrb = !isRestingTab

    val targetScale = when {
        pressed && !isDragging -> PRESSED_SCALE
        isDragging -> DRAGGING_SCALE
        else -> 1f
    }
    val visualScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (reduceMotion) tween(0) else morphSpringFloat,
        label = "bubble_scale",
    )

    val targetLevel = if (reduceMotion) 0.6f else level.coerceIn(0f, 1f)
    val animatedLevel by animateFloatAsState(
        targetValue = targetLevel,
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.linear),
        label = "bubble_level",
    )

    val sizeScale = bubbleSize.scale
    val slotSize = BUBBLE_SLOT_SIZE * sizeScale
    val edgeTabWidth = EDGE_TAB_WIDTH * sizeScale
    val edgeTabHeight = EDGE_TAB_HEIGHT * sizeScale
    val orbSize = ORB_SIZE * sizeScale
    val orbRadius = orbSize / 2
    val edgeInnerRadius = EDGE_INNER_RADIUS * sizeScale
    val edgeRestOffset = (slotSize - edgeTabWidth) / 2

    val bubbleWidth by animateDpAsState(
        targetValue = if (isRestingTab) edgeTabWidth else orbSize,
        animationSpec = if (reduceMotion) tween(0) else morphSpringDp,
        label = "bubble_width",
    )
    val bubbleHeight by animateDpAsState(
        targetValue = if (isRestingTab) edgeTabHeight else orbSize,
        animationSpec = if (reduceMotion) tween(0) else morphSpringDp,
        label = "bubble_height",
    )

    // Asymmetric corners when hugging Left or Right edge; pure circle when dragging/listening/floating.
    val leftCorner by animateDpAsState(
        targetValue = when {
            isOrb -> orbRadius
            dockedEdge == BubbleDockEdge.Left -> EDGE_FLUSH_RADIUS
            else -> edgeInnerRadius
        },
        animationSpec = if (reduceMotion) tween(0) else morphSpringDp,
        label = "bubble_corner_left",
    )
    val rightCorner by animateDpAsState(
        targetValue = when {
            isOrb -> orbRadius
            dockedEdge == BubbleDockEdge.Right -> EDGE_FLUSH_RADIUS
            else -> edgeInnerRadius
        },
        animationSpec = if (reduceMotion) tween(0) else morphSpringDp,
        label = "bubble_corner_right",
    )

    // Continuous horizontal offset inside the fixed slot so docking, dragging, and
    // blooming glide smoothly without ever snapping Alignment.
    val targetOffsetX = when {
        !isRestingTab -> 0.dp
        dockedEdge == BubbleDockEdge.Left -> -edgeRestOffset
        dockedEdge == BubbleDockEdge.Right -> edgeRestOffset
        else -> 0.dp
    }
    val offsetX by animateDpAsState(
        targetValue = targetOffsetX,
        animationSpec = if (reduceMotion) tween(0) else morphSpringDp,
        label = "bubble_offset_x",
    )

    val interactionMod = Modifier.pointerInput(gesture) {
        var holdStarted = false
        detectTapGestures(
            onTap = {
                when (currentFace) {
                    BubbleFace.Ready -> if (gesture != StartGesture.HoldOnly) currentOnTap()
                    BubbleFace.Listening, BubbleFace.Error -> currentOnTap()
                    BubbleFace.Busy -> Unit
                }
            },
            onPress = {
                pressed = true
                holdStarted = false
                try {
                    if (currentFace != BubbleFace.Ready) {
                        tryAwaitRelease()
                        return@detectTapGestures
                    }
                    when (gesture) {
                        StartGesture.TapOnly -> tryAwaitRelease()
                        StartGesture.HoldOnly -> {
                            holdStarted = true
                            currentOnHoldStart()
                            tryAwaitRelease()
                            if (holdStarted) {
                                holdStarted = false
                                currentOnHoldRelease()
                            }
                        }
                        StartGesture.TapAndHold -> {
                            tryAwaitRelease()
                            if (holdStarted) {
                                holdStarted = false
                                currentOnHoldRelease()
                            }
                        }
                    }
                } finally {
                    pressed = false
                    holdStarted = false
                }
            },
            onLongPress = {
                if (currentFace == BubbleFace.Ready && gesture == StartGesture.TapAndHold) {
                    holdStarted = true
                    currentOnHoldStart()
                }
            },
        )
    }

    val label = when (face) {
        BubbleFace.Ready -> stringResource(R.string.bubble_start)
        BubbleFace.Listening -> stringResource(R.string.card_insert)
        BubbleFace.Busy -> stringResource(R.string.bubble_busy)
        BubbleFace.Error -> stringResource(R.string.card_close)
    }

    val ink = HarfTheme.colors.brandInk
    val paper = HarfTheme.colors.brandPaper
    val firuzeh = HarfTheme.colors.brandFiruzeh
    val firuzehDeep = HarfTheme.colors.brandFiruzehDeep
    val errorColor = MaterialTheme.colorScheme.error
    val errorContainer = MaterialTheme.colorScheme.errorContainer
    val onErrorContainer = MaterialTheme.colorScheme.onErrorContainer

    val bubbleShape = RoundedCornerShape(
        topStart = leftCorner,
        bottomStart = leftCorner,
        topEnd = rightCorner,
        bottomEnd = rightCorner,
    )

    val surfaceBorder = when (face) {
        BubbleFace.Ready -> BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    paper.copy(alpha = if (isDragging) 0.34f else 0.24f),
                    paper.copy(alpha = 0.08f),
                ),
            ),
        )
        BubbleFace.Listening -> BorderStroke(
            width = 1.25.dp,
            color = paper.copy(alpha = 0.22f + 0.16f * animatedLevel),
        )
        BubbleFace.Busy -> BorderStroke(width = 1.dp, color = firuzeh.copy(alpha = 0.45f))
        BubbleFace.Error -> BorderStroke(width = 1.dp, color = errorColor.copy(alpha = 0.45f))
    }

    // Fixed outer window slot scaled cleanly by BubbleSize so Android never relayouts on morph.
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(slotSize),
    ) {
        Surface(
            shape = bubbleShape,
            color = when (face) {
                BubbleFace.Listening -> firuzeh
                BubbleFace.Error -> errorContainer
                else -> ink
            },
            border = surfaceBorder,
            shadowElevation = HarfElevation.level0,
            modifier = Modifier
                .offset(x = offsetX)
                .size(width = bubbleWidth, height = bubbleHeight)
                .graphicsLayer {
                    scaleX = visualScale
                    scaleY = visualScale
                }
                .then(interactionMod)
                .semantics {
                    contentDescription = label
                    if (face != BubbleFace.Busy) role = Role.Button
                },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)

                    when (face) {
                        BubbleFace.Ready -> {
                            // Subtle top specular glass gradient (sleek smoked Obsidian Ink).
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        paper.copy(alpha = 0.14f),
                                        paper.copy(alpha = 0.03f),
                                        Color.Transparent,
                                    ),
                                ),
                            )

                            // Clean centered 5-bar Harf H-voice mark (zero noisy nested rings).
                            val markW = if (isRestingTab) size.width * 0.50f else size.minDimension * 0.44f
                            val markH = markW * 0.90f
                            val nudgeX = when {
                                !isRestingTab -> 0f
                                dockedEdge == BubbleDockEdge.Right -> 1.dp.toPx()
                                dockedEdge == BubbleDockEdge.Left -> -1.dp.toPx()
                                else -> 0f
                            }
                            drawHarfMark(
                                stemColor = paper,
                                voiceColor = firuzeh,
                                center = Offset(center.x + nudgeX, center.y),
                                maxWidth = markW,
                                maxHeight = markH,
                            )
                        }

                        BubbleFace.Listening -> {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xFF47E2D1),
                                        firuzeh,
                                        firuzehDeep,
                                    ),
                                    center = Offset(center.x - size.minDimension * 0.14f, center.y - size.minDimension * 0.16f),
                                    radius = size.minDimension * 0.72f,
                                ),
                                radius = size.minDimension / 2f,
                                center = center,
                            )
                        }

                        BubbleFace.Busy -> {
                            drawCircle(
                                brush = Brush.verticalGradient(
                                    colors = listOf(paper.copy(alpha = 0.12f), Color.Transparent),
                                ),
                                radius = size.minDimension / 2f,
                                center = center,
                            )
                        }

                        BubbleFace.Error -> Unit
                    }
                }

                when (face) {
                    BubbleFace.Ready -> Unit
                    BubbleFace.Listening -> LevelBars(
                        color = ink,
                        level = animatedLevel,
                        modifier = Modifier.size(width = 22.dp, height = 18.dp),
                    )
                    BubbleFace.Busy -> CircularProgressIndicator(
                        color = firuzeh,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                    BubbleFace.Error -> Icon(
                        painterResource(R.drawable.ic_error),
                        contentDescription = null,
                        tint = onErrorContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/** Compact vector-crisp 5-bar Harf H-voice mark for buttons and inline controls. */
@Composable
internal fun HarfMarkIcon(
    stemColor: Color,
    voiceColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        drawHarfMark(
            stemColor = stemColor,
            voiceColor = voiceColor,
            center = Offset(size.width / 2f, size.height / 2f),
            maxWidth = size.width,
            maxHeight = size.height * 0.88f,
        )
    }
}

/** Draws Harf's exact 5-bar H-voice mark geometry from `brand/build.py`. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHarfMark(
    stemColor: Color,
    voiceColor: Color,
    center: Offset,
    maxWidth: Float,
    maxHeight: Float,
) {
    val count = HARF_MARK_BARS.size
    val barWidth = maxWidth / (count + (count - 1) * MARK_GAP_RATIO)
    val gap = barWidth * MARK_GAP_RATIO
    val startX = center.x - maxWidth / 2f
    HARF_MARK_BARS.forEachIndexed { index, ratio ->
        val h = (maxHeight * ratio).coerceAtLeast(barWidth)
        val color = if (index == 0 || index == count - 1) stemColor else voiceColor
        drawRoundRect(
            color = color,
            topLeft = Offset(startX + index * (barWidth + gap), center.y - h / 2f),
            size = Size(barWidth, h),
            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
        )
    }
}

/** Five bars reactive to live microphone [level], holding still under system Reduce Motion. */
@Composable
internal fun LevelBars(
    color: Color,
    level: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reduceMotion = remember(context) { context.isReduceMotionEnabled() }
    val targetLevel = if (reduceMotion) 0.6f else level.coerceIn(0f, 1f)
    val animatedLevel by animateFloatAsState(
        targetValue = targetLevel,
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.linear),
        label = "level_wave",
    )
    val scale = 0.35f + 0.65f * animatedLevel
    Canvas(modifier) {
        val count = BAR_HEIGHTS.size
        val bar = size.width / (count * 1.9f - 0.9f)
        val gap = (size.width - count * bar) / (count - 1)
        BAR_HEIGHTS.forEachIndexed { index, base ->
            val fraction = (base * scale).coerceIn(0.24f, 1f)
            val height = size.height * fraction
            drawRoundRect(
                color = color,
                topLeft = Offset(index * (bar + gap), (size.height - height) / 2),
                size = Size(bar, height),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

private const val PRESSED_SCALE = 0.92f
private const val DRAGGING_SCALE = 1.05f
private val BUBBLE_SLOT_SIZE = HarfSize.bubble + HarfSpacing.sm * 2 // 72dp fixed slot
private val EDGE_TAB_WIDTH = 38.dp
private val EDGE_TAB_HEIGHT = 56.dp
private val EDGE_REST_OFFSET = (BUBBLE_SLOT_SIZE - EDGE_TAB_WIDTH) / 2 // 17dp flush to window edge
private val ORB_SIZE = 52.dp
private val ORB_RADIUS = 26.dp
private val EDGE_INNER_RADIUS = 19.dp
private val EDGE_FLUSH_RADIUS = 4.dp
private const val MARK_GAP_RATIO = 11f / 28f
private val HARF_MARK_BARS = listOf(1f, 52f / 184f, 88f / 184f, 52f / 184f, 1f)
private val BAR_HEIGHTS = listOf(0.4f, 0.85f, 0.55f, 1f, 0.3f)

@Preview(name = "Ready, docked right")
@Composable
private fun BubbleReady() {
    HarfTheme(darkTheme = false) { Bubble(BubbleFace.Ready, onTap = {}, dockedEdge = BubbleDockEdge.Right) }
}

@Preview(name = "Ready, dark, docked left")
@Composable
private fun BubbleReadyDark() {
    HarfTheme(darkTheme = true) { Bubble(BubbleFace.Ready, onTap = {}, dockedEdge = BubbleDockEdge.Left) }
}

@Preview(name = "Listening")
@Composable
private fun BubbleListening() {
    HarfTheme(darkTheme = false) { Bubble(BubbleFace.Listening, onTap = {}, dockedEdge = BubbleDockEdge.Right) }
}

@Preview(name = "Listening, dark")
@Composable
private fun BubbleListeningDark() {
    HarfTheme(darkTheme = true) { Bubble(BubbleFace.Listening, onTap = {}, dockedEdge = BubbleDockEdge.Right) }
}
