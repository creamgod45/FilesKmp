package app.files

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import org.jetbrains.skia.*
import java.io.File

/*
 * Pictures and recordings for the README: `--play <script> <folder>` runs the real interface off screen on a demo
 * folder, moved by a script, and saves pictures (`shot`) or a GIF (`rec` … `stop`). Script lines, in dp:
 *
 *   move x y [ms] · click [x y] · rclick [x y] · double [x y] · drag x1 y1 x2 y2 [ms] · type text · key Enter|Escape|…
 *   wait ms · layout Details|Cards|… · select name · open path · split · theme dark|light · flows id · close
 *   shot file.png · rec · stop file.gif
 *
 * Nothing is written to the settings while it runs.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
fun playScript(script: File, folder: File) = runBlocking {
    Prefs.readOnly = true
    val scale = System.getProperty("fileskmp.shotScale")?.toFloatOrNull() ?: 1f
    val fps = 15
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    val accent = androidx.compose.ui.graphics.Color(0xFF0078D4)
    withContext(Dispatchers.Swing) {
        val s = AppState(scope).apply { theme = ThemeMode.Light; navigate(folder.absolutePath) }
        val scene = ImageComposeScene((M.WINDOW_W * scale).toInt(), (M.WINDOW_H * scale).toInt(), Density(scale)) { Root(s, false, accent) }
        val begin = System.nanoTime()
        val home = System.getProperty("user.home")
        var at = Offset(640f, 420f); var pressed = false; var alt = false
        val frames = File(script.absoluteFile.parentFile, "frames-" + script.nameWithoutExtension)
        var recording = false; var n = 0

        /** Draws one frame on the 1/15 s beat; while recording it is kept, with the pointer drawn on it. */
        suspend fun frame() {
            val t0 = System.nanoTime()
            val img = scene.render(t0 - begin)
            if (recording) {
                val b = Surface.makeRasterN32Premul(img.width, img.height)
                b.canvas.drawImage(img, 0f, 0f)
                b.canvas.save(); b.canvas.translate(at.x * scale, at.y * scale); b.canvas.scale(scale, scale)
                val arrow = PathBuilder().apply { moveTo(0f, 0f); lineTo(0f, 17f); lineTo(4f, 13.2f); lineTo(6.6f, 19.2f); lineTo(9.2f, 18f); lineTo(6.6f, 12.2f); lineTo(12f, 12.2f); closePath() }.detach()
                if (pressed) b.canvas.drawCircle(1f, 1f, 13f, Paint().apply { color = 0x550078D4 })
                b.canvas.drawPath(arrow, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
                b.canvas.drawPath(arrow, Paint().apply { color = 0xFF202020.toInt(); mode = PaintMode.STROKE; strokeWidth = 1.2f; isAntiAlias = true })
                b.canvas.restore()
                File(frames, "%05d.png".format(n++)).writeBytes(b.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            delay((1000L / fps - (System.nanoTime() - t0) / 1_000_000).coerceAtLeast(1))
        }
        suspend fun wait(ms: Int) { repeat((ms * fps / 1000).coerceAtLeast(1)) { frame() } }
        fun send(type: PointerEventType, button: PointerButton? = null) = scene.sendPointerEvent(type, at * scale,
            buttons = PointerButtons(isPrimaryPressed = pressed && button != PointerButton.Secondary, isSecondaryPressed = pressed && button == PointerButton.Secondary), button = button,
            keyboardModifiers = androidx.compose.ui.input.pointer.PointerKeyboardModifiers(isAltPressed = alt))
        suspend fun move(x: Float, y: Float, ms: Int = 450) {
            val from = at; val steps = (ms * fps / 1000).coerceAtLeast(1)
            for (k in 1..steps) { val u = k / steps.toFloat(); val e = u * u * (3 - 2 * u); at = from + (Offset(x, y) - from) * e; send(PointerEventType.Move); frame() }
        }
        suspend fun press(b: PointerButton) { pressed = true; send(PointerEventType.Press, b); frame(); pressed = false; send(PointerEventType.Release, b); frame() }

        withTimeoutOrNull(12_000) { while (!(s.pinnedLoaded && s.drivesLoaded) || s.tab.loading || Thumbnails.busy()) frame() }
        // The user folder carries the account name: not in pictures.
        s.pinned = s.pinned.filter { !it.path.equals(home, true) }; wait(600)
        for (raw in script.readLines(Charsets.UTF_8)) {
            val line = raw.trim(); if (line.isEmpty() || line.startsWith("#")) continue
            val cmd = line.substringBefore(' '); val rest = line.substringAfter(' ', "").trim()
            val num = rest.split(' ').mapNotNull { it.toFloatOrNull() }
            when (cmd) {
                "move" -> move(num[0], num[1], num.getOrNull(2)?.toInt() ?: 450)
                "click" -> { if (num.size >= 2) move(num[0], num[1]); press(PointerButton.Primary) }
                "double" -> { if (num.size >= 2) move(num[0], num[1]); press(PointerButton.Primary); press(PointerButton.Primary) }
                "rclick" -> { if (num.size >= 2) move(num[0], num[1]); press(PointerButton.Secondary) }
                "drag" -> { move(num[0], num[1]); pressed = true; send(PointerEventType.Press, PointerButton.Primary); frame(); move(num[2], num[3], num.getOrNull(4)?.toInt() ?: 900); wait(400)
                    rest.split(' ').getOrNull(5)?.let { File(it).writeBytes(scene.render(System.nanoTime() - begin).encodeToData(EncodedImageFormat.PNG)!!.bytes) }; pressed = false; send(PointerEventType.Release, PointerButton.Primary); frame() }
                "type" -> for (c in rest) {
                    // A real AWT "typed" event: what text boxes read.
                    val src = javax.swing.JPanel()
                    val e = java.awt.event.KeyEvent(src, java.awt.event.KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, c)
                    scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, codePoint = c.code, nativeEvent = e)); frame(); frame()
                }
                "key" -> {
                    val parts = rest.split('+'); val key = when (parts.last()) { "Enter" -> Key.Enter; "Escape" -> Key.Escape; "Down" -> Key.DirectionDown; "Z" -> Key.Z; "A" -> Key.A; "Space" -> Key.Spacebar; "H" -> Key.H; else -> error("key $rest") }
                    for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) { val e = KeyEvent(key, type, isCtrlPressed = "Ctrl" in parts, isShiftPressed = "Shift" in parts); if (!handleKey(s, e)) scene.sendKeyEvent(e); frame() }
                }
                "alt" -> alt = rest == "on"
                "updates" -> s.openUpdates()
                "scroll" -> { scene.sendPointerEvent(PointerEventType.Scroll, at * scale, scrollDelta = Offset(0f, num[0])); wait(400) }
                "files" -> println("files: " + folder.walkTopDown().filter { it.isFile }.map { it.relativeTo(folder).path + "=" + it.readText().trim() }.sorted().joinToString("  ") + "  | " + s.toast)
                "wait" -> wait(num[0].toInt())
                "layout" -> s.layout = LayoutMode.entries.first { it.name.equals(rest, true) }
                "select" -> s.tab.selection = rest.split('|').map { File(s.tab.location, it).path }.toSet()
                "open" -> s.navigate(File(folder, rest).canonicalPath)
                "split" -> { s.toggleDualPane(); rest.takeIf { it.isNotEmpty() }?.let { r -> wait(200); s.currentTab.right?.let { p -> s.navigate(File(folder, r).absolutePath, p) } } }
                "theme" -> s.theme = if (rest == "dark") ThemeMode.Dark else ThemeMode.Light
                "info" -> s.infoPaneOpen = !s.infoPaneOpen
                "flows" -> { s.flowsInitial = rest; s.flowsOpen = true }
                "close" -> while (s.closeTopDialog()) Unit
                "share" -> s.shareFor = File(folder, rest).absolutePath
                "quicklook" -> s.quickLook = File(s.tab.location, rest).path
                "tree" -> s.toggleTree(File(folder, rest).canonicalPath)
                "steps" -> println("tree: " + s.treeChildren.mapValues { e -> e.value.map { File(it).name } } + " " + "steps: " + s.flowDrafts.values.lastOrNull()?.steps?.map { it.action } + " undo-able draft=" + s.flowDrafts.size)
                "shot" -> { withTimeoutOrNull(8_000) { while (s.tab.loading || Thumbnails.busy()) frame() }; wait(500)
                    val f = File(rest).apply { absoluteFile.parentFile.mkdirs() }; f.writeBytes(scene.render(System.nanoTime() - begin).encodeToData(EncodedImageFormat.PNG)!!.bytes); println("saved $f") }
                "rec" -> { frames.deleteRecursively(); frames.mkdirs(); n = 0; recording = true }
                "stop" -> { recording = false
                    val out = File(rest).absoluteFile.apply { parentFile.mkdirs() }
                    val code = ProcessBuilder(Ffmpeg.require().path, "-y", "-loglevel", "error", "-framerate", "$fps", "-i", File(frames, "%05d.png").path, "-vf",
                        "scale=${System.getProperty("fileskmp.gifWidth") ?: "1100"}:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=256:stats_mode=full[p];[b][p]paletteuse=dither=bayer:bayer_scale=3:diff_mode=rectangle", "-loop", "0", out.path).inheritIO().start().waitFor()
                    println("GIF $out: $n frames, ${out.length() / 1024} KB, ffmpeg exit $code"); frames.deleteRecursively() }
                else -> error("Unknown line: $line")
            }
        }
        scene.close()
    }
    scope.cancel()
}

/**
 * `--frame <in.png> <out.png> [top bottom]`: a picture for the README. The window gets round corners and a soft
 * shadow on a colour gradient (two ARGB hex values).
 */
fun framePicture(src: File, out: File, top: Int, bottom: Int) {
    val img = Image.makeFromEncoded(src.readBytes())
    val pad = img.width * 0.055f; val w = img.width + pad * 2; val h = img.height + pad * 2
    val sf = Surface.makeRasterN32Premul(w.toInt(), h.toInt()); val c = sf.canvas
    fun glow(x: Float, y: Float, r: Float, color: Int) = c.drawCircle(x, y, r, Paint().apply { shader = Shader.makeRadialGradient(x, y, r, gradient(color, color and 0xFFFFFF)) })
    c.drawRect(Rect.makeWH(w, h), Paint().apply { shader = Shader.makeLinearGradient(0f, 0f, w, h, gradient(top, bottom)) })
    glow(w * 0.12f, h * 0.1f, w * 0.5f, 0x66FFFFFF); glow(w * 0.95f, h * 0.9f, w * 0.45f, 0x55FFC36B); glow(w * 0.8f, 0f, w * 0.35f, 0x4438E1FF)
    val r = RRect.makeXYWH(pad, pad, img.width.toFloat(), img.height.toFloat(), img.width * 0.008f)
    c.drawRRect(r, Paint().apply { color = 0x66000000; imageFilter = ImageFilter.makeDropShadowOnly(0f, pad * 0.25f, pad * 0.3f, pad * 0.3f, 0x88000000.toInt()) })
    c.save(); c.clipRRect(r, true); c.drawImage(img, pad, pad); c.restore()
    out.absoluteFile.parentFile.mkdirs(); out.writeBytes(sf.makeImageSnapshot().encodeToData(if (out.extension == "webp") EncodedImageFormat.WEBP else EncodedImageFormat.PNG, 90)!!.bytes)
}

private fun gradient(vararg colors: Int) = Gradient(Gradient.Colors(Array(colors.size) { Color4f(colors[it]) }, null, FilterTileMode.CLAMP, ColorSpace.sRGB), Gradient.Interpolation())
