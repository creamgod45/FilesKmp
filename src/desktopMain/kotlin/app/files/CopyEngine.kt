package app.files

import androidx.compose.runtime.*
import com.sun.nio.file.ExtendedOpenOption
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds

enum class OpKind { Copy, Move }
/** [Partial]: finished, but some items couldn't be copied (listed in [CopyJob.failures]); everything else was. */
enum class JobState { Queued, Running, Done, Partial, Failed, Cancelled }

/** One item that couldn't be copied or moved, and where it was meant to go. */
class CopyFailure(val src: String, val dst: String, val reason: String, val denied: Boolean)

/**
 * One copy or move task. Progress lives in plain atomics written by the worker;
 * the UI reads them on a 100 ms tick, so the copy never waits for the UI.
 */
class CopyJob(val id: Int, val kind: OpKind, val sources: List<String>, val destDir: String) {
    var state by mutableStateOf(JobState.Queued)
    var error by mutableStateOf<String?>(null)
    val totalBytes = AtomicLong(0)
    val doneBytes = AtomicLong(0)
    val totalFiles = AtomicLong(0)
    val doneFiles = AtomicLong(0)
    @Volatile var currentFile: String = ""
    /** True while the folders are still being read to count files and bytes. */
    @Volatile var scanning = true
    val cancelled = AtomicBoolean(false)
    /** Items skipped because of an error; the job goes on without them. */
    val failures: MutableList<CopyFailure> = java.util.concurrent.CopyOnWriteArrayList()
    /** Where each source ended up (a name may have changed to avoid a conflict); only sources that made it completely. */
    val results: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()
    /** Exact targets for a retry (source to destination); otherwise each source goes into [destDir] under its own name. */
    @Volatile var targets: Map<String, String> = emptyMap()
    /** Same name at the destination: true replaces it (folders are merged), false gives the new one another name. */
    @Volatile var replace = false
    /** How many files were replaced; the old ones went to the Recycle Bin where the drive has one. */
    val replaced = AtomicLong(0)
    /** What this job did, for Ctrl+Z (Undo.kt); by source, and by whether the source's place at the destination was free. */
    internal val steps = LinkedHashMap<String, MutableList<UndoStep>>()
    internal val fresh = HashMap<String, String>()
    fun undoSteps(): List<UndoStep> = steps.flatMap { (root, list) ->
        // A whole item that arrived in a free place is one step, however many files it holds.
        val dst = fresh[root]?.takeIf { results[root] == it }
        if (dst == null) list else listOf(if (kind == OpKind.Move) UndoStep.Moved(root, dst) else UndoStep.Created(dst))
    }
    /** Runs once the job ended with nothing left to retry (removes a drop's temporary files). */
    @Volatile var cleanup: (() -> Unit)? = null
    var startedAt = 0L
    var finishedAt = 0L
    val devices: Set<String> = (sources.map { CopyEngine.deviceOf(it) } + CopyEngine.deviceOf(destDir)).toSet()

    // UI snapshot (refreshed by the tick)
    var uiDone by mutableStateOf(0L)
    var uiTotal by mutableStateOf(0L)
    var uiSpeed by mutableStateOf(0.0)
    var uiFile by mutableStateOf("")
    var uiScanning by mutableStateOf(true)
    var uiDoneFiles by mutableStateOf(0L)
    var uiTotalFiles by mutableStateOf(0L)

    val shortTitle: String
        get() = if (S.zh) "${if (kind == OpKind.Copy) "複製" else "移動"} ${sources.size} 個項目" else "${if (kind == OpKind.Copy) "copy" else "move"} ${sources.size} item${if (sources.size == 1) "" else "s"}"
    val title: String
        get() = if (S.zh) "${if (kind == OpKind.Copy) "複製" else "移動"} ${sources.size} 個項目到 ${Fs.displayName(destDir)}"
            else "${if (kind == OpKind.Copy) "Copying" else "Moving"} ${sources.size} item${if (sources.size == 1) "" else "s"} to ${Fs.displayName(destDir)}"
}

object CopyEngine {
    val jobs = mutableStateListOf<CopyJob>()
    private var nextId = 1
    private val busy = HashMap<String, Int>()
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var diskOfLetter: Map<Char, String> = emptyMap()
    @Volatile private var solidState: Set<String> = emptySet()
    @Volatile private var usbDisks: Set<String> = emptySet()
    var disksLoaded by mutableStateOf(false)

    fun isUsb(root: String) = deviceOf(root) in usbDisks
    var onJobFinished: ((CopyJob) -> Unit)? = null

    /** Spinning disks (and anything unknown) take one task at a time; SSDs take several. */
    private fun limitFor(device: String) = if (device in solidState) M.SSD_PARALLEL_JOBS else 1

    init {
        // Which physical disk each drive letter lives on (two partitions of one disk
        // count as one device) and which disks are SSDs. Looked up once, in the background.
        scope.launch {
            try {
                val text = Fs.powershell(
                    "Get-Partition | Where-Object DriveLetter | ForEach-Object { \"P`t\$(\$_.DriveLetter)`t\$(\$_.DiskNumber)\" }; " +
                        "Get-PhysicalDisk | ForEach-Object { \"D`t\$(\$_.DeviceId)`t\$(\$_.MediaType)\" }; " +
                        "Get-Disk | ForEach-Object { \"U`t\$(\$_.Number)`t\$(\$_.BusType)\" }",
                    15_000,
                ) ?: return@launch
                val rows = text.lines().map { it.trim().split('\t') }.filter { it.size == 3 }
                diskOfLetter = rows.filter { it[0] == "P" && it[1].length == 1 }.associate { it[1].uppercase()[0] to "disk${it[2]}" }
                usbDisks = rows.filter { it[0] == "U" && it[2].equals("USB", true) }.map { "disk${it[1]}" }.toSet()
                solidState = rows.filter { it[0] == "D" && it[2].equals("SSD", true) }.map { "disk${it[1]}" }.toSet()
                disksLoaded = true
            } catch (_: Exception) {
            }
        }
        scope.launch {
            while (true) {
                delay(M.PROGRESS_INTERVAL_MS.milliseconds)
                tick()
            }
        }
    }

    fun describeDisks(): String = "disks=$diskOfLetter ssd=$solidState"

    fun deviceOf(path: String): String {
        val root = Paths.get(path).root?.toString() ?: path
        if (root.length >= 2 && root[1] == ':') {
            val letter = root[0].uppercaseChar()
            return diskOfLetter[letter] ?: "drive$letter"
        }
        // UNC: one device per server
        return root.trim('\\').substringBefore('\\').lowercase().ifEmpty { root }
    }

    fun submit(kind: OpKind, sources: List<String>, destDir: String, targets: Map<String, String> = emptyMap(), cleanup: (() -> Unit)? = null, replace: Boolean = false): CopyJob {
        val job = CopyJob(nextId++, kind, sources, destDir)
        job.targets = targets
        job.cleanup = cleanup
        job.replace = replace
        jobs.add(0, job)
        schedule()
        return job
    }

    fun cancel(job: CopyJob) {
        job.cancelled.set(true)
        if (job.state == JobState.Queued) {
            job.state = JobState.Cancelled
            schedule()
        }
    }

    /** Tries the items that failed once more, to the same places. */
    fun retry(job: CopyJob): CopyJob? {
        val left = job.failures.toList()
        if (left.isEmpty()) return null
        jobs.remove(job)
        return submit(job.kind, left.map { it.src }, job.destDir, left.associate { it.src to it.dst }, job.cleanup, job.replace)
    }

    fun clearFinished() {
        jobs.removeAll { it.state != JobState.Queued && it.state != JobState.Running }
    }

    /** Starts every queued job whose disks are all free: one job per disk at a time, different disks in parallel. */
    private fun schedule() {
        synchronized(lock) {
            for (job in jobs.reversed()) {
                if (job.state != JobState.Queued || job.cancelled.get()) continue
                if (job.devices.any { (busy[it] ?: 0) >= limitFor(it) }) continue
                job.devices.forEach { busy[it] = (busy[it] ?: 0) + 1 }
                job.state = JobState.Running
                job.startedAt = System.nanoTime()
                scope.launch {
                    try {
                        run(job)
                        job.state = when {
                            job.cancelled.get() -> JobState.Cancelled
                            job.failures.isNotEmpty() -> JobState.Partial
                            else -> JobState.Done
                        }
                    } catch (e: Throwable) {
                        job.error = e.message ?: e.toString()
                        job.state = if (job.cancelled.get()) JobState.Cancelled else JobState.Failed
                    } finally {
                        job.finishedAt = System.nanoTime()
                        synchronized(lock) { job.devices.forEach { d -> busy[d] = ((busy[d] ?: 1) - 1).coerceAtLeast(0) } }
                        tick()
                        if (job.state == JobState.Done || job.state == JobState.Cancelled) runCatching { job.cleanup?.invoke() }
                        onJobFinished?.invoke(job)
                        schedule()
                    }
                }
            }
        }
    }

    private fun tick() {
        for (job in jobs.toList()) {
            if (job.state != JobState.Running && job.uiDone == job.doneBytes.get() && job.uiDoneFiles == job.doneFiles.get() && job.uiScanning == job.scanning) continue
            job.uiScanning = job.scanning
            job.uiDoneFiles = job.doneFiles.get()
            job.uiTotalFiles = job.totalFiles.get()
            job.uiDone = job.doneBytes.get()
            job.uiTotal = job.totalBytes.get()
            job.uiFile = job.currentFile
            val end = if (job.finishedAt > 0) job.finishedAt else System.nanoTime()
            val secs = (end - job.startedAt) / 1e9
            job.uiSpeed = if (secs > 0) job.uiDone / secs else 0.0
        }
    }

    // ---------------------------------------------------------------- worker

    private class Planned(val src: Path, val dst: Path, val size: Long, val isDir: Boolean, val root: String)

    /** A junction or mounted folder: its contents live elsewhere. (OneDrive folders are reparse points too, but resolve to themselves.) */
    private fun isJunction(dir: Path, attrs: BasicFileAttributes): Boolean {
        if (!attrs.isOther) return false
        return runCatching {
            val parent = dir.toAbsolutePath().parent ?: return false
            !dir.toRealPath().toString().equals(parent.toRealPath().resolve(dir.fileName).toString(), ignoreCase = true)
        }.getOrDefault(true)
    }

    private fun reasonOf(e: Throwable): String = when (e) {
        is AccessDeniedException -> tr("Access denied", "權限不足")
        is NoSuchFileException -> tr("Not found", "找不到此項目")
        is FileAlreadyExistsException -> tr("A file with this name is in the way", "已有同名的檔案，無法建立資料夾")
        is FileSystemException -> e.reason?.trim() ?: e.message ?: e.javaClass.simpleName
        else -> e.message ?: e.javaClass.simpleName
    }

    /**
     * Copies or moves everything it can. An item that fails (no permission, in use, …) is noted in
     * [CopyJob.failures] and the rest goes on. A move only ever deletes sources whose copy is complete.
     * Only a full or vanished destination ends the job early.
     */
    fun run(job: CopyJob) {
        val destRoot = Paths.get(job.destDir)
        val plan = ArrayList<Planned>()
        val renames = ArrayList<Pair<Path, Path>>()
        val taken = HashSet<String>()
        fun log(root: String, s: UndoStep) { job.steps.getOrPut(root) { ArrayList() } += s }
        fun fail(src: Path, dst: Path, e: Throwable) { job.failures += CopyFailure(src.toString(), dst.toString(), reasonOf(e), e is AccessDeniedException) }

        fun plan(src: Path, dst: Path) {
            // Count sizes in the same pass that builds the plan (no separate scan racing the copy).
            Files.walkFileTree(src, object : SimpleFileVisitor<Path>() {
                fun target(p: Path): Path = if (p == src) dst else dst.resolve(src.relativize(p).toString())
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (job.cancelled.get()) return FileVisitResult.TERMINATE
                    if (dir != src && isJunction(dir, attrs)) {
                        job.failures += CopyFailure(dir.toString(), target(dir).toString(), tr("A link to another folder; not followed", "這是指向其他資料夾的連結，未跟隨"), false)
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    plan += Planned(dir, target(dir), 0, true, src.toString())
                    return FileVisitResult.CONTINUE
                }
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (job.cancelled.get()) return FileVisitResult.TERMINATE
                    plan += Planned(file, target(file), attrs.size(), false, src.toString())
                    job.totalBytes.addAndGet(attrs.size())
                    job.totalFiles.incrementAndGet()
                    return FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult { fail(file, target(file), exc); return FileVisitResult.CONTINUE }
                // Part of the folder couldn't be read: what was read is still copied.
                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult { if (exc != null) fail(dir, target(dir), exc); return FileVisitResult.CONTINUE }
            })
        }

        for (s in job.sources) {
            if (job.cancelled.get()) return
            val src = Paths.get(s).toAbsolutePath()
            val fixed = job.targets[s]
            var dst = fixed?.let { Paths.get(it) } ?: destRoot.resolve(src.fileName.toString())
            try {
                if (destRoot.toAbsolutePath().startsWith(src)) {
                    job.failures += CopyFailure(s, dst.toString(), tr("The destination is inside this folder", "目的地位於此資料夾之內"), false); continue
                }
                if (fixed == null) {
                    if (job.kind == OpKind.Move && src == dst.toAbsolutePath()) continue
                    // Two sources can share a name (search results, tags): neither may overwrite the other.
                    // Replacing is only for something else that is in the way: never the item itself or a folder it sits in.
                    val replaces = job.replace && Files.exists(dst, LinkOption.NOFOLLOW_LINKS) && dst.toString().lowercase() !in taken &&
                        !src.startsWith(dst) && !Files.isSameFile(src, dst)
                    if (!replaces) while (Files.exists(dst, LinkOption.NOFOLLOW_LINKS) || dst.toString().lowercase() in taken) dst = uniqueCopyName(dst, taken)
                }
                // A retry replaces only what this job left there (same size), never a different file made since.
                else if (!job.replace && Files.isRegularFile(dst) && Files.isRegularFile(src) && Files.size(dst) != Files.size(src)) dst = uniqueCopyName(dst, taken)
                taken += dst.toString().lowercase()
                if (!Files.exists(dst, LinkOption.NOFOLLOW_LINKS)) job.fresh[src.toString()] = dst.toString()
                // On a retry the folder is already there: its missing contents are copied into it.
                if (job.kind == OpKind.Move && src.root == destRoot.toAbsolutePath().root && !Files.exists(dst)) { renames += src to dst; job.totalFiles.incrementAndGet() }
                else plan(src, dst)
            } catch (e: Exception) { fail(src, dst, e) }
        }
        // Moves inside one drive are just renames.
        for ((src, dst) in renames) {
            if (job.cancelled.get()) return
            job.currentFile = src.fileName.toString()
            try { withRetry { Files.move(src, dst) }; job.results[src.toString()] = dst.toString(); log(src.toString(), UndoStep.Moved(src.toString(), dst.toString())); job.doneFiles.incrementAndGet() }
            catch (_: DirectoryNotEmptyException) {
                // The folder lives on another volume mounted under this drive letter: copy it, then delete.
                job.totalFiles.decrementAndGet()
                try { plan(src, dst) } catch (e: Exception) { fail(src, dst, e) }
            } catch (e: Exception) { fail(src, dst, e) }
        }
        job.scanning = false

        val failedDirs = HashSet<Path>()
        val copied = ArrayList<Planned>()
        for (item in plan) {
            if (job.cancelled.get()) return
            // Under a folder that couldn't be created: that folder is the one failure to report and retry.
            if (item.dst.parent in failedDirs) { if (item.isDir) failedDirs.add(item.dst); continue }
            try {
                if (item.isDir) { if (!Files.exists(item.dst)) { Files.createDirectories(item.dst); log(item.root, UndoStep.MadeDir(item.dst.toString())) } else Files.createDirectories(item.dst) }
                else {
                    job.currentFile = item.src.fileName.toString()
                    val before = job.doneBytes.get()
                    if (job.replace) {
                        val rename = job.kind == OpKind.Move && item.src.root == item.dst.toAbsolutePath().root
                        val clash = Files.exists(item.dst, LinkOption.NOFOLLOW_LINKS)
                        if (clash || rename) {
                            try { withRetry { job.doneBytes.set(before); if (clash) replaceFile(job, item, rename) else Files.move(item.src, item.dst) } }
                            catch (e: Exception) { job.doneBytes.set(before); throw e }
                            if (job.cancelled.get()) return
                            job.doneBytes.set(before + item.size)
                            if (rename) log(item.root, UndoStep.Moved(item.src.toString(), item.dst.toString())) else copied += item
                            job.doneFiles.incrementAndGet()
                            continue
                        }
                    }
                    try { withRetry { job.doneBytes.set(before); copyFile(item.src, item.dst, item.size, job.doneBytes, job.cancelled) } }
                    catch (e: Exception) { job.doneBytes.set(before); throw e }
                    if (job.cancelled.get()) return
                    copied += item
                    if (job.kind == OpKind.Copy) log(item.root, UndoStep.Created(item.dst.toString()))
                    job.doneFiles.incrementAndGet()
                }
            } catch (e: Exception) {
                if (job.cancelled.get()) return
                fail(item.src, item.dst, e)
                if (item.isDir) failedDirs.add(item.dst)
                if (!Files.isDirectory(destRoot)) throw IOException(tr("The destination is no longer available", "目的地已無法使用"))
                if (e !is AccessDeniedException && !item.isDir && runCatching { Files.getFileStore(destRoot).usableSpace < item.size }.getOrDefault(false))
                    throw IOException(tr("Not enough free space on the destination", "目的地磁碟空間不足"))
            }
        }
        if (job.kind == OpKind.Move) {
            for (item in copied) {
                try {
                    if (Files.size(item.dst) != Files.size(item.src)) throw IOException(tr("The file changed while it was being moved; the original was kept", "檔案在移動時有變動，已保留原始檔"))
                    runCatching { Files.getFileAttributeView(item.src, java.nio.file.attribute.DosFileAttributeView::class.java)?.let { v -> if (v.readAttributes().isReadOnly) v.setReadOnly(false) } }
                    withRetry { Files.delete(item.src) }
                    log(item.root, UndoStep.Moved(item.src.toString(), item.dst.toString()))
                } catch (e: Exception) { fail(item.src, item.dst, e); log(item.root, UndoStep.Created(item.dst.toString())) }
            }
            // Folders go only once they are empty (deepest first): anything that wasn't copied stays where it was.
            for (item in plan.asReversed()) if (item.isDir) try { Files.delete(item.src); log(item.root, UndoStep.RemovedDir(item.src.toString())) } catch (_: Exception) {}
        }
        val bad = job.failures.map { Paths.get(it.src) }
        for (item in plan) if (item.src.toString() == item.root && bad.none { it.startsWith(item.src) }) job.results[item.root] = item.dst.toString()
    }

    /**
     * Puts [item] in the place of the file already there. The new file first arrives complete under a temporary name
     * beside it; only then does the old one go to the Recycle Bin. Whatever fails, one of the two is always whole.
     * With [rename] (a move on the same drive) nothing is copied.
     */
    private fun replaceFile(job: CopyJob, item: Planned, rename: Boolean) {
        val (src, dst) = item.src to item.dst
        if (Files.isDirectory(dst)) throw FileSystemException(dst.toString(), null, tr("A folder with this name is in the way", "已有同名的資料夾，未取代"))
        if (Files.isSameFile(src, dst)) throw FileSystemException(dst.toString(), null, tr("Source and destination are the same file", "來源與目的地是同一個檔案"))
        val tmp = dst.resolveSibling(".fk-${java.util.UUID.randomUUID().toString().take(8)}.tmp")
        try {
            if (rename) Files.move(src, tmp) else {
                copyFile(src, tmp, item.size, job.doneBytes, job.cancelled)
                if (job.cancelled.get()) { Files.deleteIfExists(tmp); return }
                if (Files.size(tmp) != Files.size(src)) throw IOException(tr("The file changed while it was being copied", "檔案在複製時有變動"))
            }
            // The very same file again: nothing worth keeping in the Recycle Bin.
            val same = job.kind == OpKind.Copy && Files.size(tmp) == Files.size(dst) && Files.getLastModifiedTime(tmp) == Files.getLastModifiedTime(dst)
            if (!same) {
                val at = System.currentTimeMillis(); val made = dst.toFile().lastModified()
                if (Fs.recycle(listOf(dst.toString()))) job.steps.getOrPut(item.root) { ArrayList() } += UndoStep.Recycled(dst.toString(), at, made)
            }
            if (Files.exists(dst)) runCatching { Files.getFileAttributeView(dst, java.nio.file.attribute.DosFileAttributeView::class.java)?.let { v -> if (v.readAttributes().isReadOnly) v.setReadOnly(false) } }
            Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING)
            job.replaced.incrementAndGet()
            if (!same && job.kind == OpKind.Copy) job.steps.getOrPut(item.root) { ArrayList() } += UndoStep.Created(dst.toString())
        } catch (e: Exception) {
            if (Files.exists(tmp)) { if (rename) Files.move(tmp, src) else runCatching { Files.deleteIfExists(tmp) } }
            throw e
        }
    }

    /** A scanner or indexer may hold a file for a moment: a few short retries. A missing permission is not retried. */
    private fun withRetry(block: () -> Unit) {
        for (attempt in 0..2) try { block(); return } catch (e: FileSystemException) {
            if (attempt == 2 || e is AccessDeniedException || e is NoSuchFileException || e is DirectoryNotEmptyException) throw e
            Thread.sleep(80L * (attempt + 1))
        }
    }

    fun uniqueCopyName(dst: Path, taken: Set<String> = emptySet()): Path {
        val name = dst.fileName.toString()
        val isDir = Files.isDirectory(dst)
        val base = if (isDir || !name.contains('.')) name else name.substringBeforeLast('.')
        val ext = if (isDir || !name.contains('.')) "" else "." + name.substringAfterLast('.')
        var candidate = dst.resolveSibling("$base - Copy$ext")
        var i = 2
        while (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS) || candidate.toString().lowercase() in taken) {
            candidate = dst.resolveSibling("$base - Copy ($i)$ext"); i++
        }
        return candidate
    }

    private fun isSsd(p: Path) = deviceOf(p.toString()) in solidState

    /**
     * Copies one file. Small files, and big files going from SSD to SSD, use Windows'
     * own copy routine (fastest there, measured). Big files touching a hard disk use
     * large unbuffered chunks with several I/Os in flight.
     */
    fun copyFile(src: Path, dst: Path, size: Long, done: AtomicLong, cancelled: AtomicBoolean) {
        val forceOwn = System.getProperty("copy.engine") == "own"
        if (size < M.DIRECT_IO_THRESHOLD || (!forceOwn && isSsd(src) && isSsd(dst))) {
            windowsCopy(src, dst, size, done, cancelled)
            return
        }
        val before = done.get()
        try {
            pipelinedCopy(src, dst, size, done, cancelled, direct = true)
        } catch (e: IOException) {
            if (cancelled.get()) throw e
            done.set(before)
            buffered(src, dst, size, done, cancelled)
        } catch (e: UnsupportedOperationException) {
            done.set(before)
            buffered(src, dst, size, done, cancelled)
        }
        try {
            Files.setLastModifiedTime(dst, Files.getLastModifiedTime(src))
        } catch (_: Exception) {
        }
        if (cancelled.get()) Files.deleteIfExists(dst)
    }

    /** Never leaves half a file behind when it fails. */
    private fun buffered(src: Path, dst: Path, size: Long, done: AtomicLong, cancelled: AtomicBoolean) {
        try { pipelinedCopy(src, dst, size, done, cancelled, direct = false) }
        catch (e: Exception) { runCatching { Files.deleteIfExists(dst) }; throw e }
    }

    /** Windows copy routine; progress for big files comes from watching the destination grow. */
    private fun windowsCopy(src: Path, dst: Path, size: Long, done: AtomicLong, cancelled: AtomicBoolean) {
        val before = done.get()
        val copier = Thread.currentThread()
        val watcher = if (size >= M.DIRECT_IO_THRESHOLD) Thread.ofVirtual().start {
            try {
                while (true) {
                    Thread.sleep(M.PROGRESS_INTERVAL_MS)
                    val now = try { Files.size(dst) } catch (_: Exception) { 0L }
                    done.set(before + now.coerceAtMost(size))
                    // INTERRUPTIBLE below: Windows stops the copy at once and removes the partial file.
                    if (cancelled.get()) { copier.interrupt(); break }
                }
            } catch (_: InterruptedException) {
            }
        } else null
        try {
            if (cancelled.get()) return
            Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES, com.sun.nio.file.ExtendedCopyOption.INTERRUPTIBLE)
        } finally {
            watcher?.interrupt()
            Thread.interrupted()
            watcher?.join()
            Thread.interrupted()
            done.set(before + size)
        }
    }

    /**
     * Large-file copy: the file is cut into big chunks and several workers, each with
     * its own read and write handle, keep several reads and writes in flight at once
     * (like FastCopy's overlapped I/O). With [direct] the Windows file cache is bypassed.
     */
    private fun pipelinedCopy(src: Path, dst: Path, size: Long, done: AtomicLong, cancelled: AtomicBoolean, direct: Boolean) {
        val align = 4096L
        val chunk = (System.getProperty("copy.chunkMb")?.toLongOrNull()?.times(1024 * 1024)) ?: M.COPY_BUFFER_BYTES.toLong()
        val chunks = (size + chunk - 1) / chunk
        val workers = (System.getProperty("copy.depth")?.toLongOrNull() ?: M.COPY_IO_DEPTH.toLong()).coerceAtMost(chunks).coerceAtLeast(1).toInt()
        val rounded = if (direct) ((size + align - 1) / align) * align else size
        // Size the destination once up front so the workers don't each have to grow it.
        val prealloc = System.getProperty("copy.prealloc")?.toBoolean() ?: M.COPY_PREALLOCATE
        RandomAccessFile(dst.toFile(), "rw").use { it.setLength(0); if (prealloc) it.setLength(rounded) }
        val readOpts = mutableSetOf<OpenOption>(StandardOpenOption.READ)
        val writeOpts = mutableSetOf<OpenOption>(StandardOpenOption.WRITE)
        if (direct) {
            readOpts += ExtendedOpenOption.DIRECT
            writeOpts += ExtendedOpenOption.DIRECT
        }
        val next = AtomicLong(0)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val threads = (0 until workers).map { w ->
            Thread.ofPlatform().name("copy-io-$w").start {
                // The buffer goes back to Windows as soon as the file is done; a direct ByteBuffer would
                // stay until some later garbage collection, piling up over many big files.
                try { java.lang.foreign.Arena.ofConfined().use { arena ->
                    val buf = arena.allocate(chunk, align).asByteBuffer()
                    FileChannel.open(src, readOpts).use { input ->
                        FileChannel.open(dst, writeOpts).use { output ->
                            while (!cancelled.get() && failure.get() == null) {
                                val i = next.getAndIncrement()
                                if (i >= chunks) break
                                val pos = i * chunk
                                val want = minOf(chunk, size - pos)
                                buf.clear()
                                buf.limit((if (direct) ((want + align - 1) / align) * align else want).toInt())
                                while (buf.hasRemaining()) {
                                    val r = input.read(buf, pos + buf.position())
                                    if (r < 0) break
                                    // A short unbuffered read means end of file (position no longer aligned).
                                    if (direct && r.toLong() % align != 0L) break
                                }
                                val got = buf.position().toLong().coerceAtMost(want)
                                buf.flip()
                                if (direct && buf.limit() % align.toInt() != 0) {
                                    buf.limit((((buf.limit() + align - 1) / align) * align).toInt())
                                }
                                while (buf.hasRemaining()) output.write(buf, pos + buf.position())
                                done.addAndGet(got)
                            }
                        }
                    }
                } } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                }
            }
        }
        threads.forEach { it.join() }
        failure.get()?.let { throw if (it is IOException) it else IOException(it) }
        if (rounded != size) RandomAccessFile(dst.toFile(), "rw").use { it.setLength(size) }
    }
}
