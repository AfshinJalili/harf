package com.afshinjalili.harf.accessibility

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * At density 1, one pixel is one dp: the Bubble's window is 72 (56 and 8 of shadow room on each
 * side), it sits 12 from the screen's edge, and right on top of the field.
 */
class OverlayPlacementTest {
    private val phone = ScreenGeometry(width = 400, height = 800, topInset = 24, density = 1f, rtl = false)

    @Test
    fun `the Bubble sits at the end edge just above the field, and the Card above the Bubble`() {
        val placement = placeOverlays(phone, ScreenBox(left = 16, top = 500, right = 384, bottom = 560))

        assertEquals(400 - 4 - 72, placement.bubbleX)
        assertEquals(500 - 72, placement.bubbleY)
        assertEquals(CardPlacement(x = 12, width = 376, edge = 500 - 72, anchoredBelow = false), placement.card)
    }

    @Test
    fun `in right to left the Bubble sits at the left edge`() {
        val placement = placeOverlays(phone.copy(rtl = true), ScreenBox(left = 16, top = 500, right = 384, bottom = 560))

        assertEquals(4, placement.bubbleX)
    }

    @Test
    fun `a field under the status bar gets the Bubble below it, and the Card below the Bubble`() {
        val placement = placeOverlays(phone, ScreenBox(left = 16, top = 60, right = 384, bottom = 120))

        assertEquals(120, placement.bubbleY)
        assertEquals(CardPlacement(x = 12, width = 376, edge = 120 + 72, anchoredBelow = true), placement.card)
    }

    @Test
    fun `a field near the top with no room for the Card above puts the Card below the field`() {
        val placement = placeOverlays(phone, ScreenBox(left = 16, top = 150, right = 384, bottom = 210))

        assertEquals(150 - 72, placement.bubbleY)
        assertEquals(CardPlacement(x = 12, width = 376, edge = 210, anchoredBelow = true), placement.card)
    }

    @Test
    fun `on a wide screen the Card keeps its maximum width, centred`() {
        val tablet = ScreenGeometry(width = 1200, height = 800, topInset = 24, density = 1f, rtl = false)

        val placement = placeOverlays(tablet, ScreenBox(left = 16, top = 500, right = 1184, bottom = 560))

        assertEquals(560, placement.card.width)
        assertEquals((1200 - 560) / 2, placement.card.x)
    }

    @Test
    fun `positions scale with the density`() {
        val placement = placeOverlays(phone.copy(width = 1080, height = 2400, topInset = 72, density = 3f), ScreenBox(48, 1500, 1032, 1680))

        assertEquals(1080 - 12 - 216, placement.bubbleX)
        assertEquals(1500 - 216, placement.bubbleY)
    }

    @Test
    fun `clamping keeps a dragged Bubble inside screen bounds and below the status bar`() {
        assertEquals(0 to 24, clampBubblePosition(phone, -120, -40))
        assertEquals((400 - 72) to (800 - 72), clampBubblePosition(phone, 900, 1200))
        assertEquals(120 to 300, clampBubblePosition(phone, 120, 300))
    }
}
