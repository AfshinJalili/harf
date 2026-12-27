package com.afshinjalili.harf.accessibility

import com.afshinjalili.harf.settings.BubblePosition
import com.afshinjalili.harf.settings.BubbleSize
import com.afshinjalili.harf.ui.dictation.BubbleDragAction
import com.afshinjalili.harf.ui.dictation.hitTestBubbleDragAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `a saved Bubble position stays exactly where the user left it across fields and layouts`() {
        val leftSide = 8 to 420
        assertEquals(leftSide, resolveBubblePosition(phone, leftSide))
        assertEquals(leftSide, resolveBubblePosition(phone.copy(rtl = true), leftSide))
    }

    @Test
    fun `placeCard anchors above the field without moving a user-placed Bubble`() {
        val card = placeCard(phone, ScreenBox(left = 16, top = 500, right = 384, bottom = 560), bubbleY = 120)
        assertEquals(CardPlacement(x = 12, width = 376, edge = 500, anchoredBelow = false), card)

        val cardBelow = placeCard(phone, ScreenBox(left = 16, top = 100, right = 384, bottom = 160), bubbleY = 400)
        assertEquals(CardPlacement(x = 12, width = 376, edge = 160, anchoredBelow = true), cardBelow)
    }

    @Test
    fun `snapBubbleToEdge docks smoothly to the nearest horizontal screen edge`() {
        assertEquals(0 to 300, snapBubbleToEdge(phone, 110, 300))
        assertEquals((400 - 72) to 300, snapBubbleToEdge(phone, 240, 300))
        assertEquals(0 to 24, snapBubbleToEdge(phone, -50, -10))
        // Brisk flick overrides proximity (like iOS AssistiveTouch).
        assertEquals(0 to 300, snapBubbleToEdge(phone, 240, 300, velocityX = -900f))
        assertEquals((400 - 72) to 300, snapBubbleToEdge(phone, 110, 300, velocityX = 900f))
    }

    @Test
    fun `clampCardPosition keeps dragged Card inside screen for both top and bottom anchors`() {
        assertEquals(4 to 28, clampCardPosition(phone, cardWidth = 376, cardHeight = 160, x = -20, y = 0, anchoredBelow = true))
        assertEquals(4 to 4, clampCardPosition(phone, cardWidth = 376, cardHeight = 160, x = -20, y = -30, anchoredBelow = false))
        assertEquals(
            20 to (800 - 24 - 160 - 4),
            clampCardPosition(phone, cardWidth = 376, cardHeight = 160, x = 20, y = 900, anchoredBelow = false),
        )
    }

    @Test
    fun `resolveDockedBubblePosition snaps flush to edge across portrait and landscape rotation`() {
        val portrait = ScreenGeometry(width = 400, height = 800, topInset = 24, density = 1f, rtl = false)
        val landscape = ScreenGeometry(width = 800, height = 400, topInset = 24, density = 1f, rtl = false)

        val rightSaved = createBubblePosition(portrait, x = 400 - 72, y = 412, size = BubbleSize.Medium)
        val (landX, landY) = resolveDockedBubblePosition(landscape, rightSaved, BubbleSize.Medium)
        assertEquals(800 - 72, landX)
        assertTrue("Expected proportional y inside landscape bounds, got $landY", landY in 140..220)

        val leftSaved = createBubblePosition(portrait, x = 0, y = 412, size = BubbleSize.Large)
        val largeWin = bubbleWindowSizePx(1f, BubbleSize.Large)
        val (leftLandX, leftLandY) = resolveDockedBubblePosition(landscape, leftSaved, BubbleSize.Large)
        assertEquals(0, leftLandX)
        assertTrue(leftLandY in 24..(400 - largeWin))

        // Legacy BubblePosition without dockLeft still snaps flush to an edge instead of staying mid-screen.
        val legacyRight = BubblePosition(xPx = 328, yPx = 400)
        val (legacyLandX, _) = resolveDockedBubblePosition(landscape, legacyRight, BubbleSize.Medium)
        assertTrue("Legacy position must snap to 0 or right edge, got $legacyLandX", legacyLandX == 0 || legacyLandX == 800 - 72)
    }

    @Test
    fun `hitTestBubbleDragAction matches Settings, Hide, and HideInApp drop circles`() {
        val centerY = 800f - 44f - (28f + 26f)
        assertEquals(BubbleDragAction.Hide, hitTestBubbleDragAction(phone, rawX = 200f, rawY = centerY, showHideInApp = true))
        assertEquals(BubbleDragAction.Settings, hitTestBubbleDragAction(phone, rawX = 200f - 102f, rawY = centerY, showHideInApp = true))
        assertEquals(BubbleDragAction.HideInApp, hitTestBubbleDragAction(phone, rawX = 200f + 102f, rawY = centerY, showHideInApp = true))
        assertNull(hitTestBubbleDragAction(phone, rawX = 200f, rawY = 300f, showHideInApp = true))
    }
}
