package app.files

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Component
import java.awt.Container
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.awt.dnd.DropTargetListener
import java.awt.event.MouseEvent
import javax.swing.JComponent
import javax.swing.TransferHandler

/**
 * Dragging between this window and the rest of Windows, both ways. In: anything a program lets you drag —
 * files and folders from the desktop or Explorer, mail attachments, pictures and links from a browser, items
 * inside an archive, text — lands in the folder, pane or tab under the pointer. Out: files dragged past the
 * window's edge become an ordinary Windows drag.
 */
class WinDrop(private val s: AppState, private val window: java.awt.Window) : DropTargetListener {
    private var host: JComponent? = null
    private var springTab: Tab? = null
    private var spring: Job? = null

    /** Takes over the drop target Compose put on its root component (this app uses no Compose drop targets). */
    fun install(): Boolean {
        val c = find(window) ?: return false
        host = c
        c.dropTarget = DropTarget(c, DnDConstants.ACTION_COPY_OR_MOVE or DnDConstants.ACTION_LINK, this, true)
        s.dragOut = ::dragOut
        return true
    }

    private fun find(c: Component): JComponent? {
        if (c is JComponent && c.dropTarget != null) return c
        if (c is Container) for (k in c.components) find(k)?.let { return it }
        return null
    }

    private fun position(p: java.awt.Point): Offset {
        val scale = host?.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        return Offset((p.x * scale).toFloat(), (p.y * scale).toFloat())
    }

    /** Files picked up in this window and dragged back into it keep their paths; others are known at the drop. */
    private fun begin(e: DropTargetDragEvent): FileDrag? {
        s.fileDrag?.let { return it }
        if (s.dialogOpen || s.confirmDelete != null || s.pasteQuestion != null || s.textSave != null) return null
        if (!Transfers.accepts(e.transferable)) return null
        val own = s.draggedOut
        return FileDrag(own ?: emptyList(), external = own == null).also {
            it.kind = Transfers.kindOf(e.transferable)
            // Windows lets the list be read while the drag is still moving; needed for "same drive = move".
            if (own == null && it.kind == ClipKind.Files) it.peek = runCatching {
                (e.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<java.io.File>().map { f -> f.path }
            }.getOrDefault(emptyList())
            s.fileDrag = it
        }
    }

    private fun answer(e: DropTargetDragEvent) {
        val d = begin(e)
        if (d == null) { e.rejectDrag(); return }
        DragKeys.ctrl = Win32.keyDown(Win32.VK_CONTROL); DragKeys.shift = Win32.keyDown(Win32.VK_SHIFT)
        d.pos = position(e.location)
        springLoad(d.pos)
        val spot = s.dropSpot(d)
        if (spot == null) { e.rejectDrag(); return }
        val move = d.kind == ClipKind.Files && d.movesInto(spot.folder)
        val can = e.sourceActions
        // The cursor shows what will happen; what the source is told at the drop is decided in [drop].
        e.acceptDrag(if (move && can and DnDConstants.ACTION_MOVE != 0) DnDConstants.ACTION_MOVE else if (can and DnDConstants.ACTION_COPY != 0) DnDConstants.ACTION_COPY else can)
    }

    /** Resting on a tab for a moment opens it, so files can be dropped into a folder inside. */
    private fun springLoad(pos: Offset) {
        val t = s.tabRects.entries.firstOrNull { it.key in s.tabs && it.value.contains(pos) }?.key
        if (t === springTab) return
        spring?.cancel(); springTab = t
        if (t != null && t !== s.currentTab) spring = s.scope.launch { delay(600); s.tabs.indexOf(t).takeIf { it >= 0 }?.let { s.tabIndex = it } }
    }

    private fun end() { spring?.cancel(); springTab = null; s.fileDrag = null }

    override fun dragEnter(e: DropTargetDragEvent) = answer(e)
    override fun dragOver(e: DropTargetDragEvent) = answer(e)
    override fun dropActionChanged(e: DropTargetDragEvent) = answer(e)
    override fun dragExit(e: DropTargetEvent) = end()

    override fun drop(e: DropTargetDropEvent) {
        val d = s.fileDrag
        d?.pos = position(e.location)
        val spot = d?.let { s.dropSpot(it) }
        val can = e.sourceActions
        // Always answered as a copy (or link), even when this app will move the files itself: a source that
        // hears "move" may delete its originals at once, before they have been copied.
        val action = when { can and DnDConstants.ACTION_COPY != 0 -> DnDConstants.ACTION_COPY; can and DnDConstants.ACTION_LINK != 0 -> DnDConstants.ACTION_LINK; else -> 0 }
        if (d == null || spot == null || action == 0) { e.rejectDrop(); end(); return }
        val move = d.kind == ClipKind.Files && d.movesInto(spot.folder)
        e.acceptDrop(action)
        val what = runCatching { d.paths.takeIf { it.isNotEmpty() }?.let { Incoming.FileList(it) } ?: Transfers.read(e.transferable, dragged = true) }
            .onFailure { ErrorLog.record(it, "drop") }.getOrNull()
        e.dropComplete(what != null)
        end()
        if (what == null) { s.toast = tr("This can't be saved as a file", "無法將此內容存成檔案"); return }
        s.receive(what, spot.folder, move = move)
        window.toFront()
    }

    /** Hands a drag that left the window to Windows. */
    private fun dragOut(paths: List<String>): Boolean {
        val c = host ?: return false
        val handler = object : TransferHandler() {
            override fun createTransferable(c: JComponent?) = Transfers.FilesOut(paths, cut = false)
            override fun getSourceActions(c: JComponent?) = COPY_OR_MOVE or LINK
            override fun exportDone(source: JComponent?, data: java.awt.datatransfer.Transferable?, action: Int) {
                s.draggedOut = null; s.fileDrag = null
                // Explorer moves the files itself; only the listing needs a look. Nothing is ever deleted here.
                s.refreshShown()
            }
        }
        return runCatching {
            val at = java.awt.MouseInfo.getPointerInfo().location.also { javax.swing.SwingUtilities.convertPointFromScreen(it, c) }
            s.draggedOut = paths
            handler.exportAsDrag(c, MouseEvent(c, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, at.x, at.y, 0, false, MouseEvent.BUTTON1), TransferHandler.COPY)
            true
        }.onFailure { s.draggedOut = null; ErrorLog.record(it, "drag out") }.getOrDefault(false)
    }
}
