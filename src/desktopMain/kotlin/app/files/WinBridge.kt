package app.files

import java.awt.Image
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.TimeUnit

/** The few Windows calls the clipboard, dragging and opening files need. */
object Win32 {
    private val I = ValueLayout.JAVA_INT
    private val A = ValueLayout.ADDRESS
    private val J = ValueLayout.JAVA_LONG
    private fun fn(lib: String, name: String, d: FunctionDescriptor): MethodHandle? = runCatching {
        Linker.nativeLinker().downcallHandle(SymbolLookup.libraryLookup(lib, Arena.global()).find(name).orElseThrow(), d)
    }.getOrNull()

    private val getAsyncKeyState by lazy { fn("user32", "GetAsyncKeyState", FunctionDescriptor.of(ValueLayout.JAVA_SHORT, I)) }
    private val clipboardSequence by lazy { fn("user32", "GetClipboardSequenceNumber", FunctionDescriptor.of(I)) }
    private val openClipboard by lazy { fn("user32", "OpenClipboard", FunctionDescriptor.of(I, A)) }
    private val emptyClipboard by lazy { fn("user32", "EmptyClipboard", FunctionDescriptor.of(I)) }
    private val closeClipboard by lazy { fn("user32", "CloseClipboard", FunctionDescriptor.of(I)) }
    private val shellExecute by lazy { fn("shell32", "ShellExecuteW", FunctionDescriptor.of(J, A, A, A, A, A, I)) }

    /** Is a key held right now, even while another program has the focus (a drag from Explorer)? */
    fun keyDown(vk: Int): Boolean = runCatching { ((getAsyncKeyState!!.invokeWithArguments(vk) as Short).toInt() and 0x8000) != 0 }.getOrDefault(false)
    const val VK_SHIFT = 0x10
    const val VK_CONTROL = 0x11
    const val VK_MENU = 0x12 // Alt

    /** Changes whenever anything is put on the clipboard; reading it doesn't open the clipboard. */
    fun clipboardSequence(): Int = runCatching { clipboardSequence!!.invokeWithArguments() as Int }.getOrDefault(0)

    /** Takes everything off the clipboard (after a cut was pasted, as Explorer does). */
    fun clearClipboard(): Boolean = runCatching {
        for (i in 0 until 5) {
            if (openClipboard!!.invokeWithArguments(MemorySegment.NULL) as Int != 0) {
                try { return emptyClipboard!!.invokeWithArguments() as Int != 0 } finally { closeClipboard!!.invokeWithArguments() }
            }
            Thread.sleep(30)
        }
        false
    }.getOrDefault(false)

    /**
     * Opens [file] with its program through ShellExecute: the path is passed as data, so names with & or %
     * can't turn into commands (they could with "cmd /c start"). Above 32 = started.
     */
    fun shellOpen(file: String, verb: String? = null, params: String? = null): Long = runCatching {
        Arena.ofConfined().use { a ->
            fun w(t: String?) = if (t == null) MemorySegment.NULL else a.allocateFrom(t, Charsets.UTF_16LE)
            shellExecute!!.invokeWithArguments(MemorySegment.NULL, w(verb), w(file), w(params), w(File(file).parent), 1) as Long
        }
    }.getOrDefault(0L)
}

// ---------------------------------------------------------------------- what can be pasted or dropped

/** Something from the clipboard or a drag that can become files here. */
sealed interface Incoming {
    /** [cleanup] removes temporary copies once they have been copied to their place. */
    class FileList(val paths: List<String>, val cut: Boolean = false, val cleanup: (() -> Unit)? = null) : Incoming
    class Picture(val image: BufferedImage) : Incoming
    /** [html]: the same content as a web page, when the source program offers it. */
    class Text(val text: String, val html: String? = null) : Incoming
    class Link(val url: String) : Incoming
}

enum class ClipKind { None, Files, Picture, Text }

object Transfers {
    /** "Preferred DropEffect": how Explorer and other programs tell a cut (2) from a copy (1 or 5). */
    private val dropEffect = DataFlavor("application/x-fileskmp-dropeffect;class=java.io.InputStream", "Preferred DropEffect")
    private val urlFlavor = DataFlavor("application/x-java-url;class=java.net.URL", "URL")
    private val htmlFlavor: DataFlavor = DataFlavor.fragmentHtmlFlavor

    init {
        (SystemFlavorMap.getDefaultFlavorMap() as? SystemFlavorMap)?.let { m ->
            m.addUnencodedNativeForFlavor(dropEffect, "Preferred DropEffect")
            m.addFlavorForUnencodedNative("Preferred DropEffect", dropEffect)
        }
    }

    /**
     * Files for other programs: a plain file list, plus whether they were cut. A drag passes null for [cut]: that
     * mark belongs to the clipboard, and with it Explorer sometimes copies where it would normally move.
     */
    class FilesOut(paths: List<String>, private val cut: Boolean?) : Transferable {
        private val files = paths.map { File(it) }
        override fun getTransferDataFlavors() = if (cut == null) arrayOf(DataFlavor.javaFileListFlavor) else arrayOf(DataFlavor.javaFileListFlavor, dropEffect)
        override fun isDataFlavorSupported(f: DataFlavor) = f in transferDataFlavors
        override fun getTransferData(f: DataFlavor): Any = when (f) {
            DataFlavor.javaFileListFlavor -> files
            dropEffect -> ByteArrayInputStream(byteArrayOf(if (cut == true) 2 else 5, 0, 0, 0))
            else -> throw java.awt.datatransfer.UnsupportedFlavorException(f)
        }
    }

    fun kindOf(t: Transferable): ClipKind = when {
        t.isDataFlavorSupported(DataFlavor.javaFileListFlavor) -> ClipKind.Files
        t.isDataFlavorSupported(DataFlavor.stringFlavor) -> ClipKind.Text
        t.isDataFlavorSupported(DataFlavor.imageFlavor) -> ClipKind.Picture
        else -> ClipKind.None
    }

    /** Anything here [read] can use? Looks at the formats only (called while a drag is still moving). */
    fun accepts(t: Transferable) = kindOf(t) != ClipKind.None || t.isDataFlavorSupported(urlFlavor)

    /**
     * The best form of what [t] holds: files first (real ones, and those a program makes on the fly: mail
     * attachments, browser pictures, items inside an archive), then a link, text, and a picture.
     */
    fun read(t: Transferable, dragged: Boolean): Incoming? {
        if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            val files = runCatching { (t.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>() }
                .onFailure { ErrorLog.record(it, "transfer: reading files") }.getOrNull().orEmpty().map { it.absoluteFile }.filter { it.exists() }
            if (files.isNotEmpty()) {
                val cut = runCatching { (t.getTransferData(dropEffect) as InputStream).use { it.read() } and 2 != 0 }.getOrDefault(false)
                // Temporary files may be deleted by their program as soon as the drop returns: keep our own copy.
                return if (dragged && files.any { Staging.isTemporary(it) }) Staging.keep(files) else Incoming.FileList(files.map { it.path }, cut)
            }
        }
        val text = if (t.isDataFlavorSupported(DataFlavor.stringFlavor)) runCatching { t.getTransferData(DataFlavor.stringFlavor) as String }.getOrNull() else null
        if (dragged) runCatching { (t.getTransferData(urlFlavor) as java.net.URL).toString() }.getOrNull()?.let { return Incoming.Link(it) }
        if (dragged && text != null && isLink(text)) return Incoming.Link(text.trim())
        if (!text.isNullOrBlank()) {
            val html = if (t.isDataFlavorSupported(htmlFlavor)) runCatching {
                when (val h = t.getTransferData(htmlFlavor)) { is String -> h; is java.io.Reader -> h.use { it.readText() }; else -> null }
            }.getOrNull()?.takeIf { it.isNotBlank() } else null
            return Incoming.Text(text, html)
        }
        if (t.isDataFlavorSupported(DataFlavor.imageFlavor)) runCatching { Incoming.Picture(toBuffered(t.getTransferData(DataFlavor.imageFlavor) as Image)) }.getOrNull()?.let { return it }
        return null
    }

    fun isLink(text: String): Boolean = text.trim().let { u -> u.length < 4096 && u.none { it.isWhitespace() } && Regex("^https?://[^\\s]+$", RegexOption.IGNORE_CASE).matches(u) }

    private fun toBuffered(img: Image): BufferedImage {
        if (img is BufferedImage) return img
        val b = BufferedImage(img.getWidth(null).coerceAtLeast(1), img.getHeight(null).coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
        b.createGraphics().apply { drawImage(img, 0, 0, null); dispose() }
        return b
    }
}

/** Our own short-lived copies of dropped temporary files, under the cache folder. */
object Staging {
    private val root get() = File(AppDirs.cache, "drops")
    private val temp: Path? by lazy { runCatching { Path.of(System.getProperty("java.io.tmpdir")).toRealPath() }.getOrNull() }

    fun isTemporary(f: File): Boolean = temp?.let { t -> runCatching { f.toPath().toRealPath().startsWith(t) }.getOrDefault(false) } ?: false

    /** Hard links where possible (instant, and they outlive the original's deletion), real copies otherwise. */
    fun keep(files: List<File>): Incoming.FileList {
        val dir = File(root, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        val out = files.mapIndexed { i, f ->
            if (!isTemporary(f)) f.path
            else File(File(dir, "$i").apply { mkdirs() }, f.name).also { mirror(f.toPath(), it.toPath()) }.path
        }
        return Incoming.FileList(out, cleanup = { dir.deleteRecursively() })
    }

    private fun mirror(src: Path, dst: Path) {
        Files.walkFileTree(src, object : SimpleFileVisitor<Path>() {
            private fun at(p: Path): Path = if (p == src) dst else dst.resolve(src.relativize(p).toString())
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult { Files.createDirectories(at(dir)); return FileVisitResult.CONTINUE }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                // A link itself is never followed out of the dropped folder.
                if (attrs.isSymbolicLink || attrs.isOther) return FileVisitResult.CONTINUE
                try { Files.createLink(at(file), file) } catch (_: Exception) { runCatching { Files.copy(file, at(file), StandardCopyOption.COPY_ATTRIBUTES) } }
                return FileVisitResult.CONTINUE
            }
            override fun visitFileFailed(file: Path, exc: java.io.IOException) = FileVisitResult.CONTINUE
        })
    }

    /** Leftovers of a run that ended early (a day old, so another window's drop isn't touched). */
    fun sweep() {
        val old = System.currentTimeMillis() - 24 * 3600_000L
        root.listFiles()?.filter { it.lastModified() < old }?.forEach { it.deleteRecursively() }
    }
}

/** Windows' clipboard, shared with Explorer and every other program. Off in tests (they must not touch it). */
object WinClipboard {
    @Volatile var active = false
    private val clip get() = java.awt.Toolkit.getDefaultToolkit().systemClipboard

    /** Another program may have the clipboard open for a moment: a few tries. */
    private fun <T> patiently(block: () -> T): T? {
        repeat(6) { i -> try { return block() } catch (_: IllegalStateException) { Thread.sleep(25L * (i + 1)) } catch (e: Exception) { ErrorLog.record(e, "clipboard"); return null } }
        return null
    }

    fun setFiles(paths: List<String>, cut: Boolean): Boolean = patiently { clip.setContents(Transfers.FilesOut(paths, cut), null); true } ?: false
    fun kind(): ClipKind = patiently { clip.getContents(null)?.let { Transfers.kindOf(it) } } ?: ClipKind.None
    fun read(): Incoming? = patiently { clip.getContents(null) }?.let { Transfers.read(it, dragged = false) }
}

// ---------------------------------------------------------------------- administrator rights, on request

/**
 * Runs one PowerShell script as administrator; Windows asks the person first (UAC), and nothing here gets
 * around that. The script waits in a temporary file, and the elevated side runs it only if its SHA-256
 * matches the one on the command line, so nothing can be swapped in while the question is open.
 */
object Elevated {
    enum class Outcome { Done, Failed, Declined }

    fun quote(s: String) = "'" + s.replace("'", "''").replace("\u2018", "\u2018\u2018").replace("\u2019", "\u2019\u2019").replace("\u201A", "\u201A\u201A").replace("\u201B", "\u201B\u201B") + "'"
    private fun encode(s: String) = java.util.Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_16LE))

    /** The command the elevated PowerShell gets: check the file, then run exactly the bytes that were checked. */
    internal fun loader(script: File, sha256: String) =
        "\$ErrorActionPreference='Stop';\$b=[IO.File]::ReadAllBytes(${quote(script.path)});" +
            "\$h=[BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash(\$b)).Replace('-','');" +
            "if(\$h -ne '$sha256'){exit 3};& ([scriptblock]::Create([Text.Encoding]::UTF8.GetString(\$b)))"

    internal fun prepare(script: String): Pair<File, String> {
        val f = File.createTempFile("fileskmp-admin-", ".txt")
        val bytes = script.toByteArray(Charsets.UTF_8)
        f.writeBytes(bytes)
        return f to java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }
    }

    fun run(script: String, timeoutMin: Long = 60): Outcome {
        val (f, sha) = prepare(script)
        try {
            val ps = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32\\WindowsPowerShell\\v1.0\\powershell.exe").path
            val outer = "try{\$p=Start-Process -FilePath ${quote(ps)} -Verb RunAs -WindowStyle Hidden -Wait -PassThru " +
                "-ArgumentList '-NoProfile','-NonInteractive','-ExecutionPolicy','Bypass','-EncodedCommand','${encode(loader(f, sha))}';exit \$p.ExitCode}catch{exit 1223}"
            val p = ProcessBuilder(ps, "-NoProfile", "-NonInteractive", "-EncodedCommand", encode(outer))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            p.outputStream.close()
            if (!p.waitFor(timeoutMin, TimeUnit.MINUTES)) { p.destroyForcibly(); return Outcome.Failed }
            return when (p.exitValue()) { 0 -> Outcome.Done; 1223 -> Outcome.Declined; else -> Outcome.Failed }
        } catch (e: Exception) { ErrorLog.record(e, "elevated"); return Outcome.Failed } finally { f.delete() }
    }

    /** Long paths, the form .NET Framework accepts. */
    private fun long(p: String) = when { p.startsWith("\\\\?\\") -> p; p.startsWith("\\\\") -> "\\\\?\\UNC\\" + p.drop(2); else -> "\\\\?\\$p" }

    private const val DELETE = """
function Remove-One(§p){ try { §a=[IO.File]::GetAttributes(§p) } catch { return }
  if(§a -band 16){ if(-not (§a -band 1024)){ foreach(§c in [IO.Directory]::GetFileSystemEntries(§p)){ Remove-One §c } }; try{ [IO.Directory]::Delete(§p,§false) }catch{ §script:bad++ } }
  else { try{ if(§a -band 1){ [IO.File]::SetAttributes(§p,[IO.FileAttributes]::Normal) }; [IO.File]::Delete(§p) }catch{ §script:bad++ } } }
"""

    /** Copies (and for a move, then deletes) each pair; links are skipped. An existing file is only replaced with [replace], once its successor is complete beside it. */
    fun copyScript(items: List<Pair<String, String>>, move: Boolean, replace: Boolean = false): String = buildString {
        append("\$ErrorActionPreference='Continue';\$script:bad=0\n")
        append("""
function Copy-One(§s,§d){ §ok=§true
  try { §a=[IO.File]::GetAttributes(§s)
    if(§a -band 16){ if(§a -band 1024){ return §false }
      [void][IO.Directory]::CreateDirectory(§d)
      foreach(§c in [IO.Directory]::GetFileSystemEntries(§s)){ if(-not (Copy-One §c ([IO.Path]::Combine(§d,[IO.Path]::GetFileName(§c))))){ §ok=§false } }
      if(§ok -and §move){ [IO.Directory]::Delete(§s,§false) }
    } else {
      if([IO.File]::Exists(§d) -and §replace){ §t=§d+'.fk-new.tmp'; [IO.File]::Copy(§s,§t,§true)
        try{ if([IO.File]::GetAttributes(§d) -band 1){ [IO.File]::SetAttributes(§d,[IO.FileAttributes]::Normal) }; [IO.File]::Delete(§d); [IO.File]::Move(§t,§d) }catch{ if([IO.File]::Exists(§d)){ [IO.File]::Delete(§t) }; throw } }
      elseif([IO.File]::Exists(§d)){ if((New-Object IO.FileInfo §d).Length -ne (New-Object IO.FileInfo §s).Length){ §script:bad++; return §false } }
      else { [IO.File]::Copy(§s,§d,§false) }
      if(§move){ if(§a -band 1){ [IO.File]::SetAttributes(§s,[IO.FileAttributes]::Normal) }; [IO.File]::Delete(§s) }
    } } catch { §script:bad++; §ok=§false }
  return §ok }
""".replace('§', '$'))
        append("\$move=\$${if (move) "true" else "false"};\$replace=\$${if (replace) "true" else "false"}\n")
        items.forEach { (s, d) -> append("[void](Copy-One ${quote(long(s))} ${quote(long(d))})\n") }
        append("if(\$script:bad){exit 2}\n")
    }

    fun deleteScript(paths: List<String>): String =
        "\$ErrorActionPreference='Continue';\$script:bad=0\n" + DELETE.replace('§', '$') + paths.joinToString("") { "Remove-One ${quote(long(it))}\n" } + "if(\$script:bad){exit 2}\n"
}
