package app.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where a menu of [size] opened at the pointer [at] goes in a window of [window], keeping [margin] from the edges.
 * Each axis, in order: after the pointer (down / right) when it fits there; else before it (up / left, the
 * menu's far edge at the pointer) when it fits there; else as close to the pointer as the window allows. The
 * menu is never taller than the window minus the margins (it scrolls instead), so the last case always fits.
 */
internal fun menuPlacement(at: IntOffset, size: IntSize, window: IntSize, margin: Int): IntOffset {
    fun axis(p: Int, len: Int, room: Int): Int = when {
        p + len <= room - margin -> p
        p - len >= margin -> p - len
        else -> (room - margin - len).coerceAtMost(p).coerceAtLeast(margin.coerceAtMost((room - len).coerceAtLeast(0)))
    }
    return IntOffset(axis(at.x, size.width, window.width), axis(at.y, size.height, window.height))
}

/** The space a menu may use in a window of [windowHeight] px: everything but the margins. */
internal fun menuMaxHeight(windowHeight: Int, margin: Int): Int = (windowHeight - 2 * margin).coerceAtLeast(margin * 4)

/**
 * Places the menu once. Its top then stays where it is while Windows' entries arrive or a submenu opens, so nothing
 * moves under the pointer; what no longer fits below scrolls.
 */
private class MenuPosition(val at: IntOffset, val margin: Int, val onPlaced: (IntSize, Int) -> Unit) : PopupPositionProvider {
    private var top: Int? = null
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val fit = menuPlacement(at, popupContentSize, windowSize, margin)
        val y = top?.takeIf { it < windowSize.height - margin } ?: fit.y.also { top = it }
        onPlaced(windowSize, y)
        return IntOffset(fit.x, y)
    }
}

/**
 * The right-click menu. A submenu ("Show more options", "Send to") opens in place of the list, with
 * a back row, the way Windows 11 swaps in its classic menu. Entries with a [MenuEntry.loader] show
 * "Loading…" until Windows answers.
 */
@Composable
fun ContextMenuPopup(req: MenuRequest, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    PopupKeys()
    val stack = remember(req) { mutableStateListOf<MenuEntry>() }
    // Loaded once per menu, here rather than in the list: opening a submenu and coming back keeps
    // what Windows answered (the items still belong to that one menu, so they can still run).
    val loaded = remember(req) { mutableStateMapOf<MenuEntry, List<MenuEntry>>() }
    LaunchedEffect(req) {
        req.entries.filter { it.loader != null }.forEach { e ->
            launch {
                loaded[e] = runCatching { withContext(Dispatchers.IO) { e.loader!!() } }.getOrElse { ex ->
                    ErrorLog.record(ex, "menu: loading entries")
                    listOf(MenuEntry(tr("Windows menu unavailable", "無法讀取 Windows 選單"), enabled = false, separatorBefore = true))
                }
            }
        }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val margin = with(density) { 8.dp.roundToPx() }
    // The window's height, as the popup reports it: the menu may use all of it (minus margins) and scrolls beyond.
    var room by remember(req) { mutableStateOf<Int?>(null) }
    val maxHeight = room?.let { with(density) { it.toDp() } } ?: 620.dp
    // Keyboard: arrows move, Enter runs, Right / Left enter and leave a submenu.
    var cursor by remember(req) { mutableStateOf<MenuEntry?>(null) }
    fun rows(list: List<MenuEntry>): List<MenuEntry> = list.flatMap { if (it.loader != null) loaded[it]?.let(::rows).orEmpty() else listOf(it) }
    fun choose(e: MenuEntry) { if (e.children.isNotEmpty()) { stack.add(e); cursor = null } else { onDismiss(); e.action() } }
    fun back() { if (stack.isNotEmpty()) { cursor = stack.removeAt(stack.size - 1) } }
    fun key(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        val list = rows(stack.lastOrNull()?.children ?: req.entries).filter { it.enabled }
        val quick = list.filter { it.quick }; val rest = list.filter { !it.quick }
        val c = cursor
        when (e.key) {
            Key.DirectionDown -> cursor = if (c == null || c.quick) rest.firstOrNull() ?: c else rest.getOrNull(rest.indexOf(c) + 1) ?: quick.firstOrNull() ?: rest.firstOrNull()
            Key.DirectionUp -> cursor = if (c == null || c.quick) rest.lastOrNull() ?: c else rest.getOrNull(rest.indexOf(c) - 1) ?: quick.firstOrNull() ?: rest.lastOrNull()
            Key.DirectionRight -> if (c != null && c.quick) cursor = quick.getOrNull(quick.indexOf(c) + 1) ?: c else if (c != null && c.children.isNotEmpty()) choose(c)
            Key.DirectionLeft -> if (c != null && c.quick) cursor = quick.getOrNull(quick.indexOf(c) - 1) ?: c else back()
            Key.Enter, Key.NumPadEnter -> c?.let { choose(it) }
            Key.Escape -> if (stack.isNotEmpty()) back() else onDismiss()
            else -> return false
        }
        return true
    }
    val shown = remember(req) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(req) { shown.animateTo(1f, androidx.compose.animation.core.tween(130, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    val shape = RoundedCornerShape(12.dp)
    Popup(
        popupPositionProvider = remember(req) { MenuPosition(IntOffset(req.at.x.toInt(), req.at.y.toInt()), margin) { w, top -> val r = minOf(menuMaxHeight(w.height, margin), w.height - top - margin); if (room != r) room = r } },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = false),
        onPreviewKeyEvent = ::key,
    ) {
        // A submenu starts at its top.
        val scroll = remember(stack.size) { androidx.compose.foundation.ScrollState(0) }
        val sub = stack.lastOrNull()
        val quick = if (sub == null) req.entries.filter { it.quick } else emptyList()
        Column(
            Modifier.graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * -8.dp.toPx() }
                .width(IntrinsicSize.Max).widthIn(min = 280.dp, max = 420.dp).heightIn(max = maxHeight).softShadow(shape, 22.dp, strength = 1.2f)
                .background(Brush.verticalGradient(if (p.dark) listOf(Color(0xFF323232), Color(0xFF292929)) else listOf(Color(0xFFFDFDFD), Color(0xFFF6F7F9))), shape).border(1.dp, p.controlStroke, shape)
        ) {
            if (quick.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    quick.forEach { e -> QuickButton(e, e === cursor, Modifier.weight(1f)) { choose(e) } }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.divider))
            }
            Box(Modifier.weight(1f, fill = false)) {
                Column(Modifier.verticalScroll(scroll).padding(6.dp)) {
                    if (sub != null) {
                        FlyoutItem(sub.label, Icons.AutoMirrored.Outlined.ArrowBack, "") { back() }
                        FlyoutSeparator()
                        MenuList(sub.children, loaded, cursor, ::choose)
                    } else MenuList(req.entries.filter { !it.quick }, loaded, cursor, ::choose)
                }
                // Only when it doesn't all fit: a scrollbar shows there is more (the wheel scrolls too).
                if (scroll.maxValue > 0) androidx.compose.foundation.VerticalScrollbar(androidx.compose.foundation.rememberScrollbarAdapter(scroll),
                    Modifier.align(Alignment.CenterEnd).matchParentSize().wrapContentWidth(Alignment.End).padding(vertical = 6.dp, horizontal = 1.dp))
            }
        }
    }
}

/** While this is on screen, keys go to the menu or drop-down instead of the app's own shortcuts (Main.handleKey). */
@Composable
internal fun PopupKeys() {
    val app = LocalAppState.current
    DisposableEffect(app) { app?.let { it.popups++ }; onDispose { app?.let { it.popups-- } } }
}

/** One of the buttons in the top row: the symbol with its name under it. */
@Composable
private fun QuickButton(e: MenuEntry, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val color = when { !e.enabled -> p.textTertiary; e.danger -> p.danger; else -> p.text }
    Hover(modifier.height(52.dp), onClick = onClick, enabled = e.enabled, selected = current, selectedColor = p.hover, shape = RoundedCornerShape(8.dp)) {
        Column(Modifier.align(Alignment.Center).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            e.icon?.let { Icon(it, null, Modifier.size(18.dp), tint = if (e.enabled && !e.danger) p.accent else color) }
            Spacer(Modifier.height(4.dp))
            T(e.label, size = 11.sp, color = color)
        }
    }
}

@Composable
private fun MenuList(entries: List<MenuEntry>, loaded: Map<MenuEntry, List<MenuEntry>>, cursor: MenuEntry?, choose: (MenuEntry) -> Unit) {
    entries.forEachIndexed { i, e ->
        if (e.loader != null) {
            val list = loaded[e]
            if (list != null) { if (e.separatorBefore && i > 0 && list.isNotEmpty()) FlyoutSeparator(); MenuList(list, loaded, cursor, choose) }
            else {
                if (e.separatorBefore) FlyoutSeparator()
                FlyoutItem(tr("Loading Windows menu…", "正在讀取 Windows 選單…"), Icons.Outlined.MoreHoriz, "", enabled = false) {}
                // Room for the usual handful of entries, so the menu keeps its size when they arrive.
                repeat(3) { n -> Box(Modifier.height(34.dp).padding(start = 40.dp), contentAlignment = Alignment.CenterStart) { Box(Modifier.size((150 - n * 28).dp, 8.dp).background(LocalPalette.current.hover, RoundedCornerShape(4.dp))) } }
            }
            return@forEachIndexed
        }
        if (e.separatorBefore && i > 0) FlyoutSeparator()
        MenuRow(e, e === cursor) { choose(e) }
    }
}

@Composable
private fun MenuRow(e: MenuEntry, current: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val color = when { !e.enabled -> p.textTertiary; e.danger -> p.danger; else -> p.text }
    Hover(Modifier.fillMaxWidth().height(34.dp), onClick = onClick, enabled = e.enabled, selected = current, selectedColor = p.hover, shape = RoundedCornerShape(7.dp)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                when {
                    e.image != null -> Image(e.image, null, Modifier.size(16.dp))
                    e.icon == Icons.Filled.Folder -> FolderGlyph(18.dp)
                    e.icon != null -> Icon(e.icon, null, Modifier.size(17.dp), tint = if (e.enabled && !e.danger) p.textSecondary else color)
                }
            }
            Spacer(Modifier.width(12.dp))
            T(e.label, Modifier.weight(1f).padding(end = 24.dp), color = color)
            if (e.hotkey.isNotEmpty()) T(e.hotkey, size = 11.sp, color = p.textTertiary)
            if (e.children.isNotEmpty()) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(16.dp), tint = p.textSecondary)
        }
    }
}

// ------------------------------------------------------------------ Windows' menu as menu entries

/** Windows' own menu for [paths] (or a folder's empty space), as entries that load when the menu opens. */
fun systemMenuEntry(s: AppState, paths: List<String>, background: String? = null): MenuEntry? {
    if (s.shellMenuMode == ShellMenuMode.Off) return null
    val all = paths + listOfNotNull(background)
    if (all.isEmpty() || all.any { it.startsWith("::") || NetworkFs.isServer(it) || !(File(it).exists()) }) return null
    return MenuEntry("", separatorBefore = true, loader = {
        ErrorLog.crumb("shell menu: ${all.size} item(s)")
        ShellMenu.query(paths, background, s.shellMenuMode).toEntries(s)
    })
}

private fun List<ShellItem>.toEntries(): List<MenuEntry> {
    val out = ArrayList<MenuEntry>()
    var sep = false
    forEach { i ->
        if (i.separator) { sep = out.isNotEmpty(); return@forEach }
        out += MenuEntry(i.label, enabled = i.enabled, separatorBefore = sep, image = if (ShellMenuPrefs.showIcons) i.icon else null, children = i.children.toEntries(),
            action = { ErrorLog.crumb("shell menu: run “${i.label}” (${i.verb ?: "command"})"); i.run?.invoke() })
        sep = false
    }
    return out
}

private fun ShellMenuResult.toEntries(s: AppState): List<MenuEntry> {
    val moreLabel = tr("Show more options", "顯示更多選項")
    val customize = MenuEntry(tr("Customize this menu…", "自訂這個選單…"), Icons.Outlined.Tune, separatorBefore = true) {
        s.settingsSectionRequest = "Folders"; s.settingsOpen = true
    }
    if (source == ShellMenuResult.Source.Unavailable) return listOf(MenuEntry(tr("Windows menu unavailable", "無法讀取 Windows 選單") + (note?.let { " — $it" } ?: ""),
        enabled = false, separatorBefore = true))
    // Windows 11: [top] is the main menu, [more] the classic one. Classic (fallback): everything is "more".
    val (winTop, winMore) = if (source == ShellMenuResult.Source.Modern) top to more else emptyList<ShellItem>() to top
    ShellMenuPrefs.noteSeen(winTop, winMore)
    val (main, rest) = ShellMenuPrefs.arrange(winTop, winMore)
    val label = if (source == ShellMenuResult.Source.Classic) moreLabel + tr(" (classic menu)", "（舊版選單）") else moreLabel
    val moreEntry = if (rest.isNotEmpty()) MenuEntry(label, Icons.Outlined.MoreHoriz,
        children = listOfNotNull(note?.let { MenuEntry(it, enabled = false) }) + rest.toEntries() + customize) else null
    return (main.toEntries() + listOfNotNull(moreEntry)).mapIndexed { i, e -> if (i == 0) e.withSeparator() else e }
        .ifEmpty { listOf(customize) }
}

private fun MenuEntry.withSeparator() = MenuEntry(label, icon, hotkey, enabled, true, children, image, loader, quick, danger, action)
