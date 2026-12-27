package com.afshinjalili.harf.accessibility

import com.afshinjalili.harf.settings.BubblePosition
import com.afshinjalili.harf.settings.BubbleSize
import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing
import kotlin.math.roundToInt

/** The screen, in pixels: its size, the top inset of the status bar and cutout, and its direction. */
data class ScreenGeometry(val width: Int, val height: Int, val topInset: Int, val density: Float, val rtl: Boolean)

/** A rectangle on the screen, in pixels. */
data class ScreenBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Where the Card goes: [x] and [width], and either its top edge or its bottom edge at [edge]. */
data class CardPlacement(val x: Int, val width: Int, val edge: Int, val anchoredBelow: Boolean)

/** Where the Bubble's window and the Card's window go, in screen pixels. */
data class OverlayPlacement(val bubbleX: Int, val bubbleY: Int, val card: CardPlacement)

/** Pixel size (width and height) of the Bubble's overlay window, including shadow room. */
fun bubbleWindowSizePx(density: Float, size: BubbleSize = BubbleSize.Medium): Int =
    (((HarfSize.bubble.value + 2f * HarfSpacing.sm.value) * size.scale) * density).roundToInt()

/** Clamps a Bubble overlay window's top-left corner inside [screen]'s safe bounds. */
fun clampBubblePosition(
    screen: ScreenGeometry,
    x: Int,
    y: Int,
    size: BubbleSize = BubbleSize.Medium,
): Pair<Int, Int> {
    val window = bubbleWindowSizePx(screen.density, size)
    val clampedX = x.coerceIn(0, (screen.width - window).coerceAtLeast(0))
    val clampedY = y.coerceIn(screen.topInset, (screen.height - window).coerceAtLeast(screen.topInset))
    return clampedX to clampedY
}

/**
 * Snaps a released Bubble horizontally to the nearest left or right screen edge (like iOS
 * AssistiveTouch), honoring a brisk horizontal flick [velocityX] (px/s), while keeping [y] safely
 * inside vertical screen bounds.
 */
fun snapBubbleToEdge(
    screen: ScreenGeometry,
    x: Int,
    y: Int,
    velocityX: Float = 0f,
    size: BubbleSize = BubbleSize.Medium,
): Pair<Int, Int> {
    val window = bubbleWindowSizePx(screen.density, size)
    val maxX = (screen.width - window).coerceAtLeast(0)
    val flickThreshold = FLICK_VELOCITY_DP_PER_SEC * screen.density
    val targetX = when {
        velocityX <= -flickThreshold -> 0
        velocityX >= flickThreshold -> maxX
        else -> {
            val centerX = x + window / 2
            if (centerX < screen.width / 2) 0 else maxX
        }
    }
    val targetY = y.coerceIn(screen.topInset, (screen.height - window).coerceAtLeast(screen.topInset))
    return targetX to targetY
}

/** Whether a Bubble window at [x] is docked against the left edge of [screen]. */
fun isBubbleDockedLeft(
    screen: ScreenGeometry,
    x: Int,
    size: BubbleSize = BubbleSize.Medium,
): Boolean {
    val window = bubbleWindowSizePx(screen.density, size)
    return x + window / 2 < screen.width / 2
}

/**
 * Clamps a dragged Card window inside [screen]'s bounds, handling both `Gravity.TOP` and
 * `Gravity.BOTTOM` vertical anchors.
 */
fun clampCardPosition(
    screen: ScreenGeometry,
    cardWidth: Int,
    cardHeight: Int,
    x: Int,
    y: Int,
    anchoredBelow: Boolean,
): Pair<Int, Int> {
    val margin = (HarfSpacing.xs.value * screen.density).toInt()
    val maxX = (screen.width - cardWidth - margin).coerceAtLeast(margin)
    val clampedX = x.coerceIn(margin, maxX)
    val effectiveHeight = cardHeight.coerceAtLeast(1)
    val clampedY = if (anchoredBelow) {
        val minY = screen.topInset + margin
        val maxY = (screen.height - effectiveHeight - margin).coerceAtLeast(minY)
        y.coerceIn(minY, maxY)
    } else {
        // Gravity.BOTTOM: y is the distance from the bottom of the screen to the Card's bottom edge.
        val minBottomOffset = margin
        val maxBottomOffset = (screen.height - screen.topInset - effectiveHeight - margin).coerceAtLeast(minBottomOffset)
        y.coerceIn(minBottomOffset, maxBottomOffset)
    }
    return clampedX to clampedY
}

/** Default screen position for the Bubble before the user has ever dragged it (docked to edge). */
fun defaultBubblePosition(screen: ScreenGeometry, size: BubbleSize = BubbleSize.Medium): Pair<Int, Int> {
    val window = bubbleWindowSizePx(screen.density, size)
    val x = if (screen.rtl) 0 else (screen.width - window).coerceAtLeast(0)
    val y = (screen.height * DEFAULT_BUBBLE_Y_FRACTION).toInt() - window / 2
    return clampBubblePosition(screen, x, y, size)
}

/**
 * Resolves the Bubble's fixed screen position: always keeps [saved] clamped inside [screen].
 * Legacy Pair overload retained for tests.
 */
fun resolveBubblePosition(screen: ScreenGeometry, saved: Pair<Int, Int>?): Pair<Int, Int> =
    if (saved != null) clampBubblePosition(screen, saved.first, saved.second) else defaultBubblePosition(screen)

/**
 * Rotation-safe Bubble placement: always docks flush against the saved left/right edge of the
 * current [screen] (so rotating portrait <-> landscape never leaves the Bubble stranded in the
 * middle of the screen) and preserves the relative vertical height via [BubblePosition.yFraction].
 */
fun resolveDockedBubblePosition(
    screen: ScreenGeometry,
    saved: BubblePosition?,
    size: BubbleSize = BubbleSize.Medium,
): Pair<Int, Int> {
    if (saved == null) return defaultBubblePosition(screen, size)
    val window = bubbleWindowSizePx(screen.density, size)
    val maxX = (screen.width - window).coerceAtLeast(0)
    val dockLeft = saved.dockLeft ?: isBubbleDockedLeft(screen, saved.xPx, size)
    val x = if (dockLeft) 0 else maxX
    val usableHeight = (screen.height - screen.topInset - window).coerceAtLeast(0)
    val y = if (saved.yFraction != null) {
        screen.topInset + (usableHeight * saved.yFraction.coerceIn(0f, 1f)).roundToInt()
    } else {
        saved.yPx.coerceIn(screen.topInset, screen.topInset + usableHeight)
    }
    return x to y
}

/** Captures a rotation-safe [BubblePosition] snapshot from a committed top-left coordinate. */
fun createBubblePosition(
    screen: ScreenGeometry,
    x: Int,
    y: Int,
    size: BubbleSize = BubbleSize.Medium,
): BubblePosition {
    val window = bubbleWindowSizePx(screen.density, size)
    val dockLeft = isBubbleDockedLeft(screen, x, size)
    val usableHeight = (screen.height - screen.topInset - window).coerceAtLeast(1)
    val yFraction = ((y - screen.topInset).toFloat() / usableHeight.toFloat()).coerceIn(0f, 1f)
    return BubblePosition(xPx = x, yPx = y, dockLeft = dockLeft, yFraction = yFraction)
}

/**
 * Places the Card relative to [field] on [screen] without moving the Bubble. When the Bubble
 * happens to sit directly above [field] and there is room above the Bubble, anchors the Card just
 * above the Bubble; otherwise places it above [field] (or below when near the top of the screen).
 */
fun placeCard(screen: ScreenGeometry, field: ScreenBox, bubbleY: Int): CardPlacement {
    fun px(dp: Float) = (dp * screen.density).toInt()
    val inset = px(HarfSpacing.sm.value)
    val window = bubbleWindowSizePx(screen.density)
    val gap = px(HarfSpacing.sm.value) - inset
    val cardWidth = minOf(screen.width - 2 * px(HarfSpacing.md.value), px(HarfSize.cardMaxWidth.value))
    val cardX = (screen.width - cardWidth) / 2
    val bubbleRightAboveField = bubbleY < field.top &&
        (field.top - (bubbleY + window)) in (-window / 2)..px(BUBBLE_NEAR_FIELD_DP)
    return when {
        bubbleRightAboveField && bubbleY - screen.topInset >= px(CARD_ROOM_DP) ->
            CardPlacement(cardX, cardWidth, edge = bubbleY, anchoredBelow = false)
        field.top - gap - screen.topInset >= px(CARD_ROOM_DP) ->
            CardPlacement(cardX, cardWidth, edge = field.top - gap, anchoredBelow = false)
        else ->
            CardPlacement(cardX, cardWidth, edge = field.bottom + gap, anchoredBelow = true)
    }
}

/**
 * Places the Bubble and the Card around the Target field [field] on [screen]. The Bubble sits at
 * the screen's end edge (left in RTL), just above the field, or below it when there is no room
 * above. The Card sits above the Bubble when there is room, otherwise below the field and Bubble.
 */
fun placeOverlays(screen: ScreenGeometry, field: ScreenBox): OverlayPlacement {
    fun px(dp: Float) = (dp * screen.density).toInt()
    val inset = px(HarfSpacing.sm.value)
    val window = bubbleWindowSizePx(screen.density)
    val edge = px(HarfSpacing.md.value) - inset
    val gap = px(HarfSpacing.sm.value) - inset

    val bubbleX = if (screen.rtl) edge else screen.width - edge - window
    val above = field.top - gap - window
    val bubbleAbove = above >= screen.topInset
    val bubbleY = if (bubbleAbove) above else (field.bottom + gap).coerceAtMost(screen.height - window)

    val cardWidth = minOf(screen.width - 2 * px(HarfSpacing.md.value), px(HarfSize.cardMaxWidth.value))
    val cardX = (screen.width - cardWidth) / 2
    val card = if (bubbleAbove && bubbleY - screen.topInset >= px(CARD_ROOM_DP)) {
        CardPlacement(cardX, cardWidth, edge = bubbleY, anchoredBelow = false)
    } else {
        CardPlacement(cardX, cardWidth, edge = maxOf(field.bottom + gap, if (bubbleAbove) 0 else bubbleY + window), anchoredBelow = true)
    }
    return OverlayPlacement(bubbleX, bubbleY, card)
}

private const val CARD_ROOM_DP = 200f
private const val DEFAULT_BUBBLE_Y_FRACTION = 0.48f
private const val BUBBLE_NEAR_FIELD_DP = 24f
private const val FLICK_VELOCITY_DP_PER_SEC = 420f
