package app.files

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.io.File
import java.nio.file.Files
import androidx.compose.ui.graphics.toComposeImageBitmap

/**
 * --test-windows <dir>: copying past files that can't be read, moves that never lose anything, what a
 * clipboard or drag holds, the scripts that run as administrator (here without those rights), sharing names,
 * and the memory-saving structures. Works in a new folder inside <dir>; the clipboard and shares aren't touched.
 */
internal fun windowsTest(base: File): Boolean {
    var fail = 0; var pass = 0
    fun check(name: String, ok: Boolean, info: Any? = null) { if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name ${info ?: ""}") } }
    fun sh(vararg c: String) = ProcessBuilder(*c).redirectErrorStream(true).start().let { p -> p.inputStream.readBytes(); p.waitFor() }
    val root = File(base, "windows-test-" + System.nanoTime()).apply { mkdirs() }
    fun dir(n: String) = File(root, n).apply { mkdirs() }
    fun file(n: String, text: String = n) = File(root, n).apply { parentFile.mkdirs(); writeText(text) }
    val denied = ArrayList<File>()
    fun deny(f: File) { sh("icacls", f.path, "/deny", "*S-1-1-0:(R)"); denied += f }
    fun run(kind: OpKind, sources: List<File>, to: File): CopyJob = CopyEngine.submit(kind, sources.map { it.path }, to.path).also { j ->
        val end = System.currentTimeMillis() + 60_000
        while ((j.state == JobState.Queued || j.state == JobState.Running) && System.currentTimeMillis() < end) Thread.sleep(10)
    }
    try {
        // ---- a file without permission in the middle
        file("src/a.txt"); file("src/sub/c.txt"); file("src/z.txt"); deny(file("src/b.txt"))
        val c1 = run(OpKind.Copy, listOf(File(root, "src")), dir("out1"))
        check("copy goes on past a denied file", c1.state == JobState.Partial && listOf("a.txt", "z.txt", "sub/c.txt").all { File(root, "out1/src/$it").isFile }, "${c1.state} ${c1.error}")
        check("the denied file is reported", c1.failures.size == 1 && c1.failures[0].denied && c1.failures[0].src.endsWith("b.txt"), c1.failures.map { it.src + " " + it.reason })
        check("no half-written file is left", !File(root, "out1/src/b.txt").exists())
        file("mv/a.txt"); deny(file("mv/b.txt")); file("mv/sub/c.txt")
        val m1 = run(OpKind.Move, listOf(File(root, "mv")), dir("out2"))
        val everywhere = root.walkTopDown().filter { it.isFile }.map { it.path }.toList()
        check("a move never loses the denied file", everywhere.any { it.contains("mv\\") && it.endsWith("b.txt") }, "${m1.state} $everywhere")
        check("a move has the rest at the destination", File(root, "out2/mv/a.txt").isFile && File(root, "out2/mv/sub/c.txt").isFile, m1.state)

        // ---- same names from different folders, junctions
        file("n1/same.txt", "one"); file("n2/same.txt", "two")
        run(OpKind.Copy, listOf(File(root, "n1/same.txt"), File(root, "n2/same.txt")), dir("out3"))
        check("same-named sources are both kept", File(root, "out3").listFiles()!!.map { it.readText() }.toSet() == setOf("one", "two"), File(root, "out3").list()?.toList())
        file("target/keep.txt"); file("jl/x.txt")
        sh("cmd", "/c", "mklink", "/J", File(root, "jl/link").path, File(root, "target").path)
        run(OpKind.Move, listOf(File(root, "jl")), dir("out4"))
        // --- Same names: a drag replaces, Alt (and paste) gives a new name
        fun runR(kind: OpKind, sources: List<File>, to: File) = CopyEngine.submit(kind, sources.map { it.path }, to.path, replace = true).also { j ->
            val end = System.nanoTime() + 20_000_000_000; while ((j.state == JobState.Queued || j.state == JobState.Running) && System.nanoTime() < end) Thread.sleep(20) }
        fun noTmp(d: String) = File(root, d).walkTopDown().none { it.name.startsWith(".fk-") }
        val rs = file("rs/a.txt", "new"); val rd = file("rd/a.txt", "old text")
        val r1 = runR(OpKind.Copy, listOf(rs), dir("rd"))
        check("copy replaces a same-named file", rd.readText() == "new" && rs.exists() && File(root, "rd").list()!!.size == 1 && r1.replaced.get() == 1L, "${r1.state} ${File(root, "rd").list()?.toList()} ${r1.failures.map { it.reason }}")
        rd.writeText("old again"); val r2 = runR(OpKind.Move, listOf(rs), dir("rd"))
        check("move replaces a same-named file", rd.readText() == "new" && !rs.exists() && File(root, "rd").list()!!.size == 1, "${r2.state} ${r2.failures.map { it.reason }}")
        file("ms/f/x.txt", "x2"); file("ms/f/sub/n.txt", "n"); file("md/f/x.txt", "x1"); file("md/f/keep.txt", "k")
        val r3 = runR(OpKind.Move, listOf(File(root, "ms/f")), dir("md"))
        check("folders are merged, others kept", File(root, "md/f/x.txt").readText() == "x2" && File(root, "md/f/keep.txt").readText() == "k" && File(root, "md/f/sub/n.txt").isFile && !File(root, "ms/f").exists() && noTmp("md"), "${r3.state} ${r3.failures.map { it.reason }}")
        val same = file("sd/s.txt", "s"); runR(OpKind.Copy, listOf(same), dir("sd"))
        check("a copy into its own folder gets a new name", File(root, "sd").list()!!.size == 2 && same.readText() == "s", File(root, "sd").list()?.toList())
        val t1 = file("tw1/t.txt", "one"); val t2 = file("tw2/t.txt", "two"); file("td/t.txt", "zero"); runR(OpKind.Copy, listOf(t1, t2), dir("td"))
        check("two dragged files with one name are both kept", File(root, "td").listFiles()!!.map { it.readText() }.toSet() == setOf("one", "two"), File(root, "td").list()?.toList())
        val fo = file("fo/z", "file"); file("fd/z/in.txt", "in"); val r4 = runR(OpKind.Move, listOf(fo), dir("fd"))
        check("a file never replaces a folder", r4.state == JobState.Partial && fo.exists() && File(root, "fd/z/in.txt").isFile && noTmp("fd"), r4.state)
        file("ne/p/p/in.txt", "deep"); file("ne/p/own.txt", "own"); runR(OpKind.Move, listOf(File(root, "ne/p/p")), dir("ne"))
        check("a folder never replaces the one it is in", File(root, "ne/p/own.txt").isFile && File(root, "ne").walkTopDown().any { it.name == "in.txt" }, File(root, "ne").walkTopDown().map { it.name }.toList())
        val lk = file("ls/l.txt", "new"); val ld = file("ld/l.txt", "locked")
        val hold = java.nio.channels.FileChannel.open(ld.toPath(), setOf(java.nio.file.StandardOpenOption.READ, com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE, com.sun.nio.file.ExtendedOpenOption.NOSHARE_WRITE))
        val r5 = hold.use { runR(OpKind.Move, listOf(lk), dir("ld")) }
        check("a file in use stays, and so does the new one", r5.state == JobState.Partial && ld.readText() == "locked" && lk.readText() == "new" && noTmp("ld"), "${r5.state} ${File(root, "ld").list()?.toList()}")
        ld.setReadOnly(); val r6 = runR(OpKind.Move, listOf(lk), dir("ld"))
        check("a read-only file is replaced", ld.readText() == "new" && !lk.exists(), "${r6.state} ${r6.failures.map { it.reason }}")
        rd.writeText("keep me"); val al = file("rs/a.txt", "alt"); run(OpKind.Copy, listOf(al), dir("rd"))
        check("the update page covers this version", releases.any { it.version == AppInfo.version }, "${AppInfo.version}: ${releases.map { it.version }}")
        // --- Ctrl+Z
        fun undo(j: CopyJob) = Undo.run(j.undoSteps())
        fun tree(d: String) = File(root, d).walkTopDown().filter { it != File(root, d) }.map { it.relativeTo(File(root, d)).path + if (it.isFile) "=" + it.readText() else "" }.sorted().toList()
        file("u1/a.txt", "new"); file("u2/a.txt", "old"); val b1 = tree("u1"); val b2 = tree("u2")
        val u1 = undo(runR(OpKind.Move, listOf(File(root, "u1/a.txt")), dir("u2")))
        check("undo a replacing move: both files are back", tree("u1") == b1 && tree("u2") == b2 && u1.failed.isEmpty(), "${tree("u1")} ${tree("u2")} ${u1.failed}")
        val u2 = undo(runR(OpKind.Copy, listOf(File(root, "u1/a.txt")), dir("u2")))
        check("undo a replacing copy", tree("u1") == b1 && tree("u2") == b2 && u2.failed.isEmpty(), "${tree("u2")} ${u2.failed}")
        file("v1/f/x.txt", "x2"); file("v1/f/s/n.txt", "n"); file("v2/f/x.txt", "x1"); file("v2/f/k.txt", "k"); val c1b = tree("v1"); val c2b = tree("v2")
        for (k in OpKind.entries) { val u = undo(runR(k, listOf(File(root, "v1/f")), dir("v2")))
            check("undo a folder merge ($k)", tree("v1") == c1b && tree("v2") == c2b && u.failed.isEmpty(), "${tree("v1")} ${tree("v2")} ${u.failed}") }
        for (k in OpKind.entries) { val j = run(k, listOf(File(root, "v1/f")), dir("v3")); val n = j.undoSteps().size; val u = undo(j)
            check("undo a whole folder in one step ($k)", n == 1 && tree("v1") == c1b && tree("v3").isEmpty() && u.failed.isEmpty(), "$n ${tree("v3")} ${u.failed}") }
        val jt = run(OpKind.Move, listOf(File(root, "u1/a.txt")), dir("u3")); file("u1/a.txt", "newer"); val ut = undo(jt)
        check("undo never replaces something newer", ut.failed.size == 1 && File(root, "u1/a.txt").readText() == "newer" && File(root, "u3/a.txt").readText() == "new", "${ut.failed}")
        // The same name in the bin twice within moments: the right one comes back.
        val tw = file("w3/t.txt", "first"); Fs.recycle(listOf(tw.path)); Thread.sleep(150)
        file("w3/t.txt", "second"); val t2s = UndoStep.Recycled(tw.path, System.currentTimeMillis(), tw.lastModified()); Fs.recycle(listOf(tw.path)); Undo.run(listOf(t2s))
        check("undo picks the right one of two", tw.readText() == "second")
        val at = System.currentTimeMillis(); val dl = file("w/d.txt", "deleted"); Fs.recycle(listOf(dl.path)); file("w2/z.txt")
        val ud = Undo.run(listOf(UndoStep.Recycled(dl.path, at), UndoStep.Moved(File(root, "w/z.txt").path, File(root, "w2/z.txt").path)))
        check("undo a delete", dl.readText() == "deleted" && File(root, "w/z.txt").isFile && ud.failed.isEmpty(), ud.failed)
        val h = UndoHistory(); repeat(60) { h.push(UndoEntry("$it", listOf(UndoStep.MadeDir("x")))) }; var hn = 0; while (h.pop() != null) hn++
        check("undo history is bounded", hn == 50 && h.next == null, hn)
        check("without replacing, the copy gets a new name", rd.readText() == "keep me" && File(root, "rd").list()!!.size == 2, File(root, "rd").list()?.toList())
        check("a move doesn't empty a junction's target", File(root, "target/keep.txt").isFile)
        val zipBad = FsExtra.compress(listOf(File(root, "src").path), File(root, "t.zip"))
        val names = java.util.zip.ZipFile(File(root, "t.zip")).use { z -> z.entries().asSequence().map { it.name }.toList() }
        check("zipping skips what can't be read", zipBad.size == 1 && "src/z.txt" in names && "src/b.txt" !in names, "$zipBad $names")

        // ---- big file through the buffered engine
        val big = File(root, "big.bin").apply { outputStream().use { o -> val b = ByteArray(1 shl 20); java.util.Random(7).let { r -> repeat(70) { r.nextBytes(b); o.write(b) } }; o.write(5) } }
        run(OpKind.Copy, listOf(big), dir("out5"))
        check("a large file is identical", Files.mismatch(big.toPath(), File(root, "out5/big.bin").toPath()) == -1L)

        // ---- clipboard and drag contents
        val f1 = File(root, "src/a.txt"); val f2 = File(root, "src/z.txt")
        val cut = Transfers.read(Transfers.FilesOut(listOf(f1.path, f2.path), true), dragged = false) as? Incoming.FileList
        check("cut files are read as cut", cut != null && cut.cut && cut.paths == listOf(f1.path, f2.path), cut?.paths)
        check("copied files are read as copied", (Transfers.read(Transfers.FilesOut(listOf(f1.path), false), false) as? Incoming.FileList)?.cut == false)
        check("text is read as text", (Transfers.read(StringSelection("hello\nworld"), false) as? Incoming.Text)?.text == "hello\nworld")
        check("a dragged link is a link", (Transfers.read(StringSelection("https://example.com/a"), true) as? Incoming.Link)?.url == "https://example.com/a")
        check("a pasted link stays text", Transfers.read(StringSelection("https://example.com/a"), false) is Incoming.Text)
        val pic = object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
            override fun isDataFlavorSupported(f: DataFlavor) = f == DataFlavor.imageFlavor
            override fun getTransferData(f: DataFlavor): Any = java.awt.image.BufferedImage(7, 5, 2)
        }
        check("a picture is read", (Transfers.read(pic, true) as? Incoming.Picture)?.image?.width == 7)
        val tmp = File.createTempFile("fileskmp-test", ".txt").apply { writeText("attachment") }
        val kept = Transfers.read(Transfers.FilesOut(listOf(tmp.path), false), true) as Incoming.FileList
        tmp.delete()
        check("a temporary attachment outlives its program", File(kept.paths[0]).readText() == "attachment")
        kept.cleanup?.invoke(); check("and is cleaned up", !File(kept.paths[0]).exists())

        // ---- text formats and names
        for ((t, want) in listOf("# Title\n\n- a\n- b" to TextFormat.Markdown, "{\"a\": 1}" to TextFormat.Json, "<!DOCTYPE html><p>x" to TextFormat.Html, "a,b\n1,2" to TextFormat.Csv,
            "<?xml version=\"1.0\"?><a/>" to TextFormat.Xml, "just a line" to TextFormat.Text, "{not json}" to TextFormat.Text)) check("guess ${want.name}: ${t.take(12).replace('\n', ' ')}", TextFormat.guess(t) == want, TextFormat.guess(t))
        check("text saved as HTML is escaped", "&lt;script&gt;" in TextFormat.Html.content(Incoming.Text("<script>x")))
        check("names Windows refuses are fixed", safeName("a/b:c?.") == "a b c" && safeName("CON") == "_CON" && safeName("..") == "", listOf(safeName("a/b:c?."), safeName("CON"), safeName("..")))

        // ---- administrator scripts, run here with ordinary rights on test files
        val q = file("adm/it's & \$(x) ‘q’/f.txt", "data").parentFile
        fun ps(script: String, sha: String? = null): Int {
            val (f, h) = Elevated.prepare(script)
            val enc = java.util.Base64.getEncoder().encodeToString(Elevated.loader(f, sha ?: h).toByteArray(Charsets.UTF_16LE))
            return try { sh("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", enc) } finally { f.delete() }
        }
        val dst = File(dir("adm-out"), q.name)
        check("copy script: odd names, exit 0", ps(Elevated.copyScript(listOf(q.path to dst.path), false)) == 0 && File(dst, "f.txt").readText() == "data")
        val es = file("es/e.txt", "AAAA"); val ed = file("ed/e.txt", "BBBB")
        check("copy script replaces only when asked", ps(Elevated.copyScript(listOf(es.path to ed.path), true, true)) == 0 && ed.readText() == "AAAA" && !es.exists() && File(root, "ed").list()!!.size == 1, ed.readText())
        check("a changed script is refused", ps("exit 0", "00") == 3)
        check("delete script", ps(Elevated.deleteScript(listOf(dst.path))) == 0 && !dst.exists() && q.exists())
        check("copy script reports what failed", ps(Elevated.copyScript(listOf(File(root, "none").path to File(root, "none2").path), false)) == 2)

        // ---- sharing
        check("share names", Sharing.validName("Photos 2026") && listOf("", "a\\b", "x$", "IPC", "a\"b", "a\nb").none { Sharing.validName(it) })
        val script = Sharing.createScript("O'Hara", "C:\\a'b", listOf("S-1-5-21-1-2-3-1001"), false, emptyList())
        check("shares are encrypted and read-only by default", "-EncryptData \$true" in script && "-ReadAccess" in script && "'O''Hara'" in script)
        check("Everyone by name is refused", runCatching { Sharing.createScript("x", "C:\\x", listOf("Everyone"), true, emptyList()) }.isFailure)

        // ---- lists, caches, index
        val listed = Fs.list(File(root, "src").path)
        check("listed paths", listed.map { it.path }.toSet() == File(root, "src").listFiles()!!.map { it.path }.toSet(), listed.map { it.path })
        check("drive root paths", Fs.list("C:\\").all { it.path.startsWith("C:\\") && !it.path.startsWith("C:\\\\") })
        check("folders sort first", Fs.sort(listed, SortBy.Name, true).map { it.name } == listOf("sub", "a.txt", "b.txt", "z.txt") && Fs.sort(listed, SortBy.Type, false).first().isDir)
        fun blank() = with(java.awt.image.BufferedImage(64, 64, 2)) { this.toComposeImageBitmap() }
        val cache = BitmapCache<Int>(10 * 64 * 64 * 4L)
        repeat(30) { cache[it] = blank() }
        cache[29] = blank()
        check("picture cache keeps to its size", cache.count() == 10 && cache.bytes == 10 * 64 * 64 * 4L && cache[29] != null && cache[5] == null, "${cache.count()} ${cache.bytes}")
        val idx = IndexRoot(root.path).apply { build(4, { false }) {} }
        fun find(t: String, i: IndexRoot = idx, under: String? = null) = i.search(SearchQuery.parse(t, false, false)!!, false, under, 1000) { false }.map { it.path }.toSet()
        check("index finds, any case", find("KEEP.txt").contains(File(root, "target/keep.txt").path), find("KEEP.txt"))
        check("index within a folder", find("same", under = File(root, "n1").path.uppercase()) == setOf(File(root, "n1/same.txt").path), find("same", under = File(root, "n1").path))
        val added = file("n1/ÄÖ新檔.txt"); idx.added(added.path)
        check("index: added, non-English names", find("äö新").contains(added.path))
        val saved = File(root, "i.bin"); idx.save(saved); val back = IndexRoot.load(saved)!!
        check("index: saved and loaded", find("a", back) == find("a") && find("a").isNotEmpty())
        back.removed(File(root, "n1").path)
        check("index: a removed folder takes its files", find("same", back).none { "\\n1\\" in it } && find("same", back).any { "\\n2\\" in it }, find("same", back))
    } finally {
        denied.forEach { sh("icacls", it.path, "/reset") }
        root.walkBottomUp().filter { it.name == "b.txt" }.forEach { sh("icacls", it.path, "/reset") }
        File(root, "jl/link").delete(); File(root, "out4/jl/link").delete()
        root.deleteRecursively()
    }
    println("$pass passed, $fail failed")
    return fail == 0
}
