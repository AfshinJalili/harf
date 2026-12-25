package com.afshinjalili.harf.accessibility

import com.afshinjalili.harf.ui.theme.HarfSize
import com.afshinjalili.harf.ui.theme.HarfSpacing

/** The screen, in pixels: its size, the top inset of the status bar and cutout, and its direction. */
data class ScreenGeometry(val width: Int, val height: Int, val topInset: Int, val density: Float, val rtl: Boolean)

/** A rectangle on the screen, in pixels. */
data class ScreenBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** Where the Card goes: [x] and [width], and either its top edge or its bottom edge at [edge]. */
data class CardPlacement(val x: Int, val width: Int, val edge: Int, val anchoredBelow: Boolean)

/** Where the Bubble's window and the Card's window go, in screen pixels. */
data class OverlayPlacement(val bubbleX: Int, val bubbleY: Int, val card: CardPlacement)

/** Pixel size (width and height) of the Bubble's overlay window, including shadow room. */
fun bubbleWindowSizePx(density: Float): Int =
    (HarfSize.bubble.value * density).toInt() + 2 * (HarfSpacing.sm.value * density).toInt()

/** Clamps a Bubble overlay window's top-left corner inside [screen]'s safe bounds. */
fun clampBubblePosition(screen: ScreenGeometry, x: Int, y: Int): Pair<Int, Int> {
    val window = bubbleWindowSizePx(screen.density)
    val clampedX = x.coerceIn(0, (screen.width - window).coerceAtLeast(0))
    val clampedY = y.coerceIn(screen.topInset, (screen.height - window).coerceAtLeast(screen.topInset))
    return clampedX to clampedY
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
