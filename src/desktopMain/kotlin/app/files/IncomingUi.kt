package app.files

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------------------------------------------------------------------- where a paste goes

/** A folder that is open somewhere in this window. [where]: Left, Right, Top, Bottom, or a tab. */
class PastePlace(val pane: TabState, val where: String, val visible: Boolean) { val folder get() = pane.location }

/** Files or text waiting for the person to say which of [places] they go to. */
class PasteQuestion(val what: Incoming, val places: List<PastePlace>)

/** Text about to become a file in [folder]. */
class TextSave(val what: Incoming.Text, val folder: String, val places: List<PastePlace>)

/** Every open folder something can be pasted into: the visible panes first, then the other tabs. */
fun AppState.pastePlaces(): List<PastePlace> {
    val ct = currentTab
    val out = ArrayList<PastePlace>()
    val r = ct.right
    val names = when {
        r == null -> listOf(tr("This tab", "目前的分頁"))
        ct.arrangement == PaneArrangement.Vertical -> listOf(tr("Left pane", "左分割"), tr("Right pane", "右分割"))
        else -> listOf(tr("Top pane", "上分割"), tr("Bottom pane", "下分割"))
    }
    listOfNotNull(ct.left, r).forEachIndexed { i, t -> if (!t.isVirtual) out += PastePlace(t, names[i], true) }
    tabs.forEachIndexed { i, t -> if (t !== ct && !t.active.isVirtual) out += PastePlace(t.active, tr("Tab ${i + 1}", "分頁 ${i + 1}"), false) }
    return out.distinctBy { if (it.visible) it.pane else it.folder.lowercase() }
}

/** The open folder under the pointer: a pane, or a tab in the strip. */
fun AppState.paneUnder(pos: Offset?): TabState? {
    if (pos == null) return null
    tabRects.entries.firstOrNull { it.key in tabs && it.value.contains(pos) }?.let { return it.key.active }
    val ct = currentTab
    return listOfNotNull(ct.left, ct.right).firstOrNull { paneRects[it]?.contains(pos) == true }
}

/**
 * Ctrl+V: whatever is on Windows' clipboard goes to the pane (or tab) under the pointer. With the pointer
 * anywhere else and more than one folder open, the person is asked. [into]: an explicit choice (a pane's own menu).
 */
fun AppState.pasteHere(into: TabState? = null) {
    scope.launch {
        val what = if (WinClipboard.active) withContext(Dispatchers.IO) { WinClipboard.read() } else clipboard?.let { Incoming.FileList(it.paths, it.cut) }
        if (what == null) { toast = tr("Nothing to paste", "剪貼簿沒有可貼上的內容"); return@launch }
        val places = pastePlaces()
        val aimed = (into ?: if (pasteAlwaysActive) tab else paneUnder(pointer))?.takeIf { !it.isVirtual }
        when {
            aimed != null -> receive(what, aimed.location, places)
            places.isEmpty() -> toast = tr("Open a folder first: this page can't hold files", "請先開啟資料夾：此頁面無法存放檔案")
            places.size == 1 -> receive(what, places[0].folder, places)
            else -> pasteQuestion = PasteQuestion(what, places)
        }
    }
}

/** Puts [what] into [folder]: files are copied or moved, a picture becomes a PNG, a link a .url file; text asks for its format. */
fun AppState.receive(what: Incoming, folder: String, places: List<PastePlace> = pastePlaces(), move: Boolean? = null, replace: Boolean = false) {
    when (what) {
        is Incoming.FileList -> {
            val mv = (move ?: what.cut) && what.cleanup == null
            if (dropFiles(what.paths, folder, mv, what.cleanup, replace) && what.cut && mv) {
                clipboard = null; clipKind = ClipKind.None
                if (WinClipboard.active) scope.launch(Dispatchers.IO) { Win32.clearClipboard() }
            }
        }
        is Incoming.Text -> textSave = TextSave(what, folder, places)
        is Incoming.Picture -> saveNew(folder, tr("Picture", "圖片") + " " + stamp(), "png") { f -> check(javax.imageio.ImageIO.write(what.image, "png", f)) { "PNG" } }
        // Only the characters of the address itself: a line break could add settings to the .url file.
        is Incoming.Link -> saveNew(folder, linkName(what.url), "url") { f -> f.writeText("[InternetShortcut]\r\nURL=${what.url.filter { it >= ' ' }}\r\n") }
    }
}

private fun stamp() = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss"))
internal fun linkName(url: String): String = safeName(runCatching { java.net.URI(url).let { u -> (u.host ?: "").removePrefix("www.") + (u.path ?: "").trimEnd('/').substringAfterLast('/').let { if (it.isBlank()) "" else " - $it" } } }.getOrDefault("")).ifBlank { tr("Link", "連結") }

/** A name Windows accepts: no reserved characters, device names, or trailing dots and spaces. */
internal fun safeName(s: String): String {
    val t = s.map { if (it < ' ' || it in "\\/:*?\"<>|") ' ' else it }.joinToString("").replace(Regex(" +"), " ").take(120).trim().trimEnd('.', ' ')
    return if (Regex("^(con|prn|aux|nul|com[0-9]|lpt[0-9])(\\..*)?$", RegexOption.IGNORE_CASE).matches(t)) "_$t" else t
}

/** Writes a new file (never over an existing one) and selects it where its folder is shown. */
fun AppState.saveNew(folder: String, base: String, ext: String, write: (File) -> Unit) {
    scope.launch {
        val r = withContext(Dispatchers.IO) {
            runCatching {
                var f: File; var i = 1
                // createNewFile is atomic: two saves can't take the same name.
                do { f = File(folder, if (i == 1) "$base.$ext" else "$base ($i).$ext"); i++ } while (!f.createNewFile())
                try { write(f) } catch (e: Throwable) { f.delete(); throw e }
                f.path
            }
        }
        r.onSuccess { path ->
            undo.push(UndoEntry(tr("New ", "新增 ") + File(path).name, listOf(UndoStep.Created(path))))
            allPanes().filter { it.location.equals(folder, true) }.forEach { t -> load(t, keepSelection = true); t.selection = setOf(path); t.loadJob?.invokeOnCompletion { scope.launch { if (t.raw.any { it.path == path }) t.selection = setOf(path) } } }
            toast = tr("Saved ", "已儲存 ") + File(path).name
        }.onFailure { toast = tr("Couldn't save: ", "無法儲存：") + (it.message ?: it.javaClass.simpleName) }
    }
}

// ---------------------------------------------------------------------- text formats

enum class TextFormat(val ext: String, val label: String, private val zhNote: String, private val enNote: String) {
    Markdown("md", "Markdown", "筆記與說明文件", "Notes and docs"), Text("txt", "TXT", "純文字", "Plain text"), Html("html", "HTML", "網頁", "Web page"),
    Json("json", "JSON", "資料", "Data"), Csv("csv", "CSV", "試算表可開啟", "Opens in spreadsheets"), Xml("xml", "XML", "資料", "Data"), Yaml("yaml", "YAML", "設定檔", "Settings");
    val note get() = tr(enNote, zhNote)

    fun content(t: Incoming.Text): String = when (this) {
        Html -> if (looksHtml(t.text)) t.text else page(t.html ?: ("<pre style=\"white-space:pre-wrap;font-family:inherit\">" + escape(t.text) + "</pre>"))
        else -> t.text
    }

    companion object {
        private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        private fun page(body: String) = "<!DOCTYPE html>\n<html>\n<head><meta charset=\"utf-8\"></head>\n<body>\n$body\n</body>\n</html>\n"
        private fun looksHtml(s: String) = Regex("^\\s*(<!doctype html|<html)", RegexOption.IGNORE_CASE).containsMatchIn(s)

        /** The format the text already seems to be written in. */
        fun guess(text: String): TextFormat {
            val t = text.trim()
            val lines = t.lines().filter { it.isNotBlank() }.take(40)
            return when {
                looksHtml(t) -> Html
                t.startsWith("<?xml") -> Xml
                (t.startsWith("{") && t.endsWith("}") || t.startsWith("[") && t.endsWith("]")) && runCatching { app.files.Json.parse(t) }.isSuccess -> TextFormat.Json
                lines.count { Regex("^(#{1,6} |[-*] |\\d+\\. |> |```|\\|.*\\|$)").containsMatchIn(it) } >= 2 || Regex("(?m)^#{1,3} \\S").containsMatchIn(t) || Regex("\\[[^\\]]+]\\(https?://").containsMatchIn(t) -> Markdown
                lines.size >= 2 && lines[0].count { it == ',' }.let { n -> n > 0 && lines.all { l -> l.count { it == ',' } == n } } -> Csv
                else -> Text
            }
        }
    }
}

/** A file name from the first line of the text. */
internal fun nameFor(text: String): String =
    safeName((text.lineSequence().firstOrNull { it.isNotBlank() } ?: "").trim().trimStart('#', '-', '*', '>', ' ').take(40)).ifBlank { tr("Note", "筆記") + " " + stamp() }

// ---------------------------------------------------------------------- dialogs

/** The dimmed backdrop and card every small dialog here shares. */
@Composable
fun SmallDialog(width: Int, title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).pointerInput(Unit) { detectTapGestures2 { onDismiss() } }, contentAlignment = Alignment.Center) {
        Column(Modifier.width(width.dp).softShadow(shape, 24.dp).background(p.solid, shape).border(1.dp, p.controlStroke, shape)
            .pointerInput(Unit) { detectTapGestures2 { } }.padding(20.dp)) {
            T(title, size = 20.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

private fun describe(w: Incoming): String = when (w) {
    is Incoming.FileList -> if (w.paths.size == 1) File(w.paths[0]).name else tr("${w.paths.size} items", "${w.paths.size} 個項目")
    is Incoming.Text -> tr("Text (${w.text.length} characters)", "文字（${w.text.length} 個字元）")
    is Incoming.Picture -> tr("Picture", "圖片") + " ${w.image.width} × ${w.image.height}"
    is Incoming.Link -> w.url
}

/** 要貼到哪裡？ The visible panes drawn as they sit in the window, then the other tabs. Keys 1–9 choose. */
@Composable
fun PasteQuestionDialog(s: AppState, q: PasteQuestion) {
    val p = LocalPalette.current
    SmallDialog(520, tr("Paste where?", "要貼到哪裡？"), { s.pasteQuestion = null }) {
        T(describe(q.what), size = 12.sp, color = p.textSecondary)
        Spacer(Modifier.height(14.dp))
        val seen = q.places.filter { it.visible }
        val vertical = s.currentTab.arrangement == PaneArrangement.Vertical
        val pane: @Composable (PastePlace, Modifier) -> Unit = { pl, m ->
            val n = q.places.indexOf(pl) + 1
            Hover(m.border(1.dp, p.accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp)).background(p.accent.copy(alpha = 0.07f), RoundedCornerShape(10.dp)),
                onClick = { s.answerPaste(n - 1) }, shape = RoundedCornerShape(10.dp)) {
                Column(Modifier.align(Alignment.Center).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T("$n  ${pl.where}", size = 15.sp, weight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    T(Fs.displayName(pl.folder), size = 12.sp, color = p.textSecondary)
                }
            }
        }
        if (seen.isNotEmpty()) {
            if (vertical) Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { seen.forEach { pane(it, Modifier.weight(1f).fillMaxHeight()) } }
            else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { seen.forEach { pane(it, Modifier.fillMaxWidth().height(72.dp)) } }
        }
        val rest = q.places.filter { !it.visible }
        if (rest.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            T(tr("Other tabs", "其他分頁"), size = 12.sp, color = p.textSecondary)
            Spacer(Modifier.height(4.dp))
            Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                rest.forEach { pl ->
                    val n = q.places.indexOf(pl) + 1
                    Hover(Modifier.fillMaxWidth().height(36.dp), onClick = { s.answerPaste(n - 1) }) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(if (n <= 9) "$n" else "", Modifier.width(20.dp), size = 12.sp, color = p.textTertiary)
                            FolderGlyph(18.dp); Spacer(Modifier.width(10.dp))
                            T(Fs.displayName(pl.folder), Modifier.weight(1f)); T(pl.where, size = 12.sp, color = p.textTertiary)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(tr("Tip: with the pointer over a pane or tab, Ctrl+V pastes there at once.", "提示：滑鼠停在分割或分頁上時，按 Ctrl+V 會直接貼到那裡。"), Modifier.weight(1f), size = 12.sp, color = p.textTertiary, maxLines = 2)
            DialogButton(tr("Cancel", "取消"), primary = false) { s.pasteQuestion = null }
        }
    }
}

fun AppState.answerPaste(index: Int) {
    val q = pasteQuestion ?: return
    val pl = q.places.getOrNull(index) ?: return
    pasteQuestion = null
    receive(q.what, pl.folder, q.places)
}

/** 將文字存成檔案: name, format, folder and a preview. */
@Composable
fun TextSaveDialog(s: AppState, t: TextSave) {
    val p = LocalPalette.current
    var format by remember(t) { mutableStateOf(TextFormat.guess(t.what.text)) }
    var folder by remember(t) { mutableStateOf(t.folder) }
    var name by remember(t) { mutableStateOf(nameFor(t.what.text).let { TextFieldValue(it, TextRange(0, it.length)) }) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(t) { focus.requestFocus() }
    val base = safeName(name.text)
    fun save() {
        if (base.isEmpty()) return
        val f = format
        s.textSave = null
        s.saveNew(folder, if (base.endsWith(".${f.ext}", true)) base.dropLast(f.ext.length + 1) else base, f.ext) { it.writeText(f.content(t.what), Charsets.UTF_8) }
    }
    s.textSaveCommit = { save() }
    SmallDialog(560, tr("Save the text as a file", "將文字存成檔案"), { s.textSave = null }) {
        Row(Modifier.fillMaxWidth().height(36.dp).background(p.control, RoundedCornerShape(6.dp)).border(1.dp, p.accent, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(name, { name = it }, Modifier.weight(1f).focusRequester(focus), singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.text))
            T(".${format.ext}", color = p.textSecondary)
        }
        Spacer(Modifier.height(12.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextFormat.entries.forEach { f ->
                val on = f == format
                Hover(Modifier.height(44.dp).border(1.dp, if (on) p.accent else p.controlStroke, RoundedCornerShape(8.dp)), onClick = { format = f }, selected = on, selectedColor = p.accent.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
                    Column(Modifier.align(Alignment.Center).padding(horizontal = 12.dp)) {
                        T(f.label, size = 13.sp, weight = FontWeight.SemiBold); T(f.note, size = 11.sp, color = p.textSecondary)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        val preview = remember(format, t) { format.content(t.what).take(1500) }
        Box(Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 150.dp).background(p.control, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp))) {
            T(preview, Modifier.verticalScroll(rememberScrollState()).padding(10.dp), size = 12.sp, maxLines = 200, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(12.dp))
        T(tr("Save in", "儲存到"), size = 12.sp, color = p.textSecondary)
        Spacer(Modifier.height(4.dp))
        val choices = (listOf(t.folder) + t.places.map { it.folder }).distinctBy { it.lowercase() }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.take(8).forEach { f ->
                Hover(Modifier.height(32.dp).widthIn(max = 240.dp).border(1.dp, if (f == folder) p.accent else p.controlStroke, RoundedCornerShape(16.dp)), onClick = { folder = f }, selected = f == folder,
                    selectedColor = p.accent.copy(alpha = 0.16f), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.align(Alignment.Center).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        FolderGlyph(16.dp); Spacer(Modifier.width(6.dp))
                        T(Fs.displayName(f) + (t.places.firstOrNull { it.folder == f }?.let { "（${it.where}）" } ?: ""), size = 12.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            DialogButton(tr("Cancel", "取消"), primary = false) { s.textSave = null }
            DialogButton(tr("Save", "儲存"), primary = true) { save() }
        }
    }
}
