package com.afshinjalili.harf.ui.dictation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.afshinjalili.harf.R
import com.afshinjalili.harf.accessibility.ScreenGeometry
import com.afshinjalili.harf.ui.theme.HarfTheme
import kotlin.math.hypot

/** Bottom drop targets shown only while dragging the floating Bubble (like Android Chat Heads). */
enum class BubbleDragAction {
    Settings,
    Hide,
    HideInApp,
}

/**
 * Computes which bottom drag action target (if any) the pointer at ([rawX], [rawY]) is hovering over.
 * Uses fixed LTR slot geometry matching [DragActionBar] so hit-testing stays 100% aligned in both
 * LTR and RTL locales and across portrait/landscape rotations.
 */
fun hitTestBubbleDragAction(
    screen: ScreenGeometry,
    rawX: Float,
    rawY: Float,
    showHideInApp: Boolean,
): BubbleDragAction? {
    val actions = dragActionOrder(showHideInApp)
    val density = screen.density
    val bottomMarginPx = DRAG_BAR_BOTTOM_MARGIN_DP * density
    // Center of the target circles sits above the bottom margin + label height + circle radius.
    val circleCenterY = screen.height - bottomMarginPx - (DRAG_LABEL_AREA_DP + DRAG_CIRCLE_DP / 2f) * density
    val slotPitchPx = (DRAG_SLOT_WIDTH_DP + DRAG_SLOT_GAP_DP) * density
    val hitRadiusPx = DRAG_HIT_RADIUS_DP * density
    val centerX = screen.width / 2f
    val halfSpan = (actions.size - 1) / 2f

    var bestAction: BubbleDragAction? = null
    var bestDist = Float.MAX_VALUE
    actions.forEachIndexed { index, action ->
        val slotCenterX = centerX + (index - halfSpan) * slotPitchPx
        val dist = hypot((rawX - slotCenterX).toDouble(), (rawY - circleCenterY).toDouble()).toFloat()
        if (dist <= hitRadiusPx && dist < bestDist) {
            bestDist = dist
            bestAction = action
        }
    }
    return bestAction
}

private fun dragActionOrder(showHideInApp: Boolean): List<BubbleDragAction> = if (showHideInApp) {
    listOf(BubbleDragAction.Settings, BubbleDragAction.Hide, BubbleDragAction.HideInApp)
} else {
    listOf(BubbleDragAction.Settings, BubbleDragAction.Hide)
}

/** Floating bottom drop targets revealed only while the user drags the floating Bubble. */
@Composable
fun DragActionBar(
    hoveredAction: BubbleDragAction?,
    showHideInApp: Boolean,
    modifier: Modifier = Modifier,
) {
    val actions = dragActionOrder(showHideInApp)
    val originalDirection = LocalLayoutDirection.current
    // Keep slot order in physical LTR so hitTestBubbleDragAction matches 1:1 in RTL locales too.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = DRAG_BAR_BOTTOM_MARGIN_DP.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(DRAG_SLOT_GAP_DP.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.Bottom,
        ) {
            actions.forEach { action ->
                CompositionLocalProvider(LocalLayoutDirection provides originalDirection) {
                    DragActionTarget(
                        action = action,
                        hovered = hoveredAction == action,
                    )
                }
            }
        }
    }
}

@Composable
private fun DragActionTarget(
    action: BubbleDragAction,
    hovered: Boolean,
) {
    @DrawableRes val iconRes = when (action) {
        BubbleDragAction.Settings -> R.drawable.ic_settings
        BubbleDragAction.Hide -> R.drawable.ic_close
        BubbleDragAction.HideInApp -> R.drawable.ic_block
    }
    @StringRes val labelRes = when (action) {
        BubbleDragAction.Settings -> R.string.bubble_drag_settings
        BubbleDragAction.Hide -> R.string.bubble_drag_hide
        BubbleDragAction.HideInApp -> R.string.bubble_drag_hide_app
    }
    val destructive = action != BubbleDragAction.Settings

    val scale by animateFloatAsState(
        targetValue = if (hovered) 1.18f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "drag_target_scale",
    )
    val containerColor by animateColorAsState(
        targetValue = when {
            hovered && destructive -> MaterialTheme.colorScheme.error
            hovered -> HarfTheme.colors.brandFiruzeh
            else -> HarfTheme.colors.brandInk.copy(alpha = 0.90f)
        },
        animationSpec = tween(durationMillis = 150),
        label = "drag_target_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            hovered && destructive -> MaterialTheme.colorScheme.onError
            hovered -> HarfTheme.colors.brandInk
            else -> HarfTheme.colors.brandPaper
        },
        animationSpec = tween(durationMillis = 150),
        label = "drag_target_fg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            hovered && destructive -> MaterialTheme.colorScheme.error
            hovered -> HarfTheme.colors.brandFiruzeh
            else -> HarfTheme.colors.brandPaper.copy(alpha = 0.24f)
        },
        animationSpec = tween(durationMillis = 150),
        label = "drag_target_border",
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(DRAG_SLOT_WIDTH_DP.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = containerColor,
            contentColor = contentColor,
            border = BorderStroke(if (hovered) 1.5.dp else 1.dp, borderColor),
            modifier = Modifier
                .size(DRAG_CIRCLE_DP.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = stringResource(labelRes),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Surface(
            shape = CircleShape,
            color = HarfTheme.colors.brandInk.copy(alpha = if (hovered) 0.92f else 0.72f),
            contentColor = HarfTheme.colors.brandPaper,
        ) {
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (hovered) FontWeight.SemiBold else FontWeight.Medium,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

private const val DRAG_CIRCLE_DP = 52f
private const val DRAG_SLOT_WIDTH_DP = 88f
private const val DRAG_SLOT_GAP_DP = 14f
private const val DRAG_BAR_BOTTOM_MARGIN_DP = 44f
private const val DRAG_LABEL_AREA_DP = 28f
private const val DRAG_HIT_RADIUS_DP = 54f
