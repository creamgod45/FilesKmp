package app.files

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Paths

// ====================================================================== mouse back / forward buttons

/** Where the pointer is, for Ctrl+V: the pane or tab under it gets the paste. */
fun Modifier.trackPointer(s: AppState): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            s.pointer = if (e.type == PointerEventType.Exit) null else e.changes.firstOrNull()?.position
        }
    }
}

/** The mouse's side buttons: Back goes to the previous folder, Forward to the next (like a browser). */
fun Modifier.mouseNavButtons(s: AppState): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.type != PointerEventType.Press || s.dialogOpen || s.settingsOpen) continue
            when {
                e.buttons.isBackPressed -> { s.back(); e.changes.forEach { it.consume() } }
                e.buttons.isForwardPressed -> { s.forward(); e.changes.forEach { it.consume() } }
            }
        }
    }
}

// ====================================================================== 直欄 (Finder's column view)

private val columnSort = compareBy<FileItem> { !it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
private const val DefaultColumnWidth = 240f

private fun sameDir(a: String, b: String) = a.trimEnd('\\', '/').equals(b.trimEnd('\\', '/'), ignoreCase = true)

/** Folders shown right of the first column: every folder from the current one down to the selection. */
private fun columnChain(location: String, virtual: Boolean, sel: String?, selIsDir: Boolean): List<String> {
    if (sel == null || virtual) return emptyList()
    val rel = runCatching { Paths.get(location).relativize(Paths.get(sel)) }.getOrNull() ?: return emptyList()
    if (rel.toString().isEmpty() || rel.startsWith("..") || Paths.get(sel).root != Paths.get(location).root) return emptyList()
    val base = Paths.get(location)
    val out = (1 until rel.nameCount).map { base.resolve(rel.subpath(0, it)).toString() }.toMutableList()
    if (selIsDir) out += sel
    return out
}

private fun listColumn(s: AppState, dir: String): List<FileItem> =
    runCatching { Fs.list(dir).filter { s.isShown(it) }.sortedWith(columnSort) }.getOrDefault(emptyList())

/** Columns: pick a folder and its contents open in the next column; a file shows a preview. */
@Composable
fun ColumnsLayout(s: AppState, t: TabState, items: List<FileItem>) {
    val sel = t.selection.singleOrNull()
    val selIsDir = remember(sel) { sel != null && File(sel).isDirectory }
    val chain = remember(sel, t.location, selIsDir) { columnChain(t.location, t.isVirtual, sel, selIsDir) }
    val onPath = remember(chain, sel) { chain.toSet() + listOfNotNull(sel) }
    val scroll = rememberScrollState()
    LaunchedEffect(chain.size, sel) { delay(60); scroll.animateScrollTo(scroll.maxValue) }
    // Dragged column widths, by column number (kept while the folder stays open).
    val widths = remember(t.location) { mutableStateMapOf<Int, Float>() }
    // A click on empty space inside column [k] goes back to that column: whatever is open to its right closes.
    fun blank(k: Int, list: List<FileItem>) {
        s.activate(t)
        t.renaming = null
        // Read the selection now (not the values from when this column was drawn).
        val curSel = t.selection.singleOrNull()
        val curChain = columnChain(t.location, t.isVirtual, curSel, curSel != null && File(curSel).isDirectory)
        val curPath = curChain.toSet() + listOfNotNull(curSel)
        val target = list.firstOrNull { it.path in curPath }?.path ?: if (k >= 1) curChain.getOrNull(k - 1) else null
        t.selection = if (target == null) emptySet() else setOf(target)
        t.anchor = target
    }
    // Empty space beyond the last column does nothing (and keeps the folder's own empty-space click from clearing everything).
    Column(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
    Row(Modifier.weight(1f).fillMaxWidth().horizontalScroll(scroll)) {
        ColumnPane(s, t, items, onPath, (widths[0] ?: DefaultColumnWidth).dp, { widths[0] = it }, { blank(0, items) })
        chain.forEachIndexed { i, dir ->
            key(dir) {
                // Everything in the folder; what is hidden is left out below, so switching it on or off reaches every open column at once.
                val all by produceState<List<FileItem>?>(null, dir, t.raw) { value = withContext(Dispatchers.IO) { runCatching { Fs.list(dir).sortedWith(columnSort) }.getOrDefault(emptyList()) } }
                val list = remember(all, s.showHidden, s.showSystem) { all?.filter { s.isShown(it) } }
                val k = i + 1
                list?.let { l -> ColumnPane(s, t, l, onPath, (widths[k] ?: DefaultColumnWidth).dp, { widths[k] = it }, { blank(k, l) }) }
                    ?: Box(Modifier.width((widths[k] ?: DefaultColumnWidth).dp).fillMaxHeight())
            }
        }
        if (sel != null && !selIsDir && !t.isVirtual) ColumnPreview(s, sel)
    }
    // Always-visible x-axis scrollbar once the columns are wider than the window.
    HorizontalScrollbar(rememberScrollbarAdapter(scroll), Modifier.fillMaxWidth().padding(horizontal = 4.dp))
    }
}

@Composable
private fun ColumnPane(s: AppState, t: TabState, list: List<FileItem>, onPath: Set<String>, width: androidx.compose.ui.unit.Dp, onWidth: (Float) -> Unit, onBlank: () -> Unit) {
    val p = LocalPalette.current
    val state = rememberLazyListState()
    val widthNow by rememberUpdatedState(width)
    val blankNow by rememberUpdatedState(onBlank)
    Box(Modifier.width(width).fillMaxHeight().pointerInput(Unit) { detectTapGestures { blankNow() } }) {
        ScrollList(state, Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(6.dp)) {
                items(list, key = { it.path }) { item ->
                    // Like Finder: a folder is already open in the next column, so double-clicking it keeps the column view (no jump into it).
                    ItemBox(s, t, item, list, Modifier.fillMaxWidth().height(30.dp), onDouble = if (item.isDir) ({}) else null) { selected ->
                        val bg = if (!selected && item.path in onPath) p.hover else Color.Transparent
                        Row(Modifier.fillMaxSize().background(bg, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FileIcon(item, 18.dp)
                            Spacer(Modifier.width(8.dp))
                            NameCell(s, t, item, Modifier.weight(1f))
                            if (item.isDir) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(14.dp), tint = p.textSecondary)
                        }
                    }
                }
            }
        }
        // The border between columns: drag it to resize the column on its left; clicking it changes nothing.
        Box(
            Modifier.align(Alignment.CenterEnd).width(7.dp).fillMaxHeight()
                .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR)))
                .pointerInput(Unit) { detectTapGestures { } }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        onWidth((widthNow + drag.x.toDp()).value.coerceIn(120f, 700f))
                    }
                },
            contentAlignment = Alignment.CenterEnd,
        ) { Box(Modifier.width(1.dp).fillMaxHeight().background(p.divider)) }
    }
}

@Composable
private fun ColumnPreview(s: AppState, path: String) {
    val p = LocalPalette.current
    val item by produceState<FileItem?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { Fs.list(File(path).parent).firstOrNull { it.path.equals(path, true) } }.getOrNull() }
    }
    val it = item ?: return
    Column(Modifier.width(300.dp).fillMaxHeight().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FileIcon(it, 128.dp)
        Spacer(Modifier.height(12.dp))
        androidx.compose.material3.Text(s.displayName(it), fontSize = 14.sp, color = p.text, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Prop(S.type, it.typeName)
        Prop(S.size, Fs.sizeText(it.size))
        Prop(S.dateModified, Fs.dateText(it.modified))
    }
}

/** Arrow keys in Columns: ↑↓ move within a column, → opens the folder, ← goes back a column. */
fun columnsKey(s: AppState, key: Key): Boolean {
    val t = s.tab
    if (t.isVirtual) return false
    val sel = t.selection.singleOrNull() ?: return false
    val f = File(sel)
    fun pick(path: String) { t.selection = setOf(path); t.anchor = path }
    when (key) {
        Key.DirectionRight -> {
            if (f.isDirectory) listColumn(s, sel).firstOrNull()?.let { pick(it.path) }
            return true
        }
        Key.DirectionLeft -> {
            val parent = f.parent ?: return true
            if (!sameDir(parent, t.location)) pick(parent)
            return true
        }
        else -> {
            val parent = f.parent ?: return false
            val sibs = if (sameDir(parent, t.location)) s.visibleItems(t) else listColumn(s, parent)
            val i = sibs.indexOfFirst { it.path.equals(sel, true) }
            if (i < 0) return false
            pick(sibs[(i + if (key == Key.DirectionDown) 1 else -1).coerceIn(0, sibs.size - 1)].path)
            return true
        }
    }
}

// ====================================================================== 圖庫 (gallery)

private val galleryAudioExt = setOf("mp3", "wav", "flac", "aac", "ogg", "m4a", "wma", "opus")
private val animatedExt = setOf("gif", "webp", "apng")

/** Every frame of an animated picture with how long each stays, or null when it is a single picture (or too big). */
private fun decodeAnimation(path: String): Pair<List<androidx.compose.ui.graphics.ImageBitmap>, List<Int>>? {
    val f = File(path)
    if (f.length() > 40L * 1024 * 1024) return null
    val codec = org.jetbrains.skia.Codec.makeFromData(org.jetbrains.skia.Data.makeFromBytes(f.readBytes()))
    try {
        if (codec.frameCount <= 1) return null
        val n = minOf(codec.frameCount, 400)
        val bmp = org.jetbrains.skia.Bitmap().apply { allocPixels(codec.imageInfo) }
        val frames = ArrayList<androidx.compose.ui.graphics.ImageBitmap>(n)
        val delays = ArrayList<Int>(n)
        for (i in 0 until n) {
            codec.readPixels(bmp, i)
            frames += org.jetbrains.skia.Image.makeFromBitmap(bmp).toComposeImageBitmap()
            delays += codec.getFrameInfo(i).duration.coerceAtLeast(20)
        }
        return frames to delays
    } finally { codec.close() }
}

/** A GIF / animated WebP played in a loop; its still thumbnail shows until the frames are read. */
@Composable
private fun AnimatedPicture(item: FileItem, side: androidx.compose.ui.unit.Dp) {
    val anim by produceState<Pair<List<androidx.compose.ui.graphics.ImageBitmap>, List<Int>>?>(null, item.path) {
        value = withContext(Dispatchers.IO) { runCatching { decodeAnimation(item.path) }.getOrNull() }
    }
    val a = anim
    if (a == null) { FileIcon(item, side); return }
    var index by remember(item.path) { mutableStateOf(0) }
    // Not playing until asked: the first frame with a play button.
    var playing by remember(item.path) { mutableStateOf(false) }
    LaunchedEffect(a, playing) {
        if (!playing) return@LaunchedEffect
        var i = index
        while (true) { index = i; delay(a.second[i].toLong()); i = (i + 1) % a.first.size }
    }
    Box(Modifier.size(side), contentAlignment = Alignment.BottomCenter) {
        Image(a.first[index.coerceIn(0, a.first.size - 1)], null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        GalleryArrow(Modifier.padding(bottom = 8.dp), if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) (if (S.zh) "暫停" else "Pause") else (if (S.zh) "播放" else "Play"), true) { playing = !playing }
    }
}

@Composable
private fun GalleryArrow(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(modifier.size(44.dp).background(p.flyout.copy(alpha = if (enabled) 0.9f else 0.45f), androidx.compose.foundation.shape.CircleShape)
        .border(1.dp, p.controlStroke, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        IconBtn(icon, label, onClick, enabled = enabled, width = 44.dp, height = 44.dp, iconSize = 24.dp)
    }
}

/** Gallery: the selected item large on top, a strip of everything in the folder underneath. */
@Composable
fun GalleryLayout(s: AppState, t: TabState, items: List<FileItem>) {
    val p = LocalPalette.current
    // Keeps showing the same item when the selection is cleared (Esc, a click on empty space) instead of jumping back to the first one.
    var shown by remember(t.location) { mutableStateOf<String?>(null) }
    val cur = items.lastOrNull { it.path in t.selection } ?: items.firstOrNull { it.path == shown } ?: items.first()
    SideEffect { shown = cur.path }
    val curIndex = items.indexOfFirst { it.path == cur.path }
    // Previous / next item (the ← → keys do the same).
    fun step(delta: Int) {
        val n = (curIndex + delta).coerceIn(0, items.size - 1)
        if (n != curIndex) { s.activate(t); s.click(items[n], false, false, items) }
    }
    // A click on empty space does nothing here (the folder's own "clear the selection" click must not reach it).
    Column(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight - 64.dp).coerceIn(48.dp, 640.dp)
            val playable = !cur.isDir && (cur.ext in Thumbnails.videoExt || cur.ext in galleryAudioExt)
            if (playable) {
                // Video and music play right here (the same Windows player as 快速預覽); room is left for the ‹ › buttons.
                Column(Modifier.fillMaxSize().padding(horizontal = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    key(cur.path) {
                        val poster = rememberThumbnail(cur, 640, s.showThumbnails)
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            MediaPlayerView(cur.path, cur.ext in Thumbnails.videoExt, poster, cur, s.translucentActive, autoPlay = false, systemVolume = true) { Fs.open(cur.path) }
                        }
                    }
                    androidx.compose.material3.Text(s.displayName(cur), fontSize = 14.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    T("${cur.typeName} · ${Fs.sizeText(cur.size)} · ${Fs.dateText(cur.modified)}", size = 12.sp, color = p.textSecondary)
                }
            } else Column(
                Modifier.pointerInput(cur.path) { detectTapGestures(onDoubleTap = { if (cur.isDir) s.openFolder(cur.path) else Fs.open(cur.path) }) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                key(cur.path) { if (cur.ext in animatedExt) AnimatedPicture(cur, side) else FileIcon(cur, side) }
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.Text(s.displayName(cur), fontSize = 14.sp, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                T(if (cur.isDir) Fs.dateText(cur.modified) else "${cur.typeName} · ${Fs.sizeText(cur.size)} · ${Fs.dateText(cur.modified)}", size = 12.sp, color = p.textSecondary)
            }
            GalleryArrow(Modifier.align(Alignment.CenterStart), Icons.Outlined.ChevronLeft, if (S.zh) "上一個" else "Previous", curIndex > 0) { step(-1) }
            GalleryArrow(Modifier.align(Alignment.CenterEnd), Icons.Outlined.ChevronRight, if (S.zh) "下一個" else "Next", curIndex < items.size - 1) { step(1) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.divider))
        val state = rememberLazyListState()
        LaunchedEffect(cur.path) {
            val i = items.indexOfFirst { it.path == cur.path }
            if (i >= 0) state.animateScrollToItem((i - 2).coerceAtLeast(0))
        }
        LazyRow(Modifier.fillMaxWidth().height(110.dp), state, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(items, key = { it.path }) { item ->
                ItemBox(s, t, item, items, Modifier.width(88.dp).fillMaxHeight().padding(vertical = 6.dp)) { _ ->
                    Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        FileIcon(item, 52.dp)
                        Spacer(Modifier.height(4.dp))
                        if (t.renaming == item.path) NameCell(s, t, item, Modifier.fillMaxWidth())
                        else androidx.compose.material3.Text(s.displayName(item), fontSize = 11.sp, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
