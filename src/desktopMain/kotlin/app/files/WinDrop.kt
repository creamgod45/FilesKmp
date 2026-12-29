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
        DragKeys.ctrl = Win32.keyDown(Win32.VK_CONTROL); DragKeys.shift = Win32.keyDown(Win32.VK_SHIFT); DragKeys.alt = Win32.keyDown(Win32.VK_MENU)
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
        val replace = !d.renames
        e.acceptDrop(action)
        val what = runCatching { d.paths.takeIf { it.isNotEmpty() }?.let { Incoming.FileList(it) } ?: Transfers.read(e.transferable, dragged = true) }
            .onFailure { ErrorLog.record(it, "drop") }.getOrNull()
        e.dropComplete(what != null)
        end()
        if (what == null) { s.toast = tr("This can't be saved as a file", "無法將此內容存成檔案"); return }
        s.receive(what, spot.folder, move = move, replace = replace)
        window.toFront()
    }

    /** Hands a drag that left the window to Windows. */
    private fun dragOut(paths: List<String>): Boolean {
        val c = host ?: return false
        val started = System.nanoTime()
        val handler = object : TransferHandler() {
            override fun createTransferable(c: JComponent?) = Transfers.FilesOut(paths, cut = null)
            override fun getSourceActions(c: JComponent?) = COPY_OR_MOVE or LINK
            override fun exportDone(source: JComponent?, data: java.awt.datatransfer.Transferable?, action: Int) {
                s.draggedOut = null; s.fileDrag = null
                source?.transferHandler = null
                // Swing swallows what goes wrong while starting the drag and only says "nothing happened", at once.
                if (action == NONE && System.nanoTime() - started < 50_000_000) ErrorLog.record(IllegalStateException("Windows did not start the drag"), "drag out")
                // Explorer moves the files itself; only the listing needs a look. Nothing is ever deleted here.
                s.refreshShown()
            }
        }
        return runCatching {
            val at = java.awt.MouseInfo.getPointerInfo().location.also { javax.swing.SwingUtilities.convertPointFromScreen(it, c) }
            s.draggedOut = paths
            val k = c.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
            handler.dragImage = chip(paths, k); handler.dragImageOffset = java.awt.Point((-14 * k).toInt(), (-10 * k).toInt())
            // Swing asks the component for its handler when the drag starts; without this nothing can be dragged out.
            c.transferHandler = handler
            handler.exportAsDrag(c, MouseEvent(c, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON1_DOWN_MASK, at.x, at.y, 0, false, MouseEvent.BUTTON1), TransferHandler.COPY)
            true
        }.onFailure { s.draggedOut = null; c.transferHandler = null; ErrorLog.record(it, "drag out") }.getOrDefault(false)
    }

    /** The label that follows the pointer outside the window: the file's name, or how many there are. */
    private fun chip(paths: List<String>, scale: Double): java.awt.Image {
        val text = if (paths.size == 1) java.io.File(paths[0]).name.ifEmpty { paths[0] }.let { if (it.length > 36) it.take(20) + "…" + it.takeLast(14) else it }
            else tr("${paths.size} items", "${paths.size} 個項目")
        val font = java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 13)
        val probe = java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB).createGraphics()
        val w = probe.getFontMetrics(font).stringWidth(text) + 24
        probe.dispose()
        val img = java.awt.image.BufferedImage((w * scale).toInt(), (30 * scale).toInt(), java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.scale(scale, scale) // Windows shows this picture pixel for pixel
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = java.awt.Color(0x25, 0x7d, 0xe0); g.fillRoundRect(0, 0, w, 30, 12, 12)
        g.color = java.awt.Color.WHITE; g.font = font
        g.drawString(text, 12, (30 - g.fontMetrics.height) / 2 + g.fontMetrics.ascent)
        g.dispose()
        return img
    }
}
