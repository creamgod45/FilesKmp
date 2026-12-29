package app.files

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HorizontalSplit
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Dragging a tab: sideways within the tab strip reorders it; down into the file area splits the
 * current tab, with a preview of where the dragged tab's pane will go (left / right = side by side,
 * top / bottom = one above the other).
 */
class TabDrag(val tab: Tab, val title: String) {
    /** Pointer position in root (window) coordinates. */
    var pos by mutableStateOf(Offset.Zero)
}

class FileDrag(val paths: List<String>, /** Started in another program. */ val external: Boolean = false) {
    var kind = ClipKind.Files
    /** The files of an [external] drag as far as Windows shows them before the drop. */
    var peek: List<String> = emptyList()
    var pos by mutableStateOf(Offset.Zero)
    /** One folder (looked up once, not at every pointer move). */
    internal val single = paths.size == 1 && runCatching { java.io.File(paths[0]).isDirectory }.getOrDefault(false)
    /** The files were cut: dropping moves them, wherever they land. */
    var move by mutableStateOf(false)

    /** Alt counts once it was seen up, when the settings already ask for Alt to start a drag. */
    internal var altReady = true
    /** Alt: always a copy, and a name already taken gives the copy a new name. Without it the item there is replaced. */
    val renames: Boolean get() = DragKeys.alt && altReady

    /**
     * Explorer's rule: Ctrl (and here Alt) copies, Shift moves; otherwise the same volume moves and another volume copies.
     * [folder] is where the pointer is.
     */
    fun movesInto(folder: String): Boolean = when {
        DragKeys.ctrl || renames -> false
        DragKeys.shift || move -> true
        else -> (paths.ifEmpty { peek }).let { l -> l.isNotEmpty() && l.all { sameVolume(it, folder) } }
    }
}

/** A single folder being dragged can also be dropped on the file area to open it in a new split pane. */
val FileDrag.splitsPane: Boolean get() = !external && paths.size == 1 && single

/** Opens [path] in a new pane on the [zone] side of the current tab (same merge as a dragged tab). */
fun AppState.dropFolderIntoPanes(path: String, zone: SplitZone) {
    val moving = TabState(path).also { load(it) }
    mergeIntoPanes(currentTab, moving, zone)
}

/** Where a drop would land: a folder, and what to highlight. */
class DropSpot(val folder: String, val rect: Rect)

/**
 * The folder under the pointer: a sidebar folder, a folder in a list, a tab, or the pane itself. Null over
 * anything else, over the dragged items themselves, and over the folder they already are in (unless Ctrl or Alt copies them).
 */
fun AppState.dropSpot(d: FileDrag): DropSpot? {
    fun ok(f: String): Boolean {
        val from = d.paths.ifEmpty { d.peek }
        if (f.startsWith("::") || NetworkFs.isServer(f) || from.any { it.equals(f, true) || f.startsWith(it.trimEnd('\\') + "\\", true) }) return false
        return DragKeys.ctrl || d.renames || from.isEmpty() || !from.all { Fs.parent(it)?.trimEnd('\\').equals(f.trimEnd('\\'), true) }
    }
    folderDropRects.entries.firstOrNull { it.value.contains(d.pos) }?.let { return if (ok(it.key)) DropSpot(it.key, it.value) else null }
    rowDropRects.values.firstOrNull { it.second.contains(d.pos) }?.let { (f, r) -> if (ok(f)) return DropSpot(f, r) }
    tabRects.entries.firstOrNull { it.key in tabs && it.value.contains(d.pos) }?.let { return if (ok(it.key.active.location)) DropSpot(it.key.active.location, it.value) else null }
    // A lone folder near an edge opens in a split there; elsewhere it goes into the pane like any file.
    if (nearSplitEdge(d)) return null
    val pane = paneUnder(d.pos) ?: return null
    return if (ok(pane.location)) DropSpot(pane.location, paneRects[pane] ?: return null) else null
}

private fun AppState.nearSplitEdge(d: FileDrag): Boolean {
    val a = paneAreaRect
    if (!d.splitsPane || a.isEmpty || !a.contains(d.pos)) return false
    val fx = (d.pos.x - a.left) / a.width; val fy = (d.pos.y - a.top) / a.height
    return minOf(fx, 1 - fx, fy, 1 - fy) < 0.18f
}

/** Ends a file drag: onto a folder, pane or tab copies/moves; a lone folder onto the rest of the file area splits. */
fun AppState.finishFileDrag() {
    val d = fileDrag ?: return
    fileDrag = null
    dropSpot(d)?.let { dropFiles(d.paths, it.folder, d.movesInto(it.folder), replace = !d.renames); return }
    if (d.splitsPane) splitZoneAt(d.pos, paneAreaRect)?.let { dropFolderIntoPanes(d.paths[0], it) }
}

/** Follows the pointer; past the window's edge the drag becomes a Windows one (drop on the desktop, in Explorer, a mail, …). */
fun AppState.moveFileDrag(pos: Offset) {
    val d = fileDrag ?: return
    if (d.external) return
    d.pos = pos
    val out = dragOut
    if (out != null && !windowRect.isEmpty && !windowRect.contains(pos) && draggedOut == null) { fileDrag = null; if (!out(d.paths)) fileDrag = d }
}

/**
 * A drag that starts on this node and survives the clicks inside it. The built-in drag detector treats a release that a
 * click handler (row selection, a button) already took as "cancelled", so a drop never arrived; this one reads the pointer
 * before its children do and only consumes the moves once the drag has started.
 */
fun Modifier.fileDragSource(
    s: AppState,
    key: Any?,
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
): Modifier = pointerInput(key) {
    val slop = viewConfiguration.touchSlop
    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val primary = currentEvent.buttons.isPrimaryPressed
            var dragging = false
            // Settings: a move made before the hold time is up is not a drag (so a quick swipe or a clumsy click never picks files up).
            var eligible = primary
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (dragging) { DragKeys.set(ev.keyboardModifiers); if (!DragKeys.alt) s.fileDrag?.altReady = true }
                if (ch.changedToUpIgnoreConsumed()) {
                    if (dragging) { ch.consume(); onEnd() }
                    break
                }
                if (!eligible) continue
                if (!dragging && (ch.position - down.position).getDistance() > slop) {
                    val heldMs = ch.uptimeMillis - down.uptimeMillis
                    if (heldMs < s.dragDelayMs || (s.dragNeedsAlt && !ev.keyboardModifiers.isAltPressed)) { eligible = false; continue }
                    dragging = true; DragKeys.set(ev.keyboardModifiers); onStart(ch.position); s.fileDrag?.altReady = !s.dragNeedsAlt
                }
                if (dragging) { ch.consume(); onMove(ch.position) }
            }
        }
    }
}

/** True when both paths are on the same drive (or the same network share root). */
fun sameVolume(a: String, b: String): Boolean {
    val ra = runCatching { java.nio.file.Paths.get(a).root?.toString() }.getOrNull() ?: return false
    val rb = runCatching { java.nio.file.Paths.get(b).root?.toString() }.getOrNull() ?: return false
    return ra.equals(rb, ignoreCase = true)
}

/** Ctrl / Shift / Alt as held right now, so a drag can switch between copy, move, and copy under a new name. */
object DragKeys {
    var ctrl by mutableStateOf(false)
    var shift by mutableStateOf(false)
    var alt by mutableStateOf(false)
    /** As the pointer event says: a key released while a menu, a dialog or another program had the keyboard was never heard of here. */
    fun set(m: androidx.compose.ui.input.pointer.PointerKeyboardModifiers) { ctrl = m.isCtrlPressed; shift = m.isShiftPressed; alt = m.isAltPressed }
    private var installed = false
    fun install() {
        if (installed) return
        installed = true
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher { e ->
            if (e.id == java.awt.event.KeyEvent.KEY_PRESSED || e.id == java.awt.event.KeyEvent.KEY_RELEASED) {
                ctrl = e.isControlDown; shift = e.isShiftDown; alt = e.isAltDown
            }
            false
        }
    }
}

/** Highlights the folder row files would drop into, and a chip beside the pointer saying copy or move. */
@Composable
fun FileDragOverlay(s: AppState) {
    val d = s.fileDrag ?: return
    val spot = s.dropSpot(d)
    val target = spot?.folder
    val p = LocalPalette.current
    val density = LocalDensity.current
    val rect = spot?.rect
    val zone = if (target == null && d.splitsPane) splitZoneAt(d.pos, s.paneAreaRect) else null
    if (zone != null) SplitPreview(zone, s.paneAreaRect)
    if (rect != null) with(density) {
        Box(
            Modifier.offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                .size(rect.width.toDp(), rect.height.toDp())
                .background(p.accent.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                .border(1.5.dp, p.accent, RoundedCornerShape(6.dp))
        )
    }
    val mv = target?.let { d.movesInto(it) } ?: d.move
    val verb = if (S.zh) (if (mv) "移動" else "複製") else (if (mv) "Move" else "Copy")
    val names = d.paths.ifEmpty { d.peek }
    // What a drop here would replace, looked up away from the drawing thread.
    val clash by androidx.compose.runtime.produceState(0 to 0, target, names) {
        value = 0 to 0
        if (target != null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val there = names.take(500).map { java.io.File(it) }.filter { it.parentFile?.path?.trimEnd('\\').equals(target.trimEnd('\\'), true).not() }.map { java.io.File(target, it.name) }.filter { it.exists() }
            there.count { it.isFile } to there.count { it.isDirectory }
        }
    }
    val note = when {
        target == null || names.isEmpty() -> ""
        d.renames -> tr("  ·  new name if taken", "  ·  同名時自動改名")
        else -> (if (clash.first > 0) tr("  ·  replaces ${clash.first}", "  ·  取代 ${clash.first} 個同名檔案") else "") +
            (if (clash.second > 0) tr("  ·  merges ${clash.second} folder(s)", "  ·  合併 ${clash.second} 個同名資料夾") else "")
    }
    val label = (if (names.isEmpty()) when (d.kind) { ClipKind.Text -> tr("Text", "文字"); ClipKind.Picture -> tr("Picture", "圖片"); else -> tr("Files", "檔案") } else if (names.size == 1) java.io.File(names[0]).name else tr("${names.size} items", "${names.size} 個項目")) +
        (if (zone != null) "  →  ${if (zone.arrangement == PaneArrangement.Vertical) S.splitVertical else S.splitHorizontal}" else "") +
        (if (target != null) "  →  $verb ${if (S.zh) "到" else "to"} ${java.io.File(target).name.ifEmpty { target }}" else "") + note
    Box(
        Modifier.offset { IntOffset(d.pos.x.roundToInt() + 12, d.pos.y.roundToInt() + 12) }
            .background(p.flyout, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) { T(label, size = 12.sp) }
}

/** Which half of the file area a dropped tab takes. */
enum class SplitZone(val arrangement: PaneArrangement, val first: Boolean) {
    Left(PaneArrangement.Vertical, true), Right(PaneArrangement.Vertical, false),
    Top(PaneArrangement.Horizontal, true), Bottom(PaneArrangement.Horizontal, false),
}

/** The edge [pos] is nearest to, when it lies inside [area] (the whole area is a drop target). */
fun splitZoneAt(pos: Offset, area: Rect): SplitZone? {
    if (area.isEmpty || !area.contains(pos)) return null
    val fx = (pos.x - area.left) / area.width
    val fy = (pos.y - area.top) / area.height
    // Distance to each edge, as a fraction of the area: the smallest wins.
    return listOf(SplitZone.Left to fx, SplitZone.Right to 1 - fx, SplitZone.Top to fy, SplitZone.Bottom to 1 - fy)
        .minBy { it.second }.first
}

/** The half of [area] a pane dropped in [zone] will fill. */
fun SplitZone.previewRect(area: Rect): Rect = when (this) {
    SplitZone.Left -> Rect(area.left, area.top, area.center.x, area.bottom)
    SplitZone.Right -> Rect(area.center.x, area.top, area.right, area.bottom)
    SplitZone.Top -> Rect(area.left, area.top, area.right, area.center.y)
    SplitZone.Bottom -> Rect(area.left, area.center.y, area.right, area.bottom)
}

/** Drag gesture for one tab in the strip; [coords] are the tab's own layout coordinates. */
fun Modifier.tabDragSource(s: AppState, t: Tab, coords: () -> LayoutCoordinates?): Modifier = pointerInput(t) {
    fun root(local: Offset) = coords()?.localToRoot(local) ?: local
    detectDragGestures(
        onDragStart = { o -> s.tabDrag = TabDrag(t, t.title).also { it.pos = root(o) } },
        onDrag = { change, _ ->
            change.consume()
            val d = s.tabDrag ?: return@detectDragGestures
            d.pos = root(change.position)
            // Within the strip: move the tab to the slot under the pointer.
            if (d.pos.y <= s.tabStripRect.bottom) {
                val target = s.tabRects.entries.firstOrNull { (tab, r) -> tab !== t && tab in s.tabs && d.pos.x in r.left..r.right }?.key
                if (target != null) s.moveTab(t, s.tabs.indexOf(target))
            }
        },
        onDragEnd = {
            val d = s.tabDrag
            s.tabDrag = null
            if (d != null) splitZoneAt(d.pos, s.paneAreaRect)?.let { s.dropTabIntoPanes(d.tab, it) }
        },
        onDragCancel = { s.tabDrag = null },
    )
}

/** Moves [t] to [index] in the strip, keeping the same tab selected. */
fun AppState.moveTab(t: Tab, index: Int) {
    val from = tabs.indexOf(t)
    if (from < 0 || index < 0 || index >= tabs.size || from == index) return
    val selected = currentTab
    tabs.removeAt(from)
    tabs.add(index, t)
    tabIndex = tabs.indexOf(selected)
}

/**
 * Drops tab [dragged] on the current tab's file area: the current tab splits ([zone] says how and
 * on which side) and the dragged tab's active pane moves in with its history. Dragging the current
 * tab onto itself opens a second pane at the same folder. A pane pushed out of an already split tab
 * becomes a tab of its own, so nothing is lost.
 */
fun AppState.dropTabIntoPanes(dragged: Tab, zone: SplitZone) {
    val target = currentTab
    val moving: TabState
    if (dragged === target) {
        if (target.right != null) return
        moving = TabState(target.left.location).also { load(it) }
    } else {
        moving = dragged.active
        // The dragged tab gives up its active pane; a second pane it had stays behind as a tab.
        val rest = if (dragged.right == null) null else if (dragged.rightActive) dragged.left else dragged.right
        val i = tabs.indexOf(dragged)
        if (rest != null) tabs[i] = Tab(rest) else tabs.removeAt(i)
    }
    mergeIntoPanes(target, moving, zone)
}

private fun AppState.mergeIntoPanes(target: Tab, moving: TabState, zone: SplitZone) {
    val existing = target.right
    val (first, second, pushedOut) = when {
        existing == null -> if (zone.first) Triple(moving, target.left, null) else Triple(target.left, moving, null)
        zone.first -> Triple(moving, existing, target.left)
        else -> Triple(target.left, moving, existing)
    }
    val merged = Tab(first).also {
        it.right = second; it.arrangement = zone.arrangement; it.split = 0.5f; it.rightActive = !zone.first
    }
    val ti = tabs.indexOf(target)
    tabs[ti] = merged
    if (pushedOut != null) tabs.add(ti + 1, Tab(pushedOut))
    tabIndex = ti
}

/** Drawn over everything while a tab is dragged: the split preview and a chip under the pointer. */
@Composable
fun TabDragOverlay(s: AppState) {
    val d = s.tabDrag ?: return
    val p = LocalPalette.current
    val density = LocalDensity.current
    splitZoneAt(d.pos, s.paneAreaRect)?.let { SplitPreview(it, s.paneAreaRect) }
    // The dragged tab follows the pointer.
    Box(
        Modifier.offset { IntOffset(d.pos.x.roundToInt() + 12, d.pos.y.roundToInt() + 12) }
            .background(p.tabSelected, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) { T(d.title, size = 12.sp) }
}

/** The tinted half of [area] a pane dropped in [zone] will fill, with its label. */
@Composable
fun SplitPreview(zone: SplitZone, area: Rect) {
    val p = LocalPalette.current
    val density = LocalDensity.current
    val r = zone.previewRect(area)
    with(density) {
        Box(
            Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                .size(r.width.toDp(), r.height.toDp()).padding(4.dp)
                .background(p.accent.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                .border(2.dp, p.accent, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.background(p.flyout, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val vertical = zone.arrangement == PaneArrangement.Vertical
                Icon(if (vertical) Icons.Outlined.VerticalSplit else Icons.Outlined.HorizontalSplit, null, Modifier.size(16.dp), tint = p.accent)
                Spacer(Modifier.width(8.dp))
                T(if (vertical) S.splitVertical else S.splitHorizontal, size = 13.sp)
            }
        }
    }
}
