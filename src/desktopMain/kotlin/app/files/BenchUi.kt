package app.files

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import kotlinx.coroutines.swing.Swing
import kotlin.time.Duration.Companion.milliseconds

/**
 * Drawing speed and memory of the whole window: opens a folder, scrolls through it and prints name=value lines.
 * Run the class itself: java … app.files.BenchUi <folder> <layout> <frames>. Changes no settings.
 */
object BenchUi {
    private fun privateMb() = (java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean).committedVirtualMemorySize / 1048576.0
    private fun out(name: String, v: Double) = println("R $name=" + String.format(java.util.Locale.ROOT, "%.2f", v))

    @OptIn(ExperimentalComposeUiApi::class)
    @JvmStatic fun main(args: Array<String>) {
        AppDirs.init(); ErrorLog.enabled = false; Prefs.readOnly = true; MediaEngine.enabled = false
        val frames = args[2].toInt()
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
            val state = withContext(Dispatchers.Swing) { AppState(scope).also { it.layout = LayoutMode.valueOf(args[1]) } }
            val scene = withContext(Dispatchers.Swing) { ImageComposeScene(1600, 1000, Density(1f)) { Root(state, false, androidx.compose.ui.graphics.Color.Blue) } }
            val t0 = System.nanoTime()
            suspend fun frame(scroll: Float = 0f): Double {
                val ms = withContext(Dispatchers.Swing) {
                    val t = System.nanoTime()
                    if (scroll != 0f) scene.sendPointerEvent(PointerEventType.Scroll, Offset(900f, 600f), scrollDelta = Offset(0f, scroll))
                    scene.render(System.nanoTime() - t0).close()
                    (System.nanoTime() - t) / 1e6
                }
                delay(4.milliseconds)
                return ms
            }
            repeat(60) { frame() }
            val open = System.nanoTime()
            withContext(Dispatchers.Swing) { state.navigate(args[0]) }
            do frame() while (state.tab.loading || state.tab.raw.isEmpty())
            frame(); out("open_ms", (System.nanoTime() - open) / 1e6)
            repeat(40) { frame() }
            // Down and back up again, twice: the first pass warms up, the second is measured.
            repeat(2) { round ->
                val times = ArrayList<Double>()
                for (i in 0 until frames) times += frame(if (i < frames / 2) 3f else -3f)
                if (round == 1) { times.sort(); out("frame_median_ms", times[times.size / 2]); out("frame_p95_ms", times[times.size * 95 / 100]); out("frame_max_ms", times.last()) }
            }
            out("private_mb", privateMb())
            out("child_processes", ProcessHandle.current().descendants().count().toDouble())
            withContext(Dispatchers.Swing) { scene.close() }
        }
        Runtime.getRuntime().halt(0)
    }
}
