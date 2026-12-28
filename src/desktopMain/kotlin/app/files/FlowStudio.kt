package app.files

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.io.File

/*
 * 捷徑: the window where shortcuts are found, run and built. The list has a search box and a run button on every
 * row; steps are cards that fold to one line, are dragged into order, and can be added anywhere; changes can be undone.
 */

/** Two colours for each kind of action, so a shortcut's steps can be told apart at a glance. */
internal fun categoryColors(category: String): Pair<Color, Color> = when (category) {
    FlowActions.CAT_INPUT -> Color(0xFF4DB5F7) to Color(0xFF1469C9)
    FlowActions.CAT_FILES -> Color(0xFFFFC34D) to Color(0xFFD98200)
    FlowActions.CAT_TEXT, FlowActions.CAT_LIST, FlowActions.CAT_DATA -> Color(0xFF8FB0DB) to Color(0xFF4C6FA5)
    FlowActions.CAT_IMAGE -> Color(0xFF36CF95) to Color(0xFF0B8F5B)
    FlowActions.CAT_VIDEO, FlowActions.CAT_MEDIA -> Color(0xFFB17BF5) to Color(0xFF6B2FC4)
    FlowActions.CAT_WEB, FlowActions.CAT_SHARE -> Color(0xFF3CC8D8) to Color(0xFF0F7E97)
    FlowActions.CAT_CONTROL -> Color(0xFFFF9E80) to Color(0xFFD1495B)
    else -> Color(0xFF9AA5B1) to Color(0xFF5B6773)
}

private fun categoryIcon(category: String): ImageVector = when (category) {
    FlowActions.CAT_INPUT -> Icons.Outlined.Input
    FlowActions.CAT_FILES -> Icons.Outlined.FolderOpen
    FlowActions.CAT_TEXT -> Icons.Outlined.TextFields
    FlowActions.CAT_LIST -> Icons.Outlined.FormatListBulleted
    FlowActions.CAT_DATA -> Icons.Outlined.Calculate
    FlowActions.CAT_IMAGE -> Icons.Outlined.Image
    FlowActions.CAT_VIDEO -> Icons.Outlined.Movie
    FlowActions.CAT_WEB -> Icons.Outlined.Language
    FlowActions.CAT_APPS -> Icons.Outlined.Apps
    FlowActions.CAT_MEDIA -> Icons.Outlined.VolumeUp
    FlowActions.CAT_SYSTEM -> Icons.Outlined.DesktopWindows
    FlowActions.CAT_SHARE -> Icons.Outlined.Mail
    FlowActions.CAT_CONTROL -> Icons.Outlined.CallSplit
    else -> Icons.Outlined.BugReport
}

@Composable
private fun GlyphTile(icon: ImageVector, colors: Pair<Color, Color>, size: Dp) = Box(
    Modifier.size(size).background(Brush.linearGradient(listOf(colors.first, colors.second)), RoundedCornerShape(size * 0.26f)), contentAlignment = Alignment.Center,
) { Icon(icon, null, Modifier.size(size * 0.6f), tint = Color.White) }

/** A shortcut's tile takes the colour of the work it does (its first step that isn't about getting or checking input). */
@Composable
internal fun FlowTile(f: Flow, size: Dp) {
    val colors = remember(f) {
        val plain = setOf(FlowActions.CAT_INPUT, FlowActions.CAT_CONTROL, FlowActions.CAT_DEBUG)
        val cats = f.steps.mapNotNull { FlowActions.byId[it.action] }.filter { it.id !in setOf("files.filter", "files.sort", "files.limit") }.map { it.category }
        categoryColors(cats.firstOrNull { it !in plain } ?: cats.firstOrNull() ?: FlowActions.CAT_DEBUG)
    }
    GlyphTile(flowIcon(f.icon), colors, size)
}

private val flowIcons = listOf("bolt", "photo", "video", "music", "archive", "broom", "chart", "fingerprint", "mail", "web", "terminal", "timer", "battery")

private fun acceptLabel(a: String) = when (a) {
    "files" -> tr("Selected files", "選取的檔案"); "folder" -> tr("Open folder", "目前資料夾"); "text" -> tr("Text", "文字"); else -> tr("Nothing", "不需要")
}

/** The fixed choices of the actions, in the person's language (the shortcut file keeps the original word). */
internal fun choiceLabel(v: String): String = if (!S.zh) v else when (v) {
    "name" -> "名稱"; "size" -> "大小"; "modified" -> "修改日期"; "created" -> "建立日期"; "accessed" -> "存取日期"
    "high" -> "高"; "medium" -> "中"; "small" -> "小"; "quality" -> "依畫質"; "keep" -> "維持不變"; "auto" -> "自動"; "copy" -> "直接複製"
    "rename" -> "另取新名稱"; "overwrite" -> "覆蓋"; "skip" -> "略過"; "empty" -> "沒有內容時"; "notEmpty" -> "有內容"; "isEmpty" -> "是空的"
    "contains" -> "包含"; "notContains" -> "不包含"; "equals" -> "等於"; "notEquals" -> "不等於"; "startsWith" -> "開頭是"; "endsWith" -> "結尾是"; "matches" -> "符合正規表示式"
    "start" -> "開頭"; "end" -> "結尾"; "filter" -> "留下符合的"; "reject" -> "留下不符合的"; "each" -> "逐項"; "any" -> "任一符合"; "all" -> "全部符合"
    "natural" -> "自然排序"; "text" -> "文字"; "number" -> "數字"; "length" -> "長度"; "existing" -> "存在的"; "missing" -> "不存在的"
    "on" -> "開"; "off" -> "關"; "toggle" -> "切換"; "percent" -> "百分比"; "width" -> "寬度"; "height" -> "高度"; "fit" -> "放進範圍內"
    else -> v
}

/** What a folded step does, from the arguments that were set. */
private fun stepSummary(st: FlowStep, a: FlowAction): String {
    val parts = a.args.mapNotNull { g ->
        val v = st.args[g.id] ?: return@mapNotNull null
        when {
            g.type == "steps" -> (v as? List<*>)?.takeIf { it.isNotEmpty() }?.let { g.label + tr(": ${it.size} steps", "：${it.size} 個步驟") }
            g.type == "bool" -> if (v == true || v.toString() == "true") g.label else null
            v.toString().isBlank() -> null
            g.type == "choice" -> choiceLabel(v.toString())
            else -> v.toString().replace('\n', ' ')
        }
    }
    return parts.joinToString("  ·  ") + if (st.saveAs.isNotBlank()) (if (parts.isEmpty()) "" else "  ·  ") + "⇒ ${st.saveAs}" else ""
}

/** Text edited in place: looks like a heading until the mouse or the cursor is on it. */
@Composable
private fun InlineField(value: String, onChange: (String) -> Unit, size: TextUnit, color: Color, weight: FontWeight, placeholder: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val app = LocalAppState.current
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    Box(modifier.hoverable(src).clip(RoundedCornerShape(4.dp)).background(if (focused) p.control else if (hovered) p.hover else Color.Transparent)
        .border(1.dp, if (focused) p.accent else Color.Transparent, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 3.dp)) {
        if (value.isEmpty()) T(placeholder, size = size, color = p.textTertiary)
        BasicTextField(value, { onChange(it.replace("\n", " ")) }, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused; app?.textFocus = it.isFocused },
            maxLines = 2, textStyle = TextStyle(color = color, fontSize = size, fontWeight = weight), cursorBrush = SolidColor(p.text))
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, focus: FocusRequester? = null, onKey: (KeyEvent) -> Boolean = { false }) {
    val p = LocalPalette.current
    val app = LocalAppState.current
    Row(modifier.height(32.dp).background(if (p.dark) Color(0xFF1F1F1F) else Color.White, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Search, null, Modifier.size(14.dp), tint = p.textSecondary)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) T(placeholder, size = 13.sp, color = p.textTertiary)
            BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 13.sp), cursorBrush = SolidColor(p.text),
                modifier = Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                    .onPreviewKeyEvent { it.type == KeyEventType.KeyDown && onKey(it) }.onFocusChanged { app?.textFocus = it.isFocused })
        }
        if (value.isNotEmpty()) IconBtn(Icons.Outlined.Close, S.close, { onChange("") }, width = 22.dp, height = 22.dp, iconSize = 11.dp)
    }
}

/** 捷徑: the list, the editor (steps or the raw JSON), the action reference, accounts, permissions and the assistant. */
@Composable
fun FlowsDialog(s: AppState) {
    val p = LocalPalette.current
    LaunchedEffect(Unit) { FlowStore.reload() }
    val all = FlowStore.all()
    var selectedId by remember { mutableStateOf(s.flowsInitial?.takeIf { id -> all.any { it.id == id } } ?: all.firstOrNull()?.id) }
    val selected = all.firstOrNull { it.id == selectedId }
    var draft by remember(selectedId, FlowStore.mine) { mutableStateOf(selectedId?.let { s.flowDrafts[it] } ?: selected) }
    var tab by remember { mutableStateOf(0) }
    var jsonText by remember(selectedId, tab) { mutableStateOf(draft?.toJson() ?: "") }
    var message by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val undo = remember(selectedId) { mutableStateListOf<Flow>() }
    val redo = remember(selectedId) { mutableStateListOf<Flow>() }
    var lastEdit by remember(selectedId) { mutableStateOf(0L) }

    fun put(f: Flow) { draft = f; s.flowDrafts[f.id] = f }
    /** An edit in the step editor: kept in AppState so closing the dialog (or running) loses nothing. */
    fun edit(f: Flow) {
        val before = draft
        val now = System.currentTimeMillis()
        // Typing is one undo step, not one per letter; anything that adds, removes or moves a step always is.
        if (before != null && (undo.isEmpty() || now - lastEdit > 900 || before.steps.size != f.steps.size)) { undo += before; if (undo.size > 100) undo.removeAt(0) }
        lastEdit = now; redo.clear(); message = null; put(f)
    }
    fun undoEdit() { undo.removeLastOrNull()?.let { b -> draft?.let { redo += it }; lastEdit = 0; put(b) } }
    fun redoEdit() { redo.removeLastOrNull()?.let { n -> draft?.let { undo += it }; lastEdit = 0; put(n) } }
    fun parsed(): Result<Flow> { val d = draft!!; return runCatching { Flow.fromJson(d.id, jsonText).copy(builtIn = d.builtIn) } }
    fun current(): Flow? = draft?.let { d -> if (tab == 1) parsed().onFailure { message = it.message }.getOrNull() else d }
    val close = {
        // The JSON tab's text, when it parses and differs from what's saved, becomes the draft.
        draft?.let { d -> if (tab == 1 && jsonText != d.toJson()) parsed().onSuccess { edit(it) } }
        s.flowsOpen = false
    }
    // The dialog closes to show the run; the edits stay in s.flowDrafts and "Back to editor" reopens them.
    fun run(f: Flow, dry: Boolean) {
        close(); s.flowsInitial = f.id
        s.runFlow(f, dryRun = dry)
        s.flowRun?.takeIf { it.flow === f }?.editId = f.id
    }
    fun save() { val d = draft ?: return; current()?.let { f -> val saved = FlowStore.save(f); s.flowDrafts.remove(d.id); s.flowDrafts.remove(saved.id); selectedId = saved.id; message = S.saved } }

    DisposableEffect(Unit) { onDispose { s.dialogKeys = null; s.keyCapture = null } }
    SideEffect {
        s.dialogKeys = { e ->
            when {
                !e.isCtrlPressed || e.isAltPressed -> false
                e.key == Key.S -> { save(); true }
                e.key == Key.Enter || e.key == Key.NumPadEnter -> { current()?.let { run(it, e.isShiftPressed) }; true }
                s.textFocus -> false // a text box undoes its own typing
                e.key == Key.Z && !e.isShiftPressed -> { undoEdit(); true }
                e.key == Key.Y || (e.key == Key.Z && e.isShiftPressed) -> { redoEdit(); true }
                else -> false
            }
        }
    }

    val shape = RoundedCornerShape(10.dp)
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).pointerInput(Unit) { detectTapGestures2 { close() } }, contentAlignment = Alignment.Center) {
        Row(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f).widthIn(max = 1320.dp).softShadow(shape, 18.dp).clip(shape).background(p.solid, shape)
            .border(1.dp, p.controlStroke, shape).pointerInput(Unit) { detectTapGestures2 { } }) {
            // ------------------------------------------------ list
            Column(Modifier.width(300.dp).fillMaxHeight().background(if (p.dark) Color(0xFF242424) else Color(0xFFF0F0F0)).padding(12.dp)) {
                Row(Modifier.padding(start = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(S.flows, Modifier.weight(1f), size = 20.sp, weight = FontWeight.SemiBold)
                    IconBtn(Icons.Outlined.FileOpen, S.flowImport, {
                        val d = java.awt.FileDialog(null as java.awt.Frame?, S.flowImport, java.awt.FileDialog.LOAD).apply { file = "*.fkflow.json;*.json"; isVisible = true }
                        d.file?.let { name -> runCatching { FlowStore.importFile(File(d.directory, name)) }.onSuccess { selectedId = it.id; message = null }.onFailure { message = it.message } }
                    }, width = 32.dp, height = 32.dp)
                    IconBtn(Icons.Outlined.Add, S.flowNew, {
                        val f = FlowStore.save(Flow("", tr("New shortcut", "新捷徑"), steps = listOf(FlowStep("files.selected"))))
                        query = ""; selectedId = f.id; tab = 0
                    }, width = 32.dp, height = 32.dp, iconSize = 18.dp, tint = p.accentText)
                }
                SearchField(query, { query = it }, tr("Search shortcuts", "搜尋捷徑"), Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                val scroll = rememberScrollState()
                // Opened on a shortcut further down: bring its row into view.
                val seen = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { seen.bringIntoView() } }
                Column(Modifier.weight(1f).verticalScroll(scroll)) {
                    val q = query.trim()
                    fun hit(f: Flow) = q.isEmpty() || f.name.contains(q, true) || f.description.contains(q, true)
                    @Composable fun row(f: Flow) = key(f.id) {
                        Box(if (f.id == selectedId) Modifier.bringIntoViewRequester(seen) else Modifier) { FlowRow(f, f.id == selectedId, f.id in s.flowDrafts, onClick = { selectedId = f.id; message = null }, onRun = { run(s.flowDrafts[f.id] ?: f, false) }) }
                    }
                    val mine = FlowStore.mine.filter(::hit)
                    val samples = FlowStore.samples().filter(::hit)
                    if (mine.isNotEmpty()) { GroupTitle(S.flowMine); mine.forEach { row(it) } }
                    samples.groupBy { sampleGroup(it.id) }.toList().sortedBy { it.first.ordinal }.forEach { (g, list) -> GroupTitle(g.text); list.forEach { row(it) } }
                    if (mine.isEmpty() && samples.isEmpty()) T(tr("No shortcut matches", "沒有符合的捷徑"), Modifier.padding(8.dp), size = 12.sp, color = p.textSecondary)
                    FlowStore.errors.forEach { T(it, Modifier.padding(6.dp), size = 11.sp, color = p.danger, maxLines = 3) }
                }
                Hover(Modifier.fillMaxWidth().height(30.dp), onClick = {
                    val d = java.awt.FileDialog(null as java.awt.Frame?, S.flowSpec, java.awt.FileDialog.SAVE).apply { file = "fileskmp-shortcut-v1.md"; isVisible = true }
                    d.file?.let { name -> File(d.directory, name).writeText(FlowActions.specMarkdown(), Charsets.UTF_8); message = S.saved + " " + name }
                }) { T(S.flowSpec, Modifier.align(Alignment.CenterStart).padding(horizontal = 8.dp), size = 12.sp, color = p.accentText) }
            }
            // ------------------------------------------------ editor
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp)) {
                val d = draft
                if (d == null) { T(S.flowNone, color = p.textSecondary); return@Column }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconPicker(d) { edit(d.copy(icon = it)) }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        InlineField(d.name, { edit(d.copy(name = it)) }, 19.sp, p.text, FontWeight.SemiBold, S.flowName, Modifier.fillMaxWidth())
                        InlineField(d.description, { edit(d.copy(description = it)) }, 12.sp, p.textSecondary, FontWeight.Normal, tr("Add a description", "加上說明"), Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.width(8.dp))
                    IconBtn(Icons.Outlined.Undo, tr("Undo", "復原") + " (Ctrl+Z)", { undoEdit() }, enabled = undo.isNotEmpty(), width = 32.dp, height = 32.dp)
                    IconBtn(Icons.Outlined.Redo, tr("Redo", "取消復原") + " (Ctrl+Y)", { redoEdit() }, enabled = redo.isNotEmpty(), width = 32.dp, height = 32.dp)
                    IconBtn(Icons.Outlined.Close, S.close, close, width = 32.dp, height = 32.dp)
                }
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(S.flowEdit, "JSON", S.flowReference, S.flowAccounts, S.flowPermissions, S.aiTab).forEachIndexed { i, label ->
                        Column(Modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.CenterHorizontally) {
                            Hover(Modifier.height(30.dp), onClick = {
                                if (tab == 1 && i != 1) parsed().onSuccess { if (jsonText != d.toJson()) edit(it); message = null }.onFailure { message = it.message }
                                tab = i
                            }) { T(label, Modifier.align(Alignment.Center).padding(horizontal = 12.dp), size = 13.sp, color = if (tab == i) p.text else p.textSecondary, weight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal) }
                            Box(Modifier.width(18.dp).height(3.dp).background(if (tab == i) p.accent else Color.Transparent, RoundedCornerShape(2.dp)))
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        0 -> key(d.id) { FlowEditor(s, d) { edit(it) } }
                        1 -> MultiField(jsonText, { jsonText = it }, Modifier.fillMaxSize().verticalScroll(rememberScrollState()), mono = true)
                        2 -> ActionReference()
                        3 -> AccountsPanel()
                        4 -> PermissionsPanel()
                        else -> AiPanel(s) { id -> selectedId = id; tab = 0; message = null }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogButton("▶  " + S.flowRun, primary = true) { current()?.let { run(it, false) } }
                    DialogButton(S.flowDryRun, primary = false) { current()?.let { run(it, true) } }
                    val changed = d.id in s.flowDrafts
                    if (changed || d.builtIn) DialogButton(if (d.builtIn) S.flowSaveCopy else S.flowSave, primary = false) { save() }
                    if (changed) DialogButton(S.flowDiscard, primary = false) {
                        s.flowDrafts.remove(d.id); undo.clear(); redo.clear(); draft = selected; jsonText = selected?.toJson() ?: ""; message = null
                    }
                    T(message ?: if (changed) S.flowUnsaved else "", Modifier.weight(1f), size = 12.sp,
                        color = if (message == null || message?.startsWith(S.saved) == true) p.textSecondary else p.danger, maxLines = 2)
                    IconBtn(Icons.Outlined.FileUpload, S.flowExport, {
                        current()?.let { f ->
                            val dlg = java.awt.FileDialog(null as java.awt.Frame?, S.flowExport, java.awt.FileDialog.SAVE).apply { file = f.name.replace(Regex("[<>:\"/\\\\|?*]"), "_") + ".fkflow.json"; isVisible = true }
                            dlg.file?.let { name -> File(dlg.directory, name).writeText(f.toJson(), Charsets.UTF_8); message = S.saved + " " + name }
                        }
                    }, width = 32.dp, height = 32.dp)
                    if (!d.builtIn) {
                        // Deleting takes two clicks: the first turns the button into the question.
                        var sure by remember(d.id) { mutableStateOf(false) }
                        LaunchedEffect(sure) { if (sure) { kotlinx.coroutines.delay(4000); sure = false } }
                        if (sure) DialogButton(tr("Delete it?", "確定刪除？"), primary = true) { FlowStore.delete(d); s.flowDrafts.remove(d.id); selectedId = FlowStore.all().firstOrNull()?.id }
                        else IconBtn(Icons.Outlined.Delete, S.remove, { sure = true }, width = 32.dp, height = 32.dp, tint = p.danger)
                    }
                }
            }
        }
    }
}

/** One shortcut in the list: a click opens it, a double click or the round button runs it. */
@Composable
private fun FlowRow(f: Flow, selected: Boolean, changed: Boolean, onClick: () -> Unit, onRun: () -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    var last by remember { mutableStateOf(0L) }
    Hover(Modifier.fillMaxWidth().padding(vertical = 1.dp).hoverable(src), selected = selected, shape = RoundedCornerShape(6.dp), onClick = {
        val now = System.currentTimeMillis()
        if (now - last < 400) onRun() else onClick()
        last = now
    }) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowTile(f, 28.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                T(f.name + if (changed) " •" else "", size = 13.sp, maxLines = 1)
                if (f.description.isNotBlank()) T(f.description, size = 11.sp, color = p.textTertiary, maxLines = 1)
            }
            if (hovered) IconBtn(Icons.Outlined.PlayArrow, S.flowRun, onRun, width = 28.dp, height = 28.dp, iconSize = 18.dp, tint = p.accentText)
            else if (f.hotkey.isNotBlank()) T(f.hotkey, size = 10.sp, color = p.textTertiary)
        }
    }
}

@Composable
private fun IconPicker(f: Flow, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable { open = true }.pointerHoverIcon(PointerIcon.Hand)) { FlowTile(f, 44.dp) }
        Flyout(open, { open = false }) {
            flowIcons.chunked(5).forEach { line ->
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    line.forEach { n -> Hover(Modifier.size(38.dp), selected = n == f.icon, onClick = { open = false; onPick(n) }) { Icon(flowIcon(n), n, Modifier.size(20.dp).align(Alignment.Center), tint = LocalPalette.current.text) } }
                }
            }
        }
    }
}

@Composable
private fun FlowEditor(s: AppState, f: Flow, onChange: (Flow) -> Unit) {
    val p = LocalPalette.current
    var more by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // What it works on, its key and its questions: one line until it is opened.
        Column(Modifier.fillMaxWidth().background(p.card, RoundedCornerShape(8.dp)).border(1.dp, p.cardStroke, RoundedCornerShape(8.dp))) {
            Hover(Modifier.fillMaxWidth().height(36.dp), onClick = { more = !more }, shape = RoundedCornerShape(8.dp)) {
                Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Tune, null, Modifier.size(15.dp), tint = p.textSecondary)
                    Spacer(Modifier.width(10.dp))
                    T(S.flowAccepts + tr(": ", "：") + f.accepts.joinToString(tr(", ", "、")) { acceptLabel(it) } + "     " + S.flowHotkey + tr(": ", "：") + f.hotkey.ifBlank { tr("none", "無") } +
                        "     " + tr("Questions: ", "執行前詢問：") + f.params.size, Modifier.weight(1f), size = 12.sp, color = p.textSecondary, maxLines = 1)
                    Chevron(more)
                }
            }
            AnimatedVisibility(more) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(S.flowAccepts, Modifier.width(90.dp), size = 13.sp)
                        listOf("files", "folder", "text", "none").forEach { a ->
                            FlowCheck(a in f.accepts, acceptLabel(a)) { onChange(f.copy(accepts = if (a in f.accepts) f.accepts - a else f.accepts + a)) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(S.flowHotkey, Modifier.width(90.dp), size = 13.sp)
                        // Click and press the keys; no spelling to remember.
                        var recording by remember { mutableStateOf(false) }
                        DialogButton(if (recording) tr("Press keys… (Esc cancels)", "請按下按鍵…（Esc 取消）") else f.hotkey.ifBlank { tr("Set a key…", "設定按鍵…") }, primary = recording) {
                            recording = true
                            s.keyCapture = { spec -> recording = false; if (spec != null) onChange(f.copy(hotkey = spec)) }
                        }
                        if (f.hotkey.isNotBlank()) IconBtn(Icons.Outlined.Close, S.remove, { onChange(f.copy(hotkey = "")) }, width = 28.dp, height = 28.dp, iconSize = 13.dp)
                    }
                    T(S.flowParams, size = 13.sp)
                    f.params.forEachIndexed { i, prm ->
                        fun set(n: FlowParam) = onChange(f.copy(params = f.params.toMutableList().also { it[i] = n }))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlainField(prm.id, { v -> set(FlowParam(v, prm.label, prm.type, prm.default)) }, Modifier.width(90.dp), placeholder = "id")
                            PlainField(prm.label, { v -> set(FlowParam(prm.id, v, prm.type, prm.default)) }, Modifier.width(160.dp), placeholder = S.flowLabel)
                            ChoiceBox(prm.type, listOf("text" to tr("Text", "文字"), "folder" to tr("Folder", "資料夾"), "path" to tr("Path", "路徑")), Modifier.width(90.dp)) { set(FlowParam(prm.id, prm.label, it, prm.default)) }
                            // Defaults may use tokens like {clipboard} or {date:…} (not variables: nothing has run yet).
                            TokenField(prm.default, { v -> set(FlowParam(prm.id, prm.label, prm.type, v)) }, Modifier.weight(1f), placeholder = S.flowDefault)
                            IconBtn(Icons.Outlined.Close, S.remove, { onChange(f.copy(params = f.params.filterIndexed { j, _ -> j != i })) }, width = 28.dp, height = 26.dp, iconSize = 13.dp)
                        }
                    }
                    Hover(Modifier.height(28.dp), onClick = { onChange(f.copy(params = f.params + FlowParam("p${f.params.size + 1}", "", "text", ""))) }) {
                        T("+ " + S.flowAddParam, Modifier.align(Alignment.CenterStart).padding(horizontal = 6.dp), size = 12.sp, color = p.accentText)
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        val start = FlowActions.startType(f.accepts)
        CompositionLocalProvider(LocalFlowFields provides FlowFieldContext(f.params.map { it.id }.filter { it.isNotBlank() }, emptyList())) {
            StepList(f.steps, 0, start, start, emptyList()) { onChange(f.copy(steps = it)) }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun Chevron(open: Boolean) {
    val turn by animateFloatAsState(if (open) 180f else 0f)
    Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp).rotate(turn), tint = LocalPalette.current.textSecondary)
}

/**
 * The steps of a shortcut (or inside "each" / "if"). Every step has a key of its own here, so an open card stays
 * open, and a dragged one keeps following the mouse, when the order changes.
 */
@Composable
private fun StepList(steps: List<FlowStep>, depth: Int, start: VType, shortcutType: VType, varsBefore: List<String>, onChange: (List<FlowStep>) -> Unit) {
    val p = LocalPalette.current
    val types = remember(steps, start, shortcutType) { FlowActions.typeFlow(steps, start, shortcutType) }
    val next = remember { intArrayOf(0) }
    val keys = remember { mutableStateListOf<Int>() }
    val opened = remember { mutableStateMapOf<Int, Boolean>() }
    val heights = remember { mutableStateMapOf<Int, Int>() }
    // Steps that came or went without this list's doing (undo, the JSON tab): the keys follow by position.
    while (keys.size < steps.size) keys += next[0]++
    while (keys.size > steps.size) keys.removeAt(keys.size - 1)
    var dragKey by remember { mutableStateOf<Int?>(null) }
    var dragY by remember { mutableStateOf(0f) }
    val latest by rememberUpdatedState(steps)
    val change by rememberUpdatedState(onChange)

    /** Where the dragged card would land: past every card whose middle it has crossed. */
    fun target(): Int {
        val from = keys.indexOf(dragKey); if (from < 0) return -1
        var to = from; var passed = 0f
        if (dragY > 0) while (to < keys.size - 1) { val h = (heights[keys[to + 1]] ?: 0).toFloat(); if (dragY < passed + h / 2) break; passed += h; to++ }
        else while (to > 0) { val h = (heights[keys[to - 1]] ?: 0).toFloat(); if (-dragY < passed + h / 2) break; passed += h; to-- }
        return to
    }
    fun drop() {
        val from = keys.indexOf(dragKey); val to = target()
        if (from >= 0 && to >= 0 && from != to) { keys.add(to, keys.removeAt(from)); change(latest.toMutableList().also { it.add(to, it.removeAt(from)) }) }
        dragKey = null; dragY = 0f
    }
    fun insert(at: Int, st: FlowStep, open: Boolean) { val k = next[0]++; keys.add(at, k); opened[k] = open; onChange(steps.toMutableList().also { it.add(at, st) }) }

    val from = keys.indexOf(dragKey)
    val to = if (dragKey != null) target() else -1
    Column {
        steps.forEachIndexed { i, st ->
            val k = keys[i]
            key(k) {
                // Variables this step can use: those set before it (here and in the steps around this list).
                val here = (varsBefore + FlowTokens.varsSetBy(steps.take(i))).distinct()
                val dragged = k == dragKey
                val shift = if (dragged || to < 0) 0 else if (i in (from + 1)..to) -(heights[dragKey] ?: 0) else if (i in to until from) (heights[dragKey] ?: 0) else 0
                // Cards make room with a small spring; after the drop they are in place at once.
                val moved by animateFloatAsState(shift.toFloat(), if (dragKey == null) androidx.compose.animation.core.snap() else spring(stiffness = Spring.StiffnessMediumLow))
                Column(Modifier.fillMaxWidth().zIndex(if (dragged) 1f else 0f).graphicsLayer { translationY = if (dragged) dragY else moved; if (dragged) { scaleX = 1.01f; scaleY = 1.01f } }
                    .onSizeChanged { heights[k] = it.height }) {
                    val handle = Modifier.pointerHoverIcon(PointerIcon.Hand).pointerInput(k) {
                        detectVerticalDragGestures(onDragStart = { dragKey = k; dragY = 0f }, onDragEnd = { drop() }, onDragCancel = { dragKey = null; dragY = 0f }) { c, dy -> c.consume(); dragY += dy }
                    }
                    StepCard(st, i, types.getOrNull(i), depth, shortcutType, here, opened[k] == true, dragged, handle,
                        onOpen = { opened[k] = opened[k] != true },
                        onChange = { n -> onChange(steps.toMutableList().also { it[i] = n }) },
                        onCopy = { insert(i + 1, st, false) },
                        onDelete = { keys.removeAt(i); onChange(steps.filterIndexed { j, _ -> j != i }) })
                    if (i < steps.size - 1) Between(types.getOrNull(i)?.outgoing) { insert(i + 1, FlowStep(it.id), true) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        AddStepMenu(types.lastOrNull()?.outgoing ?: start) { insert(steps.size, FlowStep(it.id), true) }
        if (steps.isEmpty() && depth == 0) T(tr("Add the first step to begin.", "加入第一個步驟就能開始。"), Modifier.padding(8.dp), size = 12.sp, color = p.textTertiary)
    }
}

/** The joint between two steps: what is handed on, and a button to put a step in between. */
@Composable
private fun Between(type: VType?, add: (FlowAction) -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(22.dp).hoverable(src)) {
        Row(Modifier.fillMaxHeight().padding(start = 34.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(2.dp).fillMaxHeight().background(p.controlStroke))
            if (hovered || open) {
                Spacer(Modifier.width(8.dp))
                Row(Modifier.clip(RoundedCornerShape(9.dp)).background(p.accent.copy(alpha = 0.14f)).clickable { open = true }.padding(horizontal = 8.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Add, null, Modifier.size(12.dp), tint = p.accentText); T(tr(" Insert a step", " 插入步驟"), size = 11.sp, color = p.accentText)
                }
            } else if (type != null) T("   " + type.label, size = 10.sp, color = p.textTertiary)
        }
        ActionPicker(open, type ?: VType.Anything, { open = false }, add)
    }
}

@Composable
private fun AddStepMenu(type: VType, add: (FlowAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val p = LocalPalette.current
    Box {
        Hover(Modifier.fillMaxWidth().height(40.dp).border(1.dp, p.controlStroke, RoundedCornerShape(8.dp)), onClick = { open = true }, shape = RoundedCornerShape(8.dp)) {
            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Add, null, Modifier.size(16.dp), tint = p.accentText); Spacer(Modifier.width(6.dp)); T(S.flowAddStep, size = 13.sp, color = p.accentText)
            }
        }
        ActionPicker(open, type, { open = false }, add)
    }
}

/** Every action, those that can use the values at this place first. Typing searches; ↑ ↓ and Enter pick. */
@Composable
private fun ActionPicker(open: Boolean, type: VType, onDismiss: () -> Unit, add: (FlowAction) -> Unit) = Flyout(open, onDismiss) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf(0) }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    val shown = remember(query, type) {
        val q = query.trim().lowercase()
        val hits = FlowActions.all.filter { q.isEmpty() || it.id.contains(q) || it.zh.lowercase().contains(q) || it.en.lowercase().contains(q) || it.descZh.contains(q) || it.descEn.lowercase().contains(q) }
        // A match in the name comes before one in the description, then what fits here, then the usual order.
        hits.sortedWith(compareBy({ if (q.isEmpty() || it.label.lowercase().contains(q)) 0 else 1 }, { if (type != VType.None && type != VType.Anything && it.input == type) 0 else 1 }))
    }
    if (sel >= shown.size) sel = 0
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(sel, query) { if (shown.isNotEmpty()) list.scrollToItem((sel - 3).coerceAtLeast(0)) }
    fun pick(a: FlowAction) { onDismiss(); add(a) }
    SearchField(query, { query = it; sel = 0 }, S.flowSearchActions, Modifier.width(460.dp).padding(8.dp), focus) { e ->
        when (e.key) {
            Key.DirectionDown -> { if (shown.isNotEmpty()) sel = (sel + 1) % shown.size; true }
            Key.DirectionUp -> { if (shown.isNotEmpty()) sel = (sel - 1 + shown.size) % shown.size; true }
            Key.Enter, Key.NumPadEnter -> { shown.getOrNull(sel)?.let(::pick); true }
            Key.Escape -> { onDismiss(); true }
            else -> false
        }
    }
    LazyColumn(Modifier.width(460.dp).height(420.dp), state = list) {
        itemsIndexed(shown, key = { _, a -> a.id }) { i, a ->
            Hover(Modifier.fillMaxWidth(), onClick = { pick(a) }, selected = i == sel) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlyphTile(categoryIcon(a.category), categoryColors(a.category), 26.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        T(a.label, size = 13.sp, maxLines = 1)
                        T(a.description, size = 11.sp, color = p.textTertiary, maxLines = 1)
                    }
                    Spacer(Modifier.width(8.dp)); IoChip(a.ioLabel)
                }
            }
        }
    }
}

@Composable
private fun StepCard(st: FlowStep, index: Int, type: FlowActions.StepType?, depth: Int, shortcutType: VType, vars: List<String>, open: Boolean, dragged: Boolean, handle: Modifier,
                     onOpen: () -> Unit, onChange: (FlowStep) -> Unit, onCopy: () -> Unit, onDelete: () -> Unit) {
    val p = LocalPalette.current
    val a = FlowActions.byId[st.action]
    val warn = type?.warning
    val outer = LocalFlowFields.current
    val shape = RoundedCornerShape(8.dp)
    val src = remember { MutableInteractionSource() }
    val hovered by src.collectIsHoveredAsState()
    CompositionLocalProvider(LocalFlowFields provides FlowFieldContext(outer.params, vars)) {
        Column(Modifier.fillMaxWidth().then(if (dragged) Modifier.softShadow(shape, 12.dp).background(p.solid, shape) else Modifier).background(p.card, shape)
            .border(1.dp, if (a == null || warn != null) p.danger else if (dragged || open) p.accent.copy(alpha = 0.55f) else p.cardStroke, shape).hoverable(src)) {
            Row(Modifier.fillMaxWidth().clip(shape).background(if (hovered && !dragged) p.hover else Color.Transparent).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onOpen).padding(start = 2.dp, end = 8.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(handle.size(20.dp, 30.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.DragIndicator, tr("Drag to move", "拖曳以調整順序"), Modifier.size(15.dp).alpha(if (hovered || dragged) 1f else 0.35f), tint = p.textSecondary) }
                Row(Modifier.weight(1f).alpha(if (st.enabled) 1f else 0.45f), verticalAlignment = Alignment.CenterVertically) {
                    GlyphTile(if (a == null) Icons.Outlined.QuestionMark else categoryIcon(a.category), categoryColors(a?.category ?: ""), 28.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        T("${index + 1}. " + (a?.label ?: st.action) + if (st.enabled) "" else tr("  (off)", "（已停用）"), size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
                        val sum = if (a == null) S.flowUnknown else warn?.let { "⚠ $it" } ?: stepSummary(st, a).ifEmpty { a.description }
                        T(sum, size = 11.sp, color = if (a == null || warn != null) p.danger else p.textSecondary, maxLines = 1)
                    }
                }
                if (hovered) {
                    IconBtn(if (st.enabled) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, if (st.enabled) tr("Skip this step", "停用此步驟") else tr("Use this step", "啟用此步驟"),
                        { onChange(st.with(enabled = !st.enabled)) }, width = 28.dp, height = 28.dp, iconSize = 14.dp)
                    IconBtn(Icons.Outlined.ContentCopy, tr("Duplicate", "再製"), onCopy, width = 28.dp, height = 28.dp, iconSize = 13.dp)
                    IconBtn(Icons.Outlined.Delete, S.remove, onDelete, width = 28.dp, height = 28.dp, iconSize = 14.dp)
                }
                Spacer(Modifier.width(4.dp)); Chevron(open)
            }
            if (a != null) AnimatedVisibility(open) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(a.description, Modifier.weight(1f), size = 12.sp, color = p.textSecondary, maxLines = 4)
                        // What this step really gets and leaves here (following the steps before it).
                        if (type != null) { Spacer(Modifier.width(12.dp)); IoChip((if (a.input == VType.None) VType.None.label else type.incoming.label) + "  →  " + type.outgoing.label, warn != null) }
                    }
                    a.args.forEach { g -> StepArg(st, a, g, type, depth, shortcutType, vars, onChange) }
                    // Where the step's values come from and where its result also goes.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (a.input != VType.None || st.input.isNotEmpty()) {
                            T(S.flowInputFrom, Modifier.width(150.dp), size = 12.sp, color = p.textSecondary)
                            val sources = listOf("" to inputLabel(""), "nothing" to inputLabel("nothing"), "shortcut" to inputLabel("shortcut") + " (" + shortcutType.label + ")") +
                                (vars + listOfNotNull(st.input.removePrefix("var:").takeIf { st.input.startsWith("var:") })).distinct().map { "var:$it" to inputLabel("var:$it") }
                            ChoiceBox(st.input, sources, Modifier.width(220.dp)) { onChange(st.with(input = it)) }
                            T(S.flowSaveAs, size = 12.sp, color = p.textSecondary)
                        } else T(S.flowSaveAs, Modifier.width(150.dp), size = 12.sp, color = p.textSecondary)
                        PlainField(st.saveAs, { onChange(st.with(saveAs = it.filter { c -> c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' })) }, Modifier.width(140.dp), placeholder = "{var.…}")
                    }
                    if (st.saveAs.isNotBlank()) T(tr("Later steps can use {var.${st.saveAs}}", "之後的步驟可以用 {var.${st.saveAs}}"), Modifier.padding(start = 158.dp), size = 11.sp, color = p.textTertiary)
                }
            }
        }
    }
}

@Composable
private fun StepArg(st: FlowStep, a: FlowAction, g: ArgSpec, type: FlowActions.StepType?, depth: Int, shortcutType: VType, vars: List<String>, onChange: (FlowStep) -> Unit) {
    val p = LocalPalette.current
    fun set(v: Any?) = onChange(st.with(args = st.args + (g.id to v)))
    val cur = st.args[g.id] ?: g.default
    if (g.type == "steps") {
        @Suppress("UNCHECKED_CAST") val inner = (cur as? List<FlowStep>).orEmpty()
        T(g.label, size = 12.sp, weight = FontWeight.SemiBold)
        Box(Modifier.background(p.accent.copy(alpha = 0.05f), RoundedCornerShape(8.dp)).padding(10.dp)) {
            StepList(inner, depth + 1, type?.incoming ?: VType.Anything, shortcutType, vars + FlowTokens.insideOf[st.action].orEmpty()) { set(it) }
        }
        return
    }
    Row(verticalAlignment = if (g.type == "multiline") Alignment.Top else Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        T(g.label, Modifier.width(150.dp), size = 12.sp, color = p.textSecondary, maxLines = 2)
        when (g.type) {
            "bool" -> { val on = cur == true || cur.toString() == "true"; Switch(on) { set(it) } }
            "multiline" -> TokenField(cur.toString(), { set(it) }, Modifier.weight(1f), multiline = true, mono = st.action == "shell.run")
            "query" -> TokenField(cur.toString(), { set(it) }, Modifier.weight(1f), search = true)
            // A few choices are buttons side by side; more are a list. A token typed in the JSON tab is kept as it is.
            "choice" -> if (g.choices.size <= 4 && cur.toString() in g.choices) Row(Modifier.background(p.control, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp)).padding(2.dp)) {
                g.choices.forEach { c ->
                    val on = c == cur.toString()
                    Hover(Modifier.height(26.dp), onClick = { set(c) }, selected = on, selectedColor = p.accent.copy(alpha = 0.2f)) { T(choiceLabel(c), Modifier.align(Alignment.Center).padding(horizontal = 12.dp), size = 12.sp, color = if (on) p.accentText else p.text) }
                }
            } else ChoiceBox(cur.toString(), g.choices.map { it to choiceLabel(it) }) { set(it) }
            "number" -> PlainField(cur.toString(), { v -> set(v.toLongOrNull() ?: v) }, Modifier.width(100.dp))
            "flow" -> ChoiceBox(cur.toString(), FlowStore.all().map { it.id to it.name }, Modifier.weight(1f)) { set(it) }
            "app" -> AppField(cur.toString(), { set(it) }, onOption = { opt ->
                val old = (st.args["args"] ?: a.args.firstOrNull { it.id == "args" }?.default ?: "").toString()
                onChange(st.with(args = st.args + ("app" to cur.toString()) + ("args" to (if (old.isBlank() || old == "{input}") opt else "$old $opt"))))
            }, Modifier.weight(1f))
            else -> TokenField(cur.toString(), { set(it) }, Modifier.weight(1f))
        }
        if (g.type == "folder") IconBtn(Icons.Outlined.FolderOpen, tr("Choose a folder", "選擇資料夾"), { chooseFolder(cur.toString())?.let { set(it) } }, width = 30.dp, height = 30.dp, iconSize = 15.dp)
    }
}

/** Windows' folder question, starting at [start] when it is a real folder. */
internal fun chooseFolder(start: String): String? {
    val ch = javax.swing.JFileChooser(File(Fs.expandEnv(start)).takeIf { it.isDirectory }).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = S.chooseFolder }
    return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile.path else null
}
