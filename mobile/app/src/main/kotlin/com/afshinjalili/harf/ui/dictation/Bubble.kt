package com.afshinjalili.harf.ui.dictation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.afshinjalili.harf.R
import com.afshinjalili.harf.settings.StartGesture
import com.afshinjalili.harf.ui.theme.HarfDuration
import com.afshinjalili.harf.ui.theme.HarfEasing
import com.afshinjalili.harf.ui.theme.HarfElevation
import com.afshinjalili.harf.ui.theme.HarfShape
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

/**
 * Harf's Bubble: a smoked-glass tactile floating orb carrying Harf's 5-bar H-voice mark (Paper
 * outer stems + Firuzeh inner voice bars at rest; blooming vibrant Firuzeh while listening).
 */
@Composable
fun Bubble(
    face: BubbleFace,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    level: Float = 0.6f,
    gesture: StartGesture = StartGesture.TapAndHold,
    onHoldStart: () -> Unit = onTap,
    onHoldRelease: () -> Unit = {},
) {
    val currentFace by rememberUpdatedState(face)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldRelease by rememberUpdatedState(onHoldRelease)
    var pressed by remember { mutableStateOf(false) }

    val pressScale by animateFloatAsState(
        targetValue = if (pressed) PRESSED_SCALE else 1f,
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.standard),
        label = "bubble_press_scale",
    )

    val context = LocalContext.current
    val reduceMotion = remember(context) { context.isReduceMotionEnabled() }
    val targetLevel = if (reduceMotion) 0.6f else level.coerceIn(0f, 1f)
    val animatedLevel by animateFloatAsState(
        targetValue = targetLevel,
        animationSpec = tween(durationMillis = HarfDuration.short2, easing = HarfEasing.linear),
        label = "bubble_level",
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
                        StartGesture.TapOnly -> {
                            tryAwaitRelease()
                        }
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

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .padding(HarfSpacing.sm)
            .size(HarfSize.bubble)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
    ) {
        Surface(
            shape = HarfShape.lg,
            color = ink,
            shadowElevation = HarfElevation.level4,
            modifier = Modifier
                .fillMaxSize()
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
                    val dim = size.minDimension
                    val corner = CornerRadius(dim * OUTER_CORNER_RATIO, dim * OUTER_CORNER_RATIO)
                    val rimWidth = (dim * RIM_STROKE_RATIO).coerceAtLeast(1.5f)
                    val center = Offset(size.width / 2f, size.height / 2f)

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                paper.copy(alpha = 0.14f),
                                paper.copy(alpha = 0.04f),
                                Color.Transparent,
                            ),
                        ),
                        cornerRadius = corner,
                    )

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                paper.copy(alpha = 0.10f),
                                Color.Transparent,
                            ),
                            endY = size.height * 0.48f,
                        ),
                        cornerRadius = corner,
                    )

                    val outerRimBrush = when (face) {
                        BubbleFace.Listening -> Brush.verticalGradient(
                            colors = listOf(firuzeh, firuzehDeep),
                        )
                        BubbleFace.Error -> Brush.verticalGradient(
                            colors = listOf(errorColor, errorColor.copy(alpha = 0.7f)),
                        )
                        else -> Brush.verticalGradient(
                            colors = listOf(
                                paper.copy(alpha = 0.30f),
                                paper.copy(alpha = 0.08f),
                            ),
                        )
                    }
                    val outerStroke = if (face == BubbleFace.Listening) rimWidth * 1.8f else rimWidth
                    drawRoundRect(
                        brush = outerRimBrush,
                        topLeft = Offset(outerStroke / 2f, outerStroke / 2f),
                        size = Size(size.width - outerStroke, size.height - outerStroke),
                        cornerRadius = CornerRadius(
                            (corner.x - outerStroke / 2f).coerceAtLeast(0f),
                            (corner.y - outerStroke / 2f).coerceAtLeast(0f),
                        ),
                        style = Stroke(width = outerStroke),
                    )

                    val middleRadius = when (face) {
                        BubbleFace.Listening -> dim * (0.37f + 0.045f * animatedLevel)
                        else -> dim * 0.385f
                    }
                    val middleFill = when (face) {
                        BubbleFace.Listening -> firuzeh.copy(alpha = 0.22f)
                        BubbleFace.Error -> errorColor.copy(alpha = 0.18f)
                        else -> paper.copy(alpha = 0.09f)
                    }
                    val middleRim = when (face) {
                        BubbleFace.Listening -> firuzeh.copy(alpha = 0.50f)
                        BubbleFace.Error -> errorColor.copy(alpha = 0.42f)
                        else -> paper.copy(alpha = 0.16f)
                    }
                    drawCircle(color = middleFill, radius = middleRadius, center = center)
                    drawCircle(
                        color = middleRim,
                        radius = middleRadius,
                        center = center,
                        style = Stroke(width = rimWidth * 0.85f),
                    )

                    val innerRadius = dim * 0.295f
                    when (face) {
                        BubbleFace.Ready -> {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        paper.copy(alpha = 0.18f),
                                        paper.copy(alpha = 0.07f),
                                    ),
                                    center = Offset(center.x - innerRadius * 0.25f, center.y - innerRadius * 0.3f),
                                    radius = innerRadius * 1.45f,
                                ),
                                radius = innerRadius,
                                center = center,
                            )
                            drawCircle(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        paper.copy(alpha = 0.38f),
                                        paper.copy(alpha = 0.10f),
                                    ),
                                    startY = center.y - innerRadius,
                                    endY = center.y + innerRadius,
                                ),
                                radius = innerRadius,
                                center = center,
                                style = Stroke(width = rimWidth * 0.9f),
                            )

                            // Harf's 5-bar H-voice mark: Paper outer stems, Firuzeh voice crossbar.
                            drawHarfMark(
                                stemColor = paper,
                                voiceColor = firuzeh,
                                center = center,
                                maxWidth = innerRadius * 1.24f,
                                maxHeight = innerRadius * 1.12f,
                            )
                        }

                        BubbleFace.Listening -> {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(firuzeh, firuzehDeep),
                                    center = Offset(center.x - innerRadius * 0.2f, center.y - innerRadius * 0.25f),
                                    radius = innerRadius * 1.35f,
                                ),
                                radius = innerRadius,
                                center = center,
                            )
                            drawCircle(
                                color = paper.copy(alpha = 0.30f),
                                radius = innerRadius,
                                center = center,
                                style = Stroke(width = rimWidth * 0.85f),
                            )
                        }

                        BubbleFace.Busy -> {
                            drawCircle(
                                color = paper.copy(alpha = 0.12f),
                                radius = innerRadius,
                                center = center,
                            )
                        }

                        BubbleFace.Error -> {
                            drawCircle(
                                color = errorContainer,
                                radius = innerRadius,
                                center = center,
                            )
                        }
                    }
                }

                when (face) {
                    BubbleFace.Ready -> Unit
                    BubbleFace.Listening -> LevelBars(
                        color = ink,
                        level = animatedLevel,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    BubbleFace.Busy -> CircularProgressIndicator(
                        color = firuzeh,
                        strokeWidth = HarfSpacing.xxs,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                    BubbleFace.Error -> Icon(
                        painterResource(R.drawable.ic_error),
                        contentDescription = null,
                        tint = onErrorContainer,
                        modifier = Modifier.size(HarfSize.iconSm),
                    )
                }
            }
        }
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
private const val OUTER_CORNER_RATIO = 0.285f
private const val RIM_STROKE_RATIO = 0.022f
private const val MARK_GAP_RATIO = 11f / 28f
private val HARF_MARK_BARS = listOf(1f, 52f / 184f, 88f / 184f, 52f / 184f, 1f)
private val BAR_HEIGHTS = listOf(0.4f, 0.85f, 0.55f, 1f, 0.3f)

@Preview(name = "Ready")
@Composable
private fun BubbleReady() {
    HarfTheme(darkTheme = false) { Bubble(BubbleFace.Ready, onTap = {}) }
}

@Preview(name = "Ready, dark")
@Composable
private fun BubbleReadyDark() {
    HarfTheme(darkTheme = true) { Bubble(BubbleFace.Ready, onTap = {}) }
}

@Preview(name = "Listening")
@Composable
private fun BubbleListening() {
    HarfTheme(darkTheme = false) { Bubble(BubbleFace.Listening, onTap = {}) }
}

@Preview(name = "Listening, dark")
@Composable
private fun BubbleListeningDark() {
    HarfTheme(darkTheme = true) { Bubble(BubbleFace.Listening, onTap = {}) }
}
