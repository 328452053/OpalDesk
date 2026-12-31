package io.github.lengsukq.opaldesk.fileshelf

import android.content.Intent
import android.widget.Toast
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import io.github.lengsukq.opaldesk.ui.packStringResource as stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.*
import kotlinx.coroutines.launch

/** A shelf is a desktop surface, not a second window compositor. Only explicit drops dispatch. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileShelfOverlay(
    windows: List<CompositorWindow>, transfer: SessionShelf, visualBounds: (CompositorWindow) -> Rect?,
    onDismiss: () -> Unit,
    panelModifier: Modifier,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val stored by FileShelfStore.files.collectAsState()
    val files = transfer.items + stored
    val zh = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "zh"
    var dropped by remember(transfer) { mutableStateOf(transfer.pending) }
    SideEffect { transfer.pending = null }
    val latestWindows by rememberUpdatedState(windows)
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var panelBounds by remember { mutableStateOf<Rect?>(null) }
    val guard = remember { FileShelfDropGuard() }
    var drag by remember { mutableStateOf<FileShelfDropGuard.Gesture?>(null) }
    var highlighted by remember { mutableStateOf<CompositorWindow?>(null) }
    var dragPoint by remember { mutableStateOf<Offset?>(null) }
    val view = LocalView.current
    var delivering by remember { mutableStateOf(false) }
    var destinationRequest by remember { mutableStateOf<FileShelfTargetRequest?>(null) }
    var focusGeneration by remember { mutableLongStateOf(0L) }
    var search by remember { mutableStateOf("") }
    var dockLeft by remember { mutableStateOf(true) }
    val currentSelected by rememberUpdatedState(selected)
    val latestFiles by rememberUpdatedState(files)
    LaunchedEffect(Unit) { FileShelfStore.load(ctx) }
    LaunchedEffect(files) { selected = selected.intersect(files.map { it.id }.toSet()) }

    fun clearDrag(gesture: FileShelfDropGuard.Gesture) {
        if (drag !== gesture) return
        drag = null
        dragPoint = null
        highlighted = null
    }
    fun cancelDrag(gesture: FileShelfDropGuard.Gesture) {
        guard.cancel(gesture)
        clearDrag(gesture)
    }
    fun dispatchTo(window: CompositorWindow, payload: List<ShelfFile>, explicit: Boolean = false) {
        if (delivering || !view.hasWindowFocus()) return
        val generation = focusGeneration
        delivering = true
        scope.launch {
            try {
                val message = when (FileShelfDelivery.shareTo(ctx, window, payload, requireVerifiedTarget = explicit) {
                    view.hasWindowFocus() && focusGeneration == generation &&
                        (!explicit || latestWindows.any { FileShelfDropGuard.sameWindow(it, window) &&
                            FileShelfDelivery.isVerifiedTarget(it) })
                }) {
                    FileShelfDelivery.Result.REQUESTED -> R.string.file_shelf_dispatched
                    FileShelfDelivery.Result.UNAVAILABLE -> R.string.file_shelf_failed
                    FileShelfDelivery.Result.TARGET_CHANGED -> R.string.file_shelf_target_missing
                    FileShelfDelivery.Result.UNVERIFIED -> R.string.file_shelf_unverified
                    FileShelfDelivery.Result.NOT_ALLOWED -> R.string.file_shelf_target_failed
                }
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
            } finally { delivering = false }
        }
    }
    DisposableEffect(view) {
        val observer = view.viewTreeObserver
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            if (!focused) {
                focusGeneration++
                dropped = null
                drag?.let(::cancelDrag)
                destinationRequest = null
            }
        }
        observer.addOnWindowFocusChangeListener(listener)
        onDispose {
            if (observer.isAlive) observer.removeOnWindowFocusChangeListener(listener)
            drag?.let(::cancelDrag)
        }
    }

    fun targetAt(point: Offset): CompositorWindow? {
        if (panelBounds?.contains(point) != false) return null
        return shelfRecipient(view, latestWindows, point, visualBounds)
    }

    // A scene update may revoke the hint but may not select a new recipient under a stationary pointer.
    val currentDrag = drag
    val target = highlighted?.takeIf { FileShelfDropGuard.sameWindow(it, dragPoint?.let(::targetAt)) }
    Box(Modifier.fillMaxSize().zIndex(10_028f).onGloballyPositioned { rootOrigin = it.positionInRoot() }) {
        val bounds = target?.let(visualBounds)
        if (target != null && currentDrag != null && bounds != null) {
            Box(Modifier.offset { IntOffset((bounds.left - rootOrigin.x).toInt(), (bounds.top - rootOrigin.y).toInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                .drawWithContent { drawContent(); guard.painted(currentDrag, target) }
                .border(2.dp, OpalPalette.AccentBlue, OpalShapes.card)
                .background(OpalPalette.AccentBlue.copy(alpha = .12f), OpalShapes.card),
                contentAlignment = Alignment.Center) {
                OpalText(stringResource(R.string.file_shelf_drop_here, target.title),
                    fontWeight = FontWeight.SemiBold, modifier = Modifier
                        .background(OpalPalette.LiquidPopoverFill, OpalShapes.compact).padding(12.dp))
            }
        }
        Column(panelModifier.align(if (dockLeft) Alignment.BottomStart else Alignment.BottomEnd).widthIn(max = 380.dp).fillMaxWidth()
            .onGloballyPositioned { panelBounds = it.boundsInRoot() }
            .graphicsLayer { alpha = if (dragPoint != null) .12f else 1f }
            .desktopPanelEntrance(travelDp = 5f)
            .liquidGlassSurface(OpalShapes.card, fill = OpalPalette.LiquidPopoverFill,
                rim = OpalPalette.LiquidGlassRim, elevation = 16.dp).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OpalGlyphIcon(ChromeGlyph.FILE_SHELF, size = 22.dp)
                Spacer(Modifier.width(8.dp))
                OpalText(stringResource(R.string.file_shelf_title) + " · ${transfer.items.size}/12", fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp, modifier = Modifier.weight(1f))
                ShelfAction(stringResource(R.string.file_shelf_dock_side)) { dockLeft = !dockLeft }
                ShelfIconAction(ChromeGlyph.CLOSE, stringResource(R.string.shelf_close), onDismiss)
            }
            val shelfListState = rememberLazyListState()
            val destinations = destinationRequest
            val pending = dropped
            if (pending != null) {
                val (recipient, payload) = pending
                val valid = latestWindows.singleOrNull { FileShelfDropGuard.sameWindow(it, recipient) &&
                    FileShelfDelivery.isVerifiedTarget(it) }
                OpalText(recipient.title.ifBlank { recipient.pkg }, maxLines = 1, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShelfAction(if (zh) "分享" else "Share", valid != null) {
                        dropped = null
                        dispatchTo(recipient, payload, explicit = true)
                    }
                    ShelfAction(if (zh) "复制并粘贴" else "Copy and paste", valid?.focused == true && payload.size == 1) {
                        dropped = null
                        if (view.hasWindowFocus() && runCatching { pasteShelfItem(ctx, recipient, payload.single()) }.getOrDefault(false))
                            onDismiss()
                        else Toast.makeText(ctx, R.string.file_shelf_failed, Toast.LENGTH_SHORT).show()
                    }
                    ShelfAction(if (zh) "取消" else "Cancel") { dropped = null }
                }
                if (valid?.focused != true) OpalText(if (zh) "粘贴前请先聚焦目标输入框" else "Focus the destination field before pasting",
                    fontSize = 11.sp, color = OpalPalette.TextSecondary)
            } else if (destinations != null) {
                FileShelfDestinationList(destinations, latestWindows, Modifier.weight(1f, fill = false),
                    onPick = { window ->
                        if (destinationRequest === destinations && view.hasWindowFocus()) {
                            destinationRequest = null
                            val payload = latestFiles.filter { it.id in destinations.files }
                            if (destinations.stillAvailable(window, latestWindows) && payload.size == destinations.files.size) {
                                dispatchTo(window, payload, explicit = true)
                            } else Toast.makeText(ctx, R.string.file_shelf_target_missing, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onBack = {
                        if (destinationRequest === destinations) {
                            destinationRequest = null
                        }
                    })
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 316.dp)
                    .desktopMouseWheel(shelfListState), state = shelfListState,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item { SessionShelfInput(transfer) }
                    item { ShelfHoldSetting(windows, zh) }
                    item {
                        OpalText(stringResource(if (files.isEmpty()) R.string.file_shelf_empty else R.string.file_shelf_hint),
                            color = OpalPalette.TextSecondary, fontSize = 12.sp)
                    }
                    if (files.isNotEmpty()) item {
                        OpalTextInput(value = search, onValueChange = { search = it },
                            placeholder = stringResource(R.string.file_shelf_search), modifier = Modifier.fillMaxWidth())
                    }
                    items(files.filter { search.isBlank() || it.name.contains(search, true) || it.mime.contains(search, true) }, key = { it.id }) { file ->
                        var handleOrigin by remember { mutableStateOf(Offset.Zero) }
                        Row(Modifier.fillMaxWidth()
                            .clip(OpalShapes.compact)
                            .background(if (file.id in selected) OpalPalette.ChipActiveFill else OpalPalette.GlassSurface)
                            .toggleable(value = file.id in selected, role = Role.Checkbox, onValueChange = { checked ->
                                selected = if (checked) selected + file.id else selected - file.id
                            }).heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            OpalText(if (file.id in selected) "✓" else "○", color = OpalPalette.AccentBlue)
                            Spacer(Modifier.width(8.dp))
                            ShelfThumbnail(file)
                            Column(Modifier.weight(1f)) {
                                OpalText(file.name, fontSize = 13.sp, maxLines = 1)
                                OpalText((if (file in transfer.items) (if (zh) "临时 · " else "Session · ") else "") + file.mime, fontSize = 10.sp, color = OpalPalette.TextSecondary, maxLines = 1)
                            }
                            val dragLabel = stringResource(R.string.shelf_drag_file, file.name)
                            Box(Modifier.size(44.dp).onGloballyPositioned { handleOrigin = it.positionInRoot() }
                                .semantics { contentDescription = dragLabel }
                                .pointerInput(file.id) {
                                trackFileShelfHandle(
                                    begin = { localPoint ->
                                        if (delivering || !view.hasWindowFocus()) null
                                        else guard.begin(if (file.id in currentSelected) currentSelected else setOf(file.id))
                                            ?.also { gesture -> drag = gesture; dragPoint = handleOrigin + localPoint }
                                    },
                                    move = { gesture, localPoint ->
                                        if (guard.owns(gesture)) {
                                            val point = handleOrigin + localPoint
                                            val candidate = targetAt(point)
                                            guard.hover(gesture, candidate)
                                            highlighted = candidate
                                            dragPoint = point
                                        }
                                    },
                                    cancel = ::cancelDrag,
                                    release = { gesture, localPoint ->
                                        if (guard.owns(gesture)) {
                                            val destination = guard.release(gesture, targetAt(handleOrigin + localPoint))
                                            val payload = latestFiles.filter { it.id in gesture.files }
                                            clearDrag(gesture)
                                            if (destination == null || payload.size != gesture.files.size) {
                                                Toast.makeText(ctx, R.string.file_shelf_target_missing, Toast.LENGTH_SHORT).show()
                                            } else if (!delivering && view.hasWindowFocus()) {
                                                selected = gesture.files
                                                dropped = destination to payload
                                            }
                                        }
                                    },
                                )
                                }, contentAlignment = Alignment.Center) {
                                OpalText("⠿", color = OpalPalette.TextSecondary, fontSize = 20.sp)
                            }
                            ShelfIconAction(ChromeGlyph.TRASH, stringResource(R.string.shelf_remove_file, file.name), onClick = {
                                if (file in transfer.items) transfer.remove(setOf(file.id))
                                else scope.launch { FileShelfStore.remove(ctx, setOf(file.id)) }
                            })
                        }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ShelfAction(stringResource(R.string.file_shelf_add)) {
                        runCatching {
                            ctx.startActivity(Intent(ctx, FileShelfImportActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure { Toast.makeText(ctx, R.string.file_shelf_failed, Toast.LENGTH_SHORT).show() }
                    }
                    if (selected.isNotEmpty()) {
                        ShelfAction(stringResource(R.string.file_shelf_send_to_window), enabled = !delivering) {
                            destinationRequest = FileShelfTargetRequest(selected,
                                latestWindows.filter(FileShelfDelivery::isVerifiedTarget).sortedByDescending { it.zOrder })
                        }
                        ShelfAction(stringResource(R.string.file_shelf_share)) {
                            if (!delivering) scope.launch {
                                delivering = true
                                try {
                                    val payload = files.filter { it.id in selected }
                                    if (FileShelfDelivery.readable(ctx, payload) && FileShelfDelivery.share(ctx, payload)) onDismiss()
                                    else Toast.makeText(ctx, R.string.file_shelf_failed, Toast.LENGTH_SHORT).show()
                                } finally { delivering = false }
                            }
                        }
                        ShelfAction(stringResource(R.string.file_shelf_remove)) {
                            val ids = selected
                            transfer.remove(ids)
                            scope.launch { FileShelfStore.remove(ctx, ids) }
                        }
                    }
                }
                OpalText(stringResource(R.string.file_shelf_limit), color = OpalPalette.TextSecondary, fontSize = 10.sp)
            }
        }
        dragPoint?.let { point ->
            val count = drag?.files?.size ?: 0
            if (count > 0) Box(Modifier.offset {
                IntOffset((point.x - rootOrigin.x + 12.dp.toPx()).toInt(), (point.y - rootOrigin.y + 12.dp.toPx()).toInt())
            }.background(OpalPalette.LiquidPopoverFill, OpalShapes.compact).padding(8.dp)) {
                OpalText(stringResource(R.string.file_shelf_selected, count), fontSize = 12.sp)
            }
        }
    }
}

/** Explicit keyboard-accessible destination selection. No implicit fallback to another window. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileShelfDestinationList(request: FileShelfTargetRequest, latest: List<CompositorWindow>,
    modifier: Modifier, onPick: (CompositorWindow) -> Unit, onBack: () -> Unit) {
    val listState = rememberLazyListState()
    val firstFocus = remember(request) { FocusRequester() }
    var pending by remember(request) { mutableStateOf<CompositorWindow?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OpalText(stringResource(R.string.file_shelf_choose_window), fontSize = 12.sp,
            color = OpalPalette.TextSecondary)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp).weight(1f, fill = false)
            .desktopMouseWheel(listState), state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (request.windows.isEmpty()) item {
                OpalText(stringResource(R.string.file_shelf_no_windows), fontSize = 12.sp,
                    color = OpalPalette.TextSecondary)
            }
            items(request.windows, key = { it.windowId }) { target ->
                val enabled = request.stillAvailable(target, latest)
                val picked = FileShelfDropGuard.sameWindow(pending, target)
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(OpalShapes.compact)
                    .background(if (picked && enabled) OpalPalette.ChipActiveFill else OpalPalette.GlassSurface)
                    .semantics { selected = picked && enabled; role = Role.RadioButton }
                    .desktopMotionClick(enabled = enabled) { pending = target }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        OpalText(target.title.ifBlank { target.pkg }, fontSize = 13.sp,
                            color = if (enabled) OpalPalette.TextPrimary else OpalPalette.TextMuted)
                        OpalText(stringResource(R.string.file_shelf_window_identity, target.pkg, target.displayId, target.windowId),
                            fontSize = 11.sp, color = OpalPalette.TextSecondary)
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.focusRequester(firstFocus)) {
                ShelfAction(stringResource(R.string.file_shelf_cancel_destination), action = onBack)
            }
            val target = pending
            ShelfAction(if (target == null) stringResource(R.string.file_shelf_send_to_window)
                else stringResource(R.string.file_shelf_send_destination, target.title.ifBlank { target.pkg }),
                enabled = target != null && request.stillAvailable(target, latest)) {
                if (target != null && request.stillAvailable(target, latest)) onPick(target)
            }
        }
    }
    LaunchedEffect(request) {
        androidx.compose.runtime.withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }
}

@Composable
private fun ShelfAction(label: String, enabled: Boolean = true, action: () -> Unit) {
    Box(Modifier.clip(OpalShapes.compact).background(OpalPalette.ChipFill)
        .semantics { role = Role.Button }.desktopMotionClick(enabled = enabled, onClick = action)
        .heightIn(min = 44.dp).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
        OpalText(label, color = OpalPalette.AccentBlue, fontSize = 12.sp)
    }
}

@Composable
private fun ShelfIconAction(glyph: ChromeGlyph, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clip(OpalShapes.compact)
        .semantics { contentDescription = label; role = Role.Button }
        .desktopMotionClick(onClick = onClick), contentAlignment = Alignment.Center) {
        OpalGlyphIcon(glyph, size = 17.dp)
    }
}
