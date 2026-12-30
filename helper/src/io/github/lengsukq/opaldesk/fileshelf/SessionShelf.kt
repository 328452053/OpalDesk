package io.github.lengsukq.opaldesk.fileshelf

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.DragAndDropPermissions
import android.view.DragEvent
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.lengsukq.opaldesk.BridgeClient
import io.github.lengsukq.opaldesk.protocol.CompositorWindow
import io.github.lengsukq.opaldesk.ui.*
import java.util.UUID

/** Deliberately separate from the persistent document collection. No clipboard listener. */
internal class SessionShelf {
    val items = mutableStateListOf<ShelfFile>()
    private val grants = mutableMapOf<String, DragAndDropPermissions>()

    fun add(ctx: Context, clip: ClipData?, permission: DragAndDropPermissions? = null): Boolean {
        if (clip == null || clip.itemCount != 1 || items.size >= 12) return false
        val item = clip.getItemAt(0)
        val uri = item.uri
        val text = item.text?.toString()?.takeIf { it.isNotBlank() && it.length <= 32768 }
        val id = UUID.randomUUID().toString()
        val file = when {
            uri != null && uri.scheme == "content" && !uri.authority.isNullOrBlank() -> {
                val readable = ctx.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!readable) return false
                val mime = clip.description.filterMimeTypes("*/*")?.firstOrNull() ?: "application/octet-stream"
                ShelfFile(id, FileShelfPolicy.safeName(uri.lastPathSegment ?: mime), mime, uri)
            }
            text != null -> ShelfFile(id, text.take(80).replace('\n', ' '), "text/plain", Uri.EMPTY, text = text)
            else -> return false
        }
        items.add(0, file)
        if (permission != null) grants[id] = permission
        return true
    }

    fun remove(ids: Set<String>) {
        items.removeAll { it.id in ids }
        ids.forEach { grants.remove(it)?.release() }
    }

    fun clear() = remove(items.mapTo(mutableSetOf()) { it.id })
}

@Composable
internal fun SessionShelfInput(shelf: SessionShelf) {
    val context = LocalContext.current
    val zh = LocalConfiguration.current.locales[0].language == "zh"
    fun failed() = Toast.makeText(context, if (zh) "无法暂存，请检查内容或清理暂存项"
        else "Could not add item. Check the content or remove an item.", Toast.LENGTH_SHORT).show()
    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).desktopMenuGlass(OpalShapes.compact, 1.dp)) {
        AndroidView(factory = { ctx -> View(ctx).apply {
            setOnDragListener { _, event ->
                when (event.action) {
                    DragEvent.ACTION_DRAG_STARTED -> event.clipDescription != null
                    DragEvent.ACTION_DROP -> {
                        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
                            .filterIsInstance<Activity>().firstOrNull()
                        val permission = runCatching { activity?.requestDragAndDropPermissions(event) }.getOrNull()
                        val accepted = runCatching { shelf.add(context, event.clipData, permission) }.getOrDefault(false)
                        if (!accepted) { permission?.release(); failed() }
                        accepted
                    }
                    else -> true
                }
            }
        } }, modifier = Modifier.matchParentSize())
        OpalText(if (zh) "拖到这里或点按暂存剪贴板 · 退出清空" else "Drop or tap to keep clipboard for this session",
            Modifier.fillMaxWidth().desktopMotionClick {
                val clip = runCatching { context.getSystemService(ClipboardManager::class.java)?.primaryClip }.getOrNull()
                if (!runCatching { shelf.add(context, clip) }.getOrDefault(false)) failed()
            }.padding(12.dp), fontSize = 12.sp, color = OpalPalette.AccentBlue)
    }
}

internal fun pasteShelfItem(ctx: Context, target: CompositorWindow, item: ShelfFile): Boolean {
    val current = BridgeClient.sceneFlow.value.focusedWindow ?: return false
    if (!FileShelfDelivery.isVerifiedTarget(current) || !FileShelfDropGuard.sameWindow(current, target)) return false
    val clip = item.text?.let { ClipData.newPlainText("OpalDesk", it) }
        ?: ClipData.newUri(ctx.contentResolver, item.name, item.uri)
    val clipboard = ctx.getSystemService(ClipboardManager::class.java) ?: return false
    clipboard.setPrimaryClip(clip)
    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
        BridgeClient.injectGuardedWindowKeyAsync(current, action, KeyEvent.KEYCODE_PASTE, 0, -1, 0, 0)
    return true
}
