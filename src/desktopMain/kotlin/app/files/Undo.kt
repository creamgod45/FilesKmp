package app.files

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths

/** One thing a file operation did, in a form that can be taken back. */
sealed interface UndoStep {
    /** [from] is now at [to] (moved or renamed). */
    data class Moved(val from: String, val to: String) : UndoStep
    /** Something new at [path]: a copy, a new folder, a saved text. Taking it back puts it in the Recycle Bin. */
    data class Created(val path: String) : UndoStep
    /** Went to the Recycle Bin at [since] (ms) or just after; [modified] is its own date, to tell it from others of the same name. */
    data class Recycled(val path: String, val since: Long, val modified: Long? = null) : UndoStep
    /** A folder made on the way; taken back only while empty. */
    data class MadeDir(val path: String) : UndoStep
    /** An emptied folder that was removed. */
    data class RemovedDir(val path: String) : UndoStep
    /** A batch rename, (old, new); names may have been swapped among them. */
    data class Renamed(val pairs: List<Pair<String, String>>) : UndoStep
}

class UndoEntry(val label: String, val steps: List<UndoStep>, internal val again: Boolean = false)

/** The file operations of this session that Ctrl+Z can take back, newest last. */
class UndoHistory {
    private val entries = ArrayDeque<UndoEntry>()
    /** What Ctrl+Z would take back now, for the menu. */
    var next by mutableStateOf<String?>(null)
        private set

    @Synchronized fun push(e: UndoEntry) {
        if (e.steps.isEmpty()) return
        entries.addLast(e)
        while (entries.size > 50 || (entries.size > 1 && entries.sumOf { it.steps.size } > 200_000)) entries.removeFirst()
        next = entries.lastOrNull()?.label
    }

    /** Taken back another way (the rename dialog's own button). */
    @Synchronized fun forget(step: UndoStep) { entries.removeAll { it.steps == listOf(step) }; next = entries.lastOrNull()?.label }

    @Synchronized fun pop(): UndoEntry? = entries.removeLastOrNull().also { next = entries.lastOrNull()?.label }
}

object Undo {
    class Result(val done: Int, val failed: List<Pair<UndoStep, String>>, val moves: List<Pair<String, String>>)

    private fun exists(p: Path) = Files.exists(p, LinkOption.NOFOLLOW_LINKS)

    /** Takes [steps] back, last one first. Never replaces anything, and deletes nothing but empty folders the operation made. */
    fun run(steps: List<UndoStep>): Result {
        var done = 0
        val failed = ArrayList<Pair<UndoStep, String>>()
        val moves = ArrayList<Pair<String, String>>()
        // Read once, before anything taken back adds its own entries to the bin.
        val bin = if (steps.any { it is UndoStep.Recycled }) RecycleBin.byOriginalPath() else emptyMap()
        for (s in steps.asReversed()) try {
            when (s) {
                is UndoStep.Moved -> { moveBack(Paths.get(s.to), Paths.get(s.from)); moves += s.to to s.from }
                is UndoStep.Created -> if (exists(Paths.get(s.path))) {
                    if (!hasBin(s.path)) throw IOException(tr("this drive has no Recycle Bin, so the copy was kept", "此磁碟沒有資源回收筒，已保留副本"))
                    if (!Fs.recycle(listOf(s.path))) throw IOException(tr("in use, or no permission", "使用中或權限不足"))
                }
                is UndoStep.Recycled -> {
                    val e = bin[s.path.lowercase()].orEmpty().filter { it.deleted >= s.since - 100 && (s.modified == null || java.io.File(it.dataPath).lastModified() == s.modified) }.minByOrNull { it.deleted }
                        ?: throw IOException(tr("no longer in the Recycle Bin", "已不在資源回收筒"))
                    RecycleBin.restoreTo(e, Paths.get(s.path))
                }
                is UndoStep.MadeDir -> runCatching { Files.delete(Paths.get(s.path)) }
                is UndoStep.RemovedDir -> Files.createDirectories(Paths.get(s.path))
                is UndoStep.Renamed -> {
                    val back = s.pairs.map { (old, new) -> RenameRow(FsExtra.item(new) ?: throw IOException(S.undoFailed), Paths.get(old).fileName.toString(), null) }
                    // The names to go back to must be free, or belong to the batch itself.
                    val now = s.pairs.map { it.second.lowercase() }.toSet()
                    if (s.pairs.any { (old, _) -> old.lowercase() !in now && exists(Paths.get(old)) }) throw IOException(taken())
                    val (ok, err) = RenameEngine.perform(back)
                    if (err != null) throw IOException(err)
                    moves += ok
                }
            }
            done++
        } catch (e: Exception) { failed += s to (e.takeIf { it is IOException && it !is java.nio.file.FileSystemException }?.message ?: tr("in use, moved away, or no permission", "使用中、已移走或權限不足")) }
        return Result(done, failed.asReversed(), moves)
    }

    private fun taken() = tr("something else has that name now", "原本的位置已有同名項目")

    private fun moveBack(now: Path, before: Path) {
        if (!exists(now)) throw IOException(tr("it is no longer there", "項目已不在該處"))
        // Only the letter case changed: the "other" file is this one.
        if (exists(before) && !Files.isSameFile(now, before)) throw IOException(taken())
        before.parent?.let { Files.createDirectories(it) }
        if (now.root == before.root || !Files.isDirectory(now, LinkOption.NOFOLLOW_LINKS)) try { Files.move(now, before); return } catch (_: java.nio.file.DirectoryNotEmptyException) {}
        // A folder on another drive: copied back completely before anything there is removed.
        val job = CopyJob(-1, OpKind.Move, listOf(now.toString()), before.parent.toString()).apply { targets = mapOf(now.toString() to before.toString()) }
        CopyEngine.run(job)
        if (job.failures.isNotEmpty()) throw IOException(job.failures[0].reason)
    }

    fun hasBin(path: String) = !NetworkFs.isUnc(path) && !CopyEngine.isUsb(path)
}

/** Ctrl+Z: takes back the last copy, move, rename, delete or new item. In the Recycle Bin it restores the selection. */
fun AppState.undoLast() {
    if (tab.isRecycleBin && tab.selection.isNotEmpty()) { restoreSelected(); return }
    if (undoing || busyWithFiles()) { toast = tr("Wait for the current file operation to finish", "請等目前的檔案作業完成"); return }
    val e = undo.pop() ?: run { toast = tr("Nothing to undo", "沒有可以復原的操作"); return }
    undoing = true
    runTask(tr("Undoing: ", "正在復原：") + e.label, openNow = false) {
        try {
            val r = withContext(Dispatchers.IO) { Undo.run(e.steps) }
            r.moves.forEach { (a, b) -> tagStore.movePath(a, b); MetaStore.movePath(a, b) }
            // What didn't work can be tried once more (a file that was open, say).
            if (r.failed.isNotEmpty() && !e.again) undo.push(UndoEntry(e.label, r.failed.map { it.first }, again = true))
            toast = if (r.failed.isEmpty()) tr("Undone: ", "已復原：") + e.label
                else tr("${r.failed.size} step(s) couldn't be undone: ", "有 ${r.failed.size} 個步驟無法復原：") + r.failed[0].second
        } finally { undoing = false }
        refreshShown()
        refreshRecycleInfo()
    }
}
