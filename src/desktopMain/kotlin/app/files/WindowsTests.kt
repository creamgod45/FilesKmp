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
