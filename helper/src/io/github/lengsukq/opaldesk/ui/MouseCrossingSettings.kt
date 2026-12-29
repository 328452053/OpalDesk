package io.github.lengsukq.opaldesk.ui

import android.hardware.input.InputManager
import android.view.InputDevice
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.external.AutomaticMouseCrossing
import io.github.lengsukq.opaldesk.external.DisplayPairGeometry
import io.github.lengsukq.opaldesk.external.DisplayPairLayout
import io.github.lengsukq.opaldesk.external.DisplayPairLayoutPolicy
import io.github.lengsukq.opaldesk.external.ExternalInputRescue
import io.github.lengsukq.opaldesk.external.ExternalTrackpadBridge
import io.github.lengsukq.opaldesk.external.MonitorSide
import io.github.lengsukq.opaldesk.external.GlobalMouseCrossingSession
import io.github.lengsukq.opaldesk.external.MouseCrossingController
import io.github.lengsukq.opaldesk.external.MouseTargetSelectionPolicy
import io.github.lengsukq.opaldesk.external.PairAlignment
import io.github.lengsukq.opaldesk.external.SavedDisplayPair
import io.github.lengsukq.opaldesk.prefs.MouseCrossingPrefs
import io.github.lengsukq.opaldesk.input.BetaPeripheralLockClient
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource
import kotlin.math.min
import kotlin.math.roundToInt

/** Both target selectors intercept Auto before a manual index can reach SET_MOUSE_TARGET. */
@Composable
internal fun MouseTargetSelector(
    local: String, external: String, automatic: Boolean, manual: Int, onManual: (Int) -> Unit,
) {
    val context = LocalContext.current
    OpalSegmentedRow(
        options = listOf(local, external, stringResource(R.string.display_mouse_opt_auto)),
        selectedIndex = MouseTargetSelectionPolicy.index(automatic, manual),
        onSelect = { index ->
            if (index == MouseTargetSelectionPolicy.AUTO) AutomaticMouseCrossing.enable(context)
            else onManual(index)
        },
    )
}

@Composable
internal fun automaticMouseSummary(): String {
    val status by AutomaticMouseCrossing.availability.collectAsState()
    val state by MouseCrossingController.state.collectAsState()
    return stringResource(when {
        status == AutomaticMouseCrossing.Availability.CONFLICT -> R.string.mouse_cross_manual
        status == AutomaticMouseCrossing.Availability.MULTIPLE_DISPLAYS -> R.string.mouse_cross_displays
        status == AutomaticMouseCrossing.Availability.WAITING -> R.string.mouse_cross_wired
        status == AutomaticMouseCrossing.Availability.NO_MOUSE -> R.string.mouse_cross_empty
        state.failure == MouseTargetSelectionPolicy.Failure.NEEDS_EXTERNAL -> R.string.mouse_cross_need_external
        state.failure != null -> R.string.mouse_cross_failed
        state.global == GlobalMouseCrossingSession.Mode.ACTIVE -> R.string.mouse_cross_global_active
        state.global == GlobalMouseCrossingSession.Mode.FALLBACK -> R.string.mouse_cross_global_fallback
        status == AutomaticMouseCrossing.Availability.CHOOSE && state.selectedId == null -> R.string.mouse_cross_choose
        else -> R.string.mouse_cross_checking
    })
}

/** Shared by the phone and DeX Labs pages. */
@Composable
internal fun MouseCrossingSettings(precision: Boolean, modifier: Modifier = Modifier) {
    val ext by ExternalTrackpadBridge.sessionFlow.collectAsState()
    val rescue by ExternalInputRescue.session.collectAsState()
    val binding by BetaPeripheralLockClient.state.collectAsState()
    val state by MouseCrossingController.state.collectAsState()
    val automatic by MouseCrossingPrefs.automatic.collectAsState()
    val wired = ext.isPhysicalActive && !ext.isWirelessDisplay && !ext.isRemoteCastDisplay
    val unavailable = when {
        !wired -> R.string.mouse_cross_wired
        precision || binding.global || binding.pending || rescue != null -> R.string.mouse_cross_manual
        else -> null
    }
    val availability by AutomaticMouseCrossing.availability.collectAsState()
    val canSelect = !automatic || availability == AutomaticMouseCrossing.Availability.READY ||
        availability == AutomaticMouseCrossing.Availability.CHOOSE
    val devices = if (unavailable == null && canSelect) rememberMice() else emptyList()
    val message = unavailable ?: when {
        devices.isEmpty() -> R.string.mouse_cross_empty
        state.failure != null -> R.string.mouse_cross_failed
        else -> R.string.mouse_cross_hint
    }
    val context = LocalContext.current
    OpalGlassCard(modifier = modifier.fillMaxWidth(), cornerRadius = 18.dp, contentPadding = PaddingValues(12.dp)) {
        OpalText(stringResource(R.string.mouse_cross_title), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        OpalText(if (automatic) automaticMouseSummary() else stringResource(message), fontSize = 11.sp,
            color = if (state.failure != null) OpalPalette.AccentAmber else OpalPalette.TextSecondary)
        devices.forEach { device ->
            val selected = state.selectedId == device.id
            val detail = when {
                !selected -> ""
                state.displayId == null -> stringResource(R.string.mouse_cross_checking)
                else -> stringResource(R.string.mouse_cross_active, stringResource(
                    if (state.displayId == 0) R.string.mouse_cross_host else R.string.mouse_cross_external))
            }
            OpalSwitchRow(
                title = stringResource(R.string.mouse_cross_device, device.name, device.id),
                subtitle = detail, checked = selected,
                onCheckedChange = {
                    if (it) MouseCrossingController.select(context, device)
                    else {
                        MouseCrossingPrefs.setAutomatic(context, false)
                        MouseCrossingController.stop()
                    }
                },
            )
        }
        if (wired) {
            Spacer(Modifier.height(4.dp))
            OpalText(stringResource(R.string.mouse_cross_side), fontSize = 12.sp, color = OpalPalette.TextSecondary)
            OpalText(stringResource(R.string.mouse_cross_drag_hint), fontSize = 11.sp, color = OpalPalette.TextSecondary)
            val saved by MouseCrossingPrefs.pair.collectAsState()
            val sizes = rememberDisplayPairSizes(ext.displayId)
            val layout = saved.restore(sizes.host.width, sizes.host.height, sizes.external.width, sizes.external.height)
            fun update(next: DisplayPairLayout) {
                if (ExternalTrackpadBridge.sessionFlow.value.displayId != ext.displayId) return
                MouseCrossingPrefs.setPair(context, SavedDisplayPair.capture(next,
                    sizes.host.width, sizes.host.height, sizes.external.width, sizes.external.height))
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                DisplayPairPreview(
                    hostW = sizes.host.width,
                    hostH = sizes.host.height,
                    extW = sizes.external.width,
                    extH = sizes.external.height,
                    layout = layout,
                    active = state.displayId,
                    onLayoutChange = ::update,
                )
                OpalSegmentedRow(
                    options = listOf(stringResource(R.string.mouse_cross_left), stringResource(R.string.mouse_cross_right),
                        stringResource(R.string.mouse_cross_above), stringResource(R.string.mouse_cross_below)),
                    selectedIndex = layout.side.ordinal,
                    onSelect = { update(layout.withSide(MonitorSide.entries[it])) },
                )
                Spacer(Modifier.height(4.dp))
                OpalText(stringResource(R.string.mouse_cross_align), fontSize = 12.sp, color = OpalPalette.TextSecondary)
                OpalSegmentedRow(
                    options = listOf(
                        stringResource(R.string.mouse_cross_align_start),
                        stringResource(R.string.mouse_cross_align_center),
                        stringResource(R.string.mouse_cross_align_end),
                    ),
                    selectedIndex = if (layout.offsetPx == null) layout.alignment.ordinal else -1,
                    onSelect = { update(layout.withAlignment(PairAlignment.entries[it])) },
                )
            }
        }
    }
}

@Composable
private fun rememberMice(): List<InputDevice> {
    val context = LocalContext.current
    var devices by remember { mutableStateOf(emptyList<InputDevice>()) }
    DisposableEffect(context) {
        val manager = context.getSystemService(InputManager::class.java)
        fun refresh() { devices = AutomaticMouseCrossing.devices(manager) }
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = refresh()
            override fun onInputDeviceChanged(deviceId: Int) = refresh()
            override fun onInputDeviceRemoved(deviceId: Int) = refresh()
        }
        manager?.registerInputDeviceListener(listener, null)
        refresh()
        onDispose { manager?.unregisterInputDeviceListener(listener) }
    }
    return devices
}

/** Only a completed drag changes the real arrangement; rotation or gesture cancellation discards this. */
private data class DisplayPairDrag(
    val origin: DisplayPairGeometry,
    val scale: Float,
    val delta: Offset,
    val preview: DisplayPairLayout,
)

@Composable
private fun DisplayPairPreview(
    hostW: Int,
    hostH: Int,
    extW: Int,
    extH: Int,
    layout: DisplayPairLayout,
    active: Int?,
    onLayoutChange: (DisplayPairLayout) -> Unit,
) {
    val density = LocalDensity.current
    val currentCallback by rememberUpdatedState(onLayoutChange)
    var drag by remember(hostW, hostH, extW, extH, layout) { mutableStateOf<DisplayPairDrag?>(null) }
    val previewLayout = drag?.preview ?: layout
    val geometry = remember(hostW, hostH, extW, extH, previewLayout) {
        DisplayPairLayoutPolicy.resolve(hostW, hostH, extW, extH, previewLayout)
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(156.dp).padding(vertical = 8.dp)
            .background(OpalPalette.ChipFill.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .border(1.dp, OpalPalette.BorderHairline, RoundedCornerShape(14.dp)),
    ) {
        val availW = with(density) { maxWidth.toPx() }
        val availH = with(density) { maxHeight.toPx() }
        val fitBounds = drag?.origin?.unionBounds ?: geometry.unionBounds
        val scale = drag?.scale ?: run {
            val raw = min((availW * 0.80f) / fitBounds.width.coerceAtLeast(1), (availH * 0.80f) / fitBounds.height.coerceAtLeast(1))
            if (raw.isFinite() && raw > 0f) raw else 0.05f
        }
        val currentScale by rememberUpdatedState(scale)
        val offsetX = (availW - fitBounds.width * scale) / 2f
        val offsetY = (availH - fitBounds.height * scale) / 2f

        fun leftOf(left: Int) = offsetX + (left - fitBounds.left) * scale
        fun topOf(top: Int) = offsetY + (top - fitBounds.top) * scale

        @Composable
        fun ScreenRect(
            host: Boolean,
            left: Float,
            top: Float,
            w: Float,
            h: Float,
            modifier: Modifier = Modifier,
        ) {
            val highlight = active != null && (active == 0) == host
            val ink = if (highlight) OpalPalette.AccentBlue else OpalPalette.TextSecondary
            val shape = RoundedCornerShape(8.dp)
            val vertical = geometry.isVerticalSeam()
            val seamThickness = with(density) { 3.5.dp.toPx() }
            val seam = geometry.usableSeam(host)
            val seamOffset = seam.start * scale
            val seamLength = seam.length * scale
            val face = previewLayout.side.facing(host)
            Box(
                modifier = Modifier
                    .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .size(with(density) { w.toDp() }, with(density) { h.toDp() })
                    .then(modifier)
                    .background(ink.copy(alpha = if (highlight) 0.16f else 0.09f), shape)
                    .border(if (highlight) 1.5.dp else 1.dp, if (highlight) ink else OpalPalette.BorderHairline, shape),
            ) {
                OpalText(
                    stringResource(if (host) R.string.mouse_cross_host else R.string.mouse_cross_external),
                    color = ink,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 4.dp),
                )
                if (seamLength > 0f) {
                    val sx = when (face) { MonitorSide.LEFT -> 0f; MonitorSide.RIGHT -> (w - seamThickness).coerceAtLeast(0f); else -> seamOffset }
                    val sy = when (face) { MonitorSide.ABOVE -> 0f; MonitorSide.BELOW -> (h - seamThickness).coerceAtLeast(0f); else -> seamOffset }
                    val sw = if (vertical) seamThickness else seamLength
                    val sh = if (vertical) seamLength else seamThickness
                    Box(
                        Modifier.offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }
                            .size(with(density) { sw.toDp() }, with(density) { sh.toDp() })
                            .background(OpalPalette.AccentEmerald, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }

        ScreenRect(
            host = true,
            left = leftOf(geometry.hostRect.left),
            top = topOf(geometry.hostRect.top),
            w = geometry.hostRect.width * scale,
            h = geometry.hostRect.height * scale,
        )
        ScreenRect(
            host = false,
            left = leftOf(geometry.externalRect.left),
            top = topOf(geometry.externalRect.top),
            w = geometry.externalRect.width * scale,
            h = geometry.externalRect.height * scale,
            modifier = Modifier.pointerInput(hostW, hostH, extW, extH, layout) {
                detectDragGestures(
                    onDragStart = {
                        val origin = DisplayPairLayoutPolicy.resolve(hostW, hostH, extW, extH, layout)
                        drag = DisplayPairDrag(origin, currentScale, Offset.Zero, layout)
                    },
                    onDragEnd = {
                        val chosen = drag?.preview
                        drag = null
                        if (chosen != null && chosen != layout) currentCallback(chosen)
                    },
                    onDragCancel = { drag = null },
                    onDrag = { change, dragAmount ->
                        val activeDrag = drag
                        if (activeDrag != null) {
                            change.consume()
                            val delta = activeDrag.delta + dragAmount
                            val next = DisplayPairLayoutPolicy.layoutFromDrag(
                                hostW, hostH, extW, extH, activeDrag.origin,
                                delta.x / activeDrag.scale, delta.y / activeDrag.scale,
                            )
                            drag = activeDrag.copy(delta = delta, preview = next)
                        }
                    },
                )
            },
        )
    }
}
