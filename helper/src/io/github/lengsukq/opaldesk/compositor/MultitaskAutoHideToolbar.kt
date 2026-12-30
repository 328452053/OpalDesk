package io.github.lengsukq.opaldesk.compositor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import io.github.lengsukq.opaldesk.ui.DesktopMotionStyle
import io.github.lengsukq.opaldesk.ui.LocalDesktopChromeAppearance
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.ui.OpalPalette
import io.github.lengsukq.opaldesk.ui.OpalShapes
import io.github.lengsukq.opaldesk.ui.packStringResource
import kotlinx.coroutines.delay

/** The native panes reserve only the collapsed handle. Revealing the overlay never
 * resizes or reacquires a VD and the hidden toolbar cannot intercept app touches. */
@Composable
internal fun MultitaskAutoHideToolbar(ui: WorkspaceUiState, layout: MultitaskLayout,
    expandedHeight: Dp, content: @Composable (Modifier) -> Unit) {
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var tapped by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    val heldOpen = hovered || pressed || ui.multitask.interacting ||
        ui.multitask.launchInProgress || ui.hasAnyOpenOverlay() || layout.primary == null
    LaunchedEffect(heldOpen, tapped) {
        if (heldOpen || tapped) revealed = true
        if (!heldOpen) {
            delay(2400)
            revealed = false
            tapped = false
        }
    }
    val handleHeight = with(density) { layout.toolbar.height.toDp() }
    val label = packStringResource(R.string.multitask_reveal_toolbar)
    val appearance = LocalDesktopChromeAppearance.current
    val style = if (revealed) DesktopMotionStyle.RAIL_REVEAL else DesktopMotionStyle.PANEL_EXIT
    val fraction = animateFloatAsState(if (revealed) 1f else 0f, style.spec(appearance), label = "multitaskToolbar")
    fun progress() = if (appearance.speed == 0) { if (revealed) 1f else 0f } else fraction.value
    val watch = Modifier.hoverable(interaction).pointerInput(Unit) {
        try {
            awaitPointerEventScope {
                while (true) pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
            }
        } finally { pressed = false }
    }
    // Always measure chrome at the destination. Only a placed live child may intercept input.
    // The native pane reserve stays at layout.toolbar.height; this overlay never changes it.
    Box(Modifier.offset { IntOffset(0, layout.toolbar.top) }.fillMaxWidth().height(expandedHeight).clipToBounds()) {
        val retain by remember(revealed, appearance.speed) { derivedStateOf { revealed || progress() > 0f } }
        val live by remember(revealed, appearance.speed) { derivedStateOf { revealed && progress() > 0f } }
        if (retain) PanelExitLayer(live, ::progress, Modifier.fillMaxWidth().height(expandedHeight).graphicsLayer {
            translationY = -(expandedHeight - handleHeight).toPx() * (1f - progress())
        }) {
            if (live) content(Modifier.fillMaxSize().then(watch).multitaskBarGlass())
        }
        if (!revealed) {
            Box(Modifier.fillMaxWidth().height(handleHeight).then(watch)
                .clickable(role = Role.Button, onClickLabel = label) {
                    tapped = true
                    revealed = true
                }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(64.dp, 5.dp).graphicsLayer { alpha = 1f - progress() }
                    .background(OpalPalette.TextSecondary, OpalShapes.capsule))
            }
        }
    }
}
