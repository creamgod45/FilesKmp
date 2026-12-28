package app.files

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * `--test-samples <empty folder>`: runs the ready-made shortcuts for real on files made here. The desktop and
 * documents tokens are pointed into the folder and the clipboard steps are taken out, so nothing of the person's is touched.
 */
internal fun flowSampleTests(root: File): Int {
    Prefs.readOnly = true
    root.mkdirs(); require(root.listFiles().isNullOrEmpty()) { "The folder must be empty: $root" }
    var bad = 0
    fun check(name: String, ok: Boolean, detail: Any? = "") { println((if (ok) "PASS " else "FAIL ") + name + if (ok) "" else "   ($detail)"); if (!ok) bad++ }
    val s = AppState(CoroutineScope(SupervisorJob()))
    val desk = File(root, "desk").apply { mkdirs() }; val docs = File(root, "docs").apply { mkdirs() }
    val log = ArrayList<String>()

    /** Runs a sample in [dir] on [selection]; every question is answered with yes or [answer]. */
    fun run(id: String, dir: File, selection: List<File>, answer: String = "yes", params: Map<String, String> = emptyMap(), change: (List<FlowStep>) -> List<FlowStep> = { it }): List<String> = runBlocking {
        s.navigate(dir.path); s.tab.selection = selection.map { it.path }.toSet(); log.clear()
        val f = FlowStore.samples().first { it.id == "builtin:$id" }
        val json = f.toJson().replace("{desktop}", desk.path.replace("\\", "\\\\")).replace("{documents}", docs.path.replace("\\", "\\\\"))
        val own = Flow.fromJson("test-$id", json)
        val steps = change(own.steps).filter { it.action !in setOf("clipboard.set", "notify", "app.navigate") }
        val all = own.params.associate { p -> p.id to p.default } + params
        val r = FlowRun(s, own.copy(steps = steps), selection.map { it.path }, all, false, { q -> if (q.kind == "input") answer else "yes" }, { log += it })
        runCatching { r.runSteps(steps) }.onFailure { log += "STOPPED ${it.message}" }
        r.items
    }
    fun dir(name: String, vararg files: String) = File(root, name).apply { mkdirs(); files.forEach { File(this, it).apply { parentFile.mkdirs(); writeText("content of $it") } } }
    fun names(d: File) = d.walkTopDown().filter { it.isFile }.map { it.relativeTo(d).path.replace('\\', '/') }.sorted().toList()

    FlowStore.samples().forEach { f ->
        val note = AiTools.check(f.toJson()).filter { !it.startsWith("Note") }
        check("valid: ${f.id}", note.isEmpty(), note)
        check("same after saving: ${f.id}", Flow.fromJson(f.id, f.toJson()).toJson() == f.toJson())
    }

    val o = dir("organize", "a.jpg", "b.PDF", "c.mp3", "d.zip", "e.exe", "f.xyz", "g.mp4", "sub/inner.jpg")
    run("organize", o, emptyList())
    val (pic, vid, mus, doc, arc, ins) = if (S.zh) listOf("圖片", "影片", "音樂", "文件", "壓縮檔", "安裝程式") else listOf("Pictures", "Videos", "Music", "Documents", "Archives", "Installers")
    check("organize by type", names(o) == listOf("$pic/a.jpg", "$doc/b.PDF", "$mus/c.mp3", "$arc/d.zip", "$ins/e.exe", "f.xyz", "$vid/g.mp4", "sub/inner.jpg").sorted(), names(o))

    val du = dir("dupes"); val big = ByteArray(150_000) { (it * 7).toByte() }
    listOf("one.bin", "two.bin", "sub/three.bin").forEach { File(du, it).apply { parentFile.mkdirs(); writeBytes(big) } }
    File(du, "other.bin").writeBytes(ByteArray(150_000) { (it * 3).toByte() })
    run("duplicates", du, emptyList()).let { r -> check("duplicates: two extra copies of one file", r.size == 2 && r.all { File(it).isFile && !it.endsWith("other.bin") }, r) }
    check("duplicates deletes nothing", names(du).size == 4)
    run("duplicates", dir("nodupes").also { File(it, "x.bin").writeBytes(big) }, emptyList()); check("duplicates: none found", log.last().startsWith("STOPPED"), log.last())

    val n = dir("number", "b.txt", "a.txt", "c.md")
    run("number", n, n.listFiles()!!.toList(), "trip"); check("rename and number", names(n) == listOf("trip_001.txt", "trip_002.txt", "trip_003.md") && File(n, "trip_001.txt").readText() == "content of a.txt", names(n))

    val dp = dir("prefix", "report.docx", "2020-01-01_old.txt")
    dp.listFiles()!!.forEach { it.setLastModified(java.time.LocalDateTime.of(2026, 1, 31, 12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) }
    run("date-prefix", dp, dp.listFiles()!!.toList()); check("date in front", names(dp) == listOf("2020-01-01_old.txt", "2026-01-31_report.docx"), names(dp))

    val b = dir("backup", "a.txt", "folder/b.txt")
    run("backup", b, b.listFiles()!!.toList(), params = mapOf("dest" to File(root, "backups").path))
    check("backup copies files and folders", names(File(root, "backups")).map { it.substringAfter('/') } == listOf("a.txt", "folder/b.txt") && names(b).size == 2, names(File(root, "backups")))

    val clip = { text: String -> { st: List<FlowStep> -> st.map { if (it.action == "clipboard.get") FlowStep("text.set", mapOf("text" to text)) else it } } }
    run("clip-note", root, emptyList(), change = clip("first idea")); run("clip-note", root, emptyList(), change = clip("second idea"))
    val note = docs.walkTopDown().firstOrNull { it.extension == "md" }?.readText().orEmpty()
    check("clipboard note keeps adding", "first idea" in note && "second idea" in note, note)

    val ph = dir("photos")
    repeat(2) { i -> javax.imageio.ImageIO.write(java.awt.image.BufferedImage(2400, 1200, 1).apply { createGraphics().apply { color = java.awt.Color(40 + 60 * i, 120, 200); fillRect(0, 0, 2400, 1200); dispose() } }, "jpg", File(ph, "p$i.jpg")) }
    run("mail-photos", ph, ph.listFiles()!!.toList()).let { r ->
        val zip = r.singleOrNull()?.let(::File)
        val sizes = zip?.takeIf { it.isFile }?.let { z -> java.util.zip.ZipFile(z).use { f -> f.entries().toList().map { e -> javax.imageio.ImageIO.read(f.getInputStream(e)).width } } }
        check("photos shrunk and zipped", sizes == listOf(1600, 1600), sizes); check("originals kept", names(ph) == listOf("p0.jpg", "p1.jpg"))
    }
    val uz = dir("unzip"); desk.listFiles()!!.first { it.extension == "zip" }.copyTo(File(uz, "set.zip"))
    run("unzip-each", uz, uz.listFiles()!!.toList()); check("each zip in its folder", File(uz, "set").listFiles()?.size == 2, names(uz))

    val cs = dir("csv", "a.txt", "sub/b.txt")
    run("csv", cs, emptyList()).let { r -> val t = r.singleOrNull()?.let { File(it).readText() }.orEmpty(); check("CSV list", t.startsWith("\uFEFF") && t.lines().count { it.isNotBlank() } == 3 && "\"b.txt\"" in t, t) }
    run("md-links", cs, listOf(File(cs, "a.txt"))).let { r -> check("Markdown links", r == listOf("- [a](<a.txt>)"), r) }

    // One file that can't be read doesn't stop the others.
    val lk = dir("locked", "a.txt", "b.txt")
    java.io.RandomAccessFile(File(lk, "a.txt"), "rw").use { f ->
        f.channel.lock().use { run("backup", lk, lk.listFiles()!!.toList(), params = mapOf("dest" to File(root, "lockedcopy").path)) }
    }
    check("a file in use is skipped, the rest copied", names(File(root, "lockedcopy")).any { it.endsWith("b.txt") } && log.any { "a.txt" in it && "!" in it }, log)

    check("offered: videos get the GIF shortcut", FlowStore.offered(listOf("C:\\x\\clip.mp4")).any { it.id == "builtin:gif" } && FlowStore.offered(listOf("C:\\x\\a.txt")).none { it.id == "builtin:gif" })

    val ff = Ffmpeg.locate()
    if (ff == null) println("SKIP video shortcuts: no FFmpeg")
    else {
        val vd = dir("video"); val clipFile = File(vd, "clip.mp4")
        ProcessBuilder(ff.path, "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=4", "-f", "lavfi", "-i", "sine=duration=4", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-shortest", clipFile.path).inheritIO().start().waitFor()
        run("gif", vd, listOf(clipFile), params = mapOf("start" to "0:01", "length" to "2", "width" to "320", "fps" to "10")).let { r ->
            val g = r.singleOrNull()?.let(::File)
            val rd = javax.imageio.ImageIO.getImageReadersByFormatName("gif").next()
            val got = g?.takeIf { it.isFile }?.let { javax.imageio.ImageIO.createImageInputStream(it).use { i -> rd.input = i; Triple(rd.getNumImages(true), rd.getWidth(0), rd.getHeight(0)) } }
            check("video to GIF: 2 s at 10 fps, 320×180", got != null && got.first in 19..21 && got.second == 320 && got.third == 180, "$got $log")
        }
        run("gif", vd, listOf(clipFile), params = mapOf("start" to "9")); check("GIF start after the end is refused", log.last().startsWith("STOPPED"), log.last())
        run("audio", vd, listOf(clipFile)).let { r -> check("sound as MP3", r.singleOrNull()?.let { File(it).length() > 1000 } == true, log) }
        run("video-25mb", vd, listOf(clipFile)).let { r -> check("video for mail", r.singleOrNull()?.let { File(it).length() in 1000..25_000_000 } == true, log) }
    }
    println(if (bad == 0) "ALL PASSED" else "$bad FAILED"); return bad
}

private operator fun <T> List<T>.component6() = this[5]
