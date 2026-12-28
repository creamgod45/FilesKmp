package app.files

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/** A running (or finished) shortcut, shown in the run panel. */
class FlowRunState(val flow: Flow, val dryRun: Boolean) {
    val log = mutableStateListOf<String>()
    var running by mutableStateOf(true)
    var result by mutableStateOf<List<String>>(emptyList())
    var outcome by mutableStateOf<String?>(null)
    var job: kotlinx.coroutines.Job? = null
    /** Started from the editor: the run panel offers to go back to it. */
    var editId: String? = null
    /** The step being run, counted at the top level of the shortcut (0 = not started). */
    var step by mutableStateOf(0)
    var stepLabel by mutableStateOf("")
    /** Tucked away into the task center (StatusCenter) so the panel doesn't cover the files. */
    var minimized by mutableStateOf(false)
}

fun flowIcon(name: String): ImageVector = when (name) {
    "photo", "image" -> Icons.Outlined.Image
    "fingerprint" -> Icons.Outlined.Fingerprint
    "broom" -> Icons.Outlined.CleaningServices
    "chart" -> Icons.Outlined.BarChart
    "archive" -> Icons.Outlined.FolderZip
    "music" -> Icons.Outlined.MusicNote
    "terminal" -> Icons.Outlined.Terminal
    "mail" -> Icons.Outlined.Mail
    "video" -> Icons.Outlined.Movie
    "timer" -> Icons.Outlined.Timer
    "web" -> Icons.Outlined.Language
    "battery" -> Icons.Outlined.BatteryAlert
    else -> Icons.Outlined.Bolt
}

/** A multi-line text box (scripts, longer text). */
@Composable
fun MultiField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, mono: Boolean = false) {
    val p = LocalPalette.current
    val app = LocalAppState.current
    BasicTextField(
        value, onChange,
        textStyle = TextStyle(color = p.text, fontSize = 13.sp, fontFamily = if (mono) FontFamily.Monospace else null),
        cursorBrush = SolidColor(p.text),
        modifier = modifier.background(if (p.dark) Color(0xFF1F1F1F) else Color.White, RoundedCornerShape(4.dp))
            .border(1.dp, p.controlStroke, RoundedCornerShape(4.dp)).padding(8.dp).onFocusChanged { app?.textFocus = it.isFocused },
    )
}

/** "檔案 → 文字" in a small pill. */
@Composable
internal fun IoChip(text: String, warn: Boolean = false) {
    val p = LocalPalette.current
    T(text, Modifier.background(if (warn) p.danger.copy(alpha = 0.14f) else p.accent.copy(alpha = 0.12f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        size = 11.sp, color = if (warn) p.danger else p.accentText)
}

/** A small drop-down: the current choice, and a list of (value, label). */
@Composable
internal fun ChoiceBox(current: String, choices: List<Pair<String, String>>, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Hover(Modifier.height(30.dp).border(1.dp, p.controlStroke, RoundedCornerShape(4.dp)), onClick = { open = true }) {
            Row(Modifier.fillMaxHeight().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                T(choices.firstOrNull { it.first == current }?.second ?: current, size = 12.sp, maxLines = 1); Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(14.dp))
            }
        }
        Flyout(open, { open = false }) {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) { choices.forEach { (v, l) -> FlowyChoice(l, v == current) { open = false; onPick(v) } } }
        }
    }
}

@Composable
internal fun FlowCheck(on: Boolean, label: String, onToggle: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClick = onToggle).padding(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (on) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null, Modifier.size(16.dp), tint = if (on) p.accent else p.textSecondary)
        Spacer(Modifier.width(4.dp)); T(label, size = 12.sp)
    }
}

/** An app on this PC: typed, picked from the catalog, plus its command-line options. */
@Composable
internal fun AppField(value: String, onChange: (String) -> Unit, onOption: (String) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    var browse by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PlainField(value, onChange, Modifier.weight(1f), placeholder = "notepad / C:\\…\\app.exe")
        Box {
            DialogButton(S.flowBrowseApps, primary = false) { browse = true }
            Flyout(browse, { browse = false }) {
                var query by remember { mutableStateOf("") }
                var kind by remember { mutableStateOf("all") }
                var apps by remember { mutableStateOf<List<WinApps.Entry>?>(null) }
                LaunchedEffect(Unit) { apps = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { WinApps.catalog() } }
                Row(Modifier.width(480.dp).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlainField(query, { query = it }, Modifier.weight(1f), placeholder = S.search)
                    ChoiceBox(kind, listOf("all", "desktop", "store", "cli").map { it to it }, Modifier.width(100.dp)) { kind = it }
                }
                val list = apps
                if (list == null) T(S.flowAppsLoading, Modifier.padding(12.dp), size = 12.sp, color = p.textSecondary)
                else {
                    val q = query.trim().lowercase()
                    val shown = list.filter { (kind == "all" || it.kind == kind) && (q.isEmpty() || it.name.lowercase().contains(q) || it.target.lowercase().contains(q)) }.take(300)
                    Column(Modifier.width(480.dp).height(380.dp).verticalScroll(rememberScrollState())) {
                        shown.forEach { e ->
                            Hover(Modifier.fillMaxWidth(), onClick = { browse = false; onChange(if (e.kind == "cli") e.name else if (e.kind == "store") e.target else e.target) }) {
                                Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                                    Row { T(e.name, Modifier.weight(1f), size = 13.sp, maxLines = 1); T(e.kind, size = 10.sp, color = p.textTertiary) }
                                    T(e.target, size = 10.sp, color = p.textTertiary, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
        Box {
            DialogButton(S.flowCliHelp, primary = false) { help = true }
            Flyout(help, { help = false }) {
                var result by remember { mutableStateOf<Result<List<WinApps.CliOption>>?>(null) }
                LaunchedEffect(value) { result = null; result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { WinApps.parseOptions(WinApps.cliHelp(value)) } } }
                Column(Modifier.width(520.dp).padding(8.dp)) {
                    T(value, size = 13.sp, weight = FontWeight.SemiBold)
                    T(S.flowCliHint, size = 11.sp, color = p.textSecondary)
                    Spacer(Modifier.height(6.dp))
                    when (val r = result) {
                        null -> T(S.flowRunning, size = 12.sp, color = p.textSecondary)
                        else -> r.fold(onSuccess = { opts ->
                            Column(Modifier.fillMaxWidth().height(380.dp).verticalScroll(rememberScrollState())) {
                                opts.forEach { o ->
                                    Hover(Modifier.fillMaxWidth(), onClick = { help = false; onOption(o.name.substringBefore(',').substringBefore('|').trim().substringBefore(' ').substringBefore('=')) }) {
                                        Row(Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
                                            T(o.name, Modifier.width(190.dp), size = 12.sp, fontFamily = FontFamily.Monospace, color = p.accentText, maxLines = 2)
                                            T(o.help, Modifier.weight(1f), size = 11.sp, color = p.textSecondary, maxLines = 3)
                                        }
                                    }
                                }
                            }
                        }, onFailure = { T(it.message ?: "", size = 12.sp, color = p.danger, maxLines = 4) })
                    }
                }
            }
        }
    }
}

/** 帳戶: the mail (SMTP) and Twilio accounts the mail / message actions use. */
@Composable
internal fun AccountsPanel() {
    val p = LocalPalette.current
    var host by remember { mutableStateOf(MailAccounts.smtpHost) }
    var port by remember { mutableStateOf(MailAccounts.smtpPort.toString()) }
    var sec by remember { mutableStateOf(MailAccounts.smtpSecurity) }
    var user by remember { mutableStateOf(MailAccounts.smtpUser) }
    var from by remember { mutableStateOf(MailAccounts.smtpFrom) }
    var pass by remember { mutableStateOf("") }
    var sid by remember { mutableStateOf(MailAccounts.twilioSid) }
    var tfrom by remember { mutableStateOf(MailAccounts.twilioFrom) }
    var token by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    val hasPass = remember(saved) { MailAccounts.smtpPassword.isNotEmpty() }
    val hasToken = remember(saved) { MailAccounts.twilioToken.isNotEmpty() }
    @Composable fun row(label: String, content: @Composable RowScope.() -> Unit) =
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { T(label, Modifier.width(130.dp), size = 13.sp); content() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T(S.flowAccountsHint, size = 12.sp, color = p.textSecondary, maxLines = 5)
        GroupTitle(S.flowSmtp)
        row(S.flowHost) { PlainField(host, { host = it; saved = false }, Modifier.weight(1f), placeholder = "smtp.gmail.com"); T(S.flowPort, size = 13.sp); PlainField(port, { port = it.filter(Char::isDigit); saved = false }, Modifier.width(80.dp)) }
        row(S.flowSecurity) { ChoiceBox(sec, listOf("starttls" to "STARTTLS (587)", "ssl" to "SSL/TLS (465)", "none" to (if (S.zh) "不加密" else "None")), Modifier.width(200.dp)) { sec = it; saved = false } }
        row(S.flowUser) { PlainField(user, { user = it; saved = false }, Modifier.weight(1f)) }
        row(S.flowPassword) { PlainField(pass, { pass = it; saved = false }, Modifier.weight(1f), placeholder = if (hasPass) S.flowPasswordKeep else "", password = true) }
        row(S.flowFrom) { PlainField(from, { from = it; saved = false }, Modifier.weight(1f), placeholder = "Name <me@example.com>") }
        GroupTitle(S.flowTwilio)
        row("Account SID") { PlainField(sid, { sid = it.trim(); saved = false }, Modifier.weight(1f), placeholder = "AC…") }
        row("Auth token") { PlainField(token, { token = it; saved = false }, Modifier.weight(1f), placeholder = if (hasToken) S.flowPasswordKeep else "", password = true) }
        row(S.flowFrom) { PlainField(tfrom, { tfrom = it; saved = false }, Modifier.weight(1f), placeholder = "+1…") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DialogButton(S.flowSave, primary = true) {
                MailAccounts.smtpHost = host.trim(); MailAccounts.smtpPort = port.toIntOrNull() ?: 587; MailAccounts.smtpSecurity = sec
                MailAccounts.smtpUser = user.trim(); MailAccounts.smtpFrom = from.trim()
                if (pass.isNotEmpty()) MailAccounts.smtpPassword = pass
                MailAccounts.twilioSid = sid; MailAccounts.twilioFrom = tfrom.trim()
                if (token.isNotEmpty()) MailAccounts.twilioToken = token
                pass = ""; token = ""; saved = true
            }
            if (saved) T(S.saved, size = 12.sp, color = p.textSecondary)
        }
    }
}

/** AI 助手: the chat, its approvals, and the assistant's settings (AiAgent.kt). [onOpen] shows a shortcut in the editor. */
@Composable
internal fun AiPanel(s: AppState, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    val chat = s.aiChat
    var settings by remember { mutableStateOf(!AiConfig.ready && chat.items.isEmpty()) }
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceBox(AiConfig.provider, AiConfig.providers.map { it to aiProviderLabel(it) }, Modifier.width(150.dp)) { AiConfig.saveProvider(it) }
            T(S.aiModel, size = 12.sp, color = p.textSecondary)
            if (AiConfig.provider == AiConfig.ANTHROPIC)
                ChoiceBox(AiConfig.model, (AiConfig.models + AiConfig.model).distinct().map { it to it }, Modifier.width(170.dp)) { AiConfig.saveModel(it) }
            else T(AiConfig.model.ifBlank { "—" }, size = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
            T(S.aiEffort, size = 12.sp, color = p.textSecondary)
            if (AiConfig.provider != AiConfig.OPENAI_COMPAT)
                ChoiceBox(AiConfig.effort, AiConfig.efforts.map { it to if (it == "default") S.aiEffortDefault else it }, Modifier.width(90.dp)) { AiConfig.saveEffort(it) }
            else ChoiceBox(AiConfig.openAiEffort, AiConfig.openAiEfforts.map { it to if (it == "default") S.aiEffortDefault else it }, Modifier.width(90.dp)) { AiConfig.saveOpenAiEffort(it) }
            Spacer(Modifier.weight(1f))
            DialogButton(S.aiSettings, primary = false) { settings = !settings }
            DialogButton(S.aiNewChat, primary = false) { chat.reset() }
        }
        if (settings) AiSettings()
        else {
            val ls = rememberLazyListState()
            LaunchedEffect(chat.items.size, chat.pending) { if (chat.items.isNotEmpty()) ls.animateScrollToItem(chat.items.size - 1) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().background(if (p.dark) Color(0xFF1A1A1A) else Color(0xFFF6F6F6), RoundedCornerShape(6.dp)).padding(10.dp),
                state = ls, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (chat.items.isEmpty()) item { T(S.aiIntro, size = 12.sp, color = p.textSecondary, maxLines = 6) }
                items(chat.items.toList()) { it -> AiChatRow(chat, it, onOpen) }
                if (chat.busy && chat.pending == null) item { T(S.aiThinking, size = 12.sp, color = p.textTertiary) }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    MultiField(input, { input = it }, Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 140.dp))
                    if (input.isEmpty()) T(S.aiPlaceholder, Modifier.padding(9.dp), size = 13.sp, color = p.textTertiary, maxLines = 2)
                }
                if (chat.busy) DialogButton(S.aiStop, primary = false) { chat.stop() }
                else DialogButton(S.aiSend, primary = true) { if (input.isNotBlank()) { chat.send(input); input = "" } }
            }
        }
    }
}

@Composable
private fun AiChatRow(chat: AiChat, it: AiChatItem, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    when (it.role) {
        AiChatItem.USER -> Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(0.15f))
            T(it.text, Modifier.weight(0.85f, fill = false).background(p.accent.copy(alpha = 0.16f), RoundedCornerShape(8.dp)).padding(10.dp), size = 13.sp, maxLines = 40)
        }
        AiChatItem.ASSISTANT -> T(it.text, Modifier.fillMaxWidth(0.92f).background(p.solid, RoundedCornerShape(8.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(8.dp)).padding(10.dp),
            size = 13.sp, maxLines = 200)
        AiChatItem.ERROR -> T(it.text, size = 12.sp, color = p.danger, maxLines = 6)
        AiChatItem.APPROVAL -> {
            val q = it.approval ?: return
            Column(Modifier.fillMaxWidth().background(p.solid, RoundedCornerShape(8.dp)).border(1.dp, p.accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T("⚙ " + q.tool.label + " (" + q.tool.name + ")", size = 11.sp, color = p.textSecondary)
                T(q.summary, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 4)
                if (q.detail.isNotBlank()) Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).background(if (p.dark) Color(0xFF111111) else Color(0xFFEFEFEF), RoundedCornerShape(4.dp))
                    .verticalScroll(rememberScrollState()).padding(8.dp)) { T(q.detail, size = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 400) }
                when (q.decided) {
                    // Decline is the primary button: nothing is granted by a stray Enter.
                    null -> if (chat.pending === q) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DialogButton(S.flowDeny, primary = true) { chat.answer(false) }
                        DialogButton(S.aiAllow, primary = false) { chat.answer(true) }
                    }
                    true -> T("✓ " + S.aiAllowed, size = 12.sp, color = p.textSecondary)
                    false -> T("✕ " + S.aiDenied, size = 12.sp, color = p.textSecondary)
                }
            }
        }
        else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T(it.text, size = 11.sp, color = p.textTertiary, fontFamily = FontFamily.Monospace, maxLines = 3)
            it.openId?.let { id -> DialogButton(S.aiOpen, primary = false) { onOpen(id) } }
        }
    }
}

private fun aiProviderLabel(p: String) = when (p) {
    AiConfig.CLAUDE_COMPAT -> S.aiProviderClaudeCompat
    AiConfig.OPENAI_COMPAT -> S.aiProviderOpenAiCompat
    else -> "Anthropic"
}

/** The provider (address, model, key) and the per-tool policies. */
@Composable
private fun AiSettings() {
    val p = LocalPalette.current
    val prov = AiConfig.provider
    var key by remember(prov) { mutableStateOf("") }
    var url by remember(prov) { mutableStateOf(AiConfig.baseUrl) }
    var model by remember(prov) { mutableStateOf(AiConfig.model) }
    var message by remember(prov) { mutableStateOf<String?>(null) }
    val hasStored = remember(AiConfig.keyVersion, prov) { AiConfig.storedKey() != null }
    @Composable fun row(label: String, content: @Composable RowScope.() -> Unit) =
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { T(label, Modifier.width(110.dp), size = 13.sp); content() }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupTitle(S.aiProvider)
        row(S.aiProvider) { ChoiceBox(prov, AiConfig.providers.map { it to aiProviderLabel(it) }, Modifier.width(220.dp)) { AiConfig.saveProvider(it) } }
        T(when (prov) { AiConfig.CLAUDE_COMPAT -> S.aiClaudeCompatHint; AiConfig.OPENAI_COMPAT -> S.aiOpenAiCompatHint; else -> S.aiAnthropicHint }, size = 12.sp, color = p.textSecondary, maxLines = 5)
        if (prov != AiConfig.ANTHROPIC) row(S.aiBaseUrl) {
            PlainField(url, { url = it; message = null }, Modifier.weight(1f), placeholder = if (prov == AiConfig.OPENAI_COMPAT) "https://api.openai.com/v1 · http://localhost:11434/v1" else "https://my-gateway.example.com")
        }
        if (prov == AiConfig.OPENAI_COMPAT) {
            row(S.aiApiFormat) {
                ChoiceBox(AiConfig.openAiApi, listOf("chat" to S.aiApiChat, "responses" to S.aiApiResponses), Modifier.width(280.dp)) { AiConfig.saveOpenAiApi(it) }
            }
            row(S.aiEffort) {
                ChoiceBox(AiConfig.openAiEffort, AiConfig.openAiEfforts.map { it to if (it == "default") S.aiEffortDefault else it }, Modifier.width(120.dp)) { AiConfig.saveOpenAiEffort(it) }
            }
            T(S.aiOpenAiApiHint, size = 12.sp, color = p.textSecondary, maxLines = 5)
        }
        row(S.aiModel) { PlainField(model, { model = it; message = null }, Modifier.weight(1f), placeholder = if (prov == AiConfig.OPENAI_COMPAT) S.aiModelHintOpenAi else "claude-opus-5-5") }
        row(S.aiKeyShort) {
            PlainField(key, { key = it }, Modifier.weight(1f), placeholder = if (hasStored) S.flowPasswordKeep else (if (prov == AiConfig.OPENAI_COMPAT) "sk-…" else "sk-ant-…"), password = true)
            if (hasStored) DialogButton(S.aiKeyRemove, primary = false) { AiConfig.saveKey("") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DialogButton(S.flowSave, primary = true) {
                val err = AiConfig.saveBaseUrl(url)
                if (model.isNotBlank()) AiConfig.saveModel(model)
                if (key.isNotBlank()) { AiConfig.saveKey(key); key = "" }
                message = err ?: AiConfig.problem() ?: S.saved
            }
            message?.let { T(it, Modifier.weight(1f), size = 12.sp, color = if (it == S.saved) p.textSecondary else p.danger, maxLines = 3) }
        }
        T(S.aiKeyHint.replace("ANTHROPIC_API_KEY", AiConfig.envKeyName(prov)), size = 12.sp, color = p.textSecondary, maxLines = 5)
        GroupTitle(S.aiTools)
        T(S.aiToolsHint, size = 12.sp, color = p.textSecondary, maxLines = 8)
        AiTools.all.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    T(t.label + "  ·  " + t.name, size = 13.sp, fontFamily = FontFamily.Monospace)
                    T(t.description, size = 11.sp, color = p.textTertiary, maxLines = 4)
                }
                val labels = mapOf("auto" to S.aiPolicyAuto, "ask" to S.aiPolicyAsk, "off" to S.aiPolicyOff)
                ChoiceBox(AiConfig.policy(t), t.allowed.map { it to labels.getValue(it) }, Modifier.width(100.dp)) { AiConfig.savePolicy(t, it) }
            }
        }
    }
}

/** 權限: the hosts shortcuts may reach, and forgetting which shortcuts are trusted (FlowSafety.kt). */
@Composable
internal fun PermissionsPanel() {
    val p = LocalPalette.current
    var text by remember { mutableStateOf(NetPolicy.entries.joinToString("\n")) }
    var message by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupTitle(S.flowNetTitle)
        FlowCheck(NetPolicy.restrict, S.flowNetRestrict) { NetPolicy.saveRestrict(!NetPolicy.restrict) }
        T(S.flowNetHint, size = 12.sp, color = p.textSecondary, maxLines = 8)
        MultiField(text, { text = it; message = null }, Modifier.fillMaxWidth().heightIn(min = 140.dp), mono = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DialogButton(S.flowSave, primary = true) {
                val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                val bad = lines.filter { NetPolicy.normalizeEntry(it) == null }
                NetPolicy.saveEntries(lines)
                text = NetPolicy.entries.joinToString("\n")
                message = if (bad.isEmpty()) S.saved else S.flowNetBad + bad.joinToString(", ")
            }
            message?.let { T(it, Modifier.weight(1f), size = 12.sp, color = if (it == S.saved) p.textSecondary else p.danger, maxLines = 3) }
        }
        GroupTitle(S.flowTrustTitle)
        T(S.flowTrustHint, size = 12.sp, color = p.textSecondary, maxLines = 8)
        DialogButton(S.flowTrustReset, primary = false) { FlowTrust.untrustAll(); message = S.saved }
    }
}

@Composable
private fun FlowyChoice(label: String, on: Boolean, onClick: () -> Unit) = FlyoutItem(label, if (on) Icons.Outlined.Check else null, "", onClick = onClick)

/** Every action with its arguments: the format's reference, in the app. */
@Composable
internal fun ActionReference() {
    val p = LocalPalette.current
    LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState()) {
        item { T(S.flowRefHint, Modifier.padding(bottom = 8.dp), size = 12.sp, color = p.textSecondary, maxLines = 6) }
        items(FlowActions.all) { a ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(a.id, size = 12.sp, color = p.accentText, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.width(10.dp)); T(a.label, size = 13.sp, weight = FontWeight.SemiBold)
                    if (a.changes) T("  · " + S.flowChanges, size = 11.sp, color = p.textTertiary)
                    Spacer(Modifier.weight(1f)); IoChip(a.ioLabel)
                }
                T(a.description, size = 12.sp, color = p.textSecondary, maxLines = 3)
                a.args.forEach { g -> T("    ${g.id} (${g.type}) — ${g.label}" + (g.default.takeIf { it is String && it.isNotEmpty() || it is Number || it is Boolean }?.let { "  = $it" } ?: ""), size = 11.sp, color = p.textTertiary, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}

/** The run panel (bottom right): live log, the result, stop / close / copy. */
@Composable
fun FlowRunPanel(s: AppState, r: FlowRunState) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
        Column(Modifier.width(460.dp).heightIn(max = 420.dp).softShadow(shape, 14.dp).background(p.flyout, shape).border(1.dp, p.controlStroke, shape).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(flowIcon(r.flow.icon), null, Modifier.size(18.dp), tint = p.accent)
                Spacer(Modifier.width(8.dp))
                T(r.flow.name + if (r.dryRun) "  (" + S.flowDryRun + ")" else "", Modifier.weight(1f), size = 14.sp, weight = FontWeight.SemiBold)
                if (!r.running) r.editId?.let { id -> DialogButton(S.flowBackToEditor, primary = false) { s.flowsInitial = id; s.flowsOpen = true; s.flowRun = null }; Spacer(Modifier.width(6.dp)) }
                if (r.running) DialogButton(S.flowStop, primary = false) { r.job?.cancel() }
                // Minimize: the run carries on, shown in the task center (the toolbar's operations button).
                IconBtn(Icons.Outlined.Remove, S.flowMinimize, { r.minimized = true; s.toast = S.flowMinimizedHint }, width = 30.dp, height = 28.dp)
                if (!r.running) IconBtn(Icons.Outlined.Close, S.close, { s.flowRun = null }, width = 30.dp, height = 28.dp)
            }
            FlowProgress(r, Modifier.padding(top = 8.dp, bottom = 6.dp))
            T(if (r.running) flowStepText(r) else r.outcome ?: "", Modifier.padding(bottom = 6.dp), size = 12.sp,
                color = if (!r.running && r.outcome != S.flowDone) p.danger else p.textSecondary, maxLines = 3)
            val ls = rememberLazyListState()
            LaunchedEffect(r.log.size) { if (r.log.isNotEmpty()) ls.scrollToItem(r.log.size - 1) }
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 260.dp).fillMaxWidth().background(if (p.dark) Color(0xFF1A1A1A) else Color(0xFFF6F6F6), RoundedCornerShape(4.dp)).padding(8.dp), state = ls) {
                items(r.log.toList()) { T(it, size = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 3) }
            }
            if (!r.running && r.result.isNotEmpty()) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                T(S.items(r.result.size), Modifier.weight(1f), size = 12.sp, color = p.textSecondary)
                // Files as a result: one click shows them.
                val files = remember(r.result) { r.result.filter { it.length < 4096 && it.contains('\\') && File(it).exists() } }
                if (files.isNotEmpty() && !r.dryRun) DialogButton(tr("Show here", "在此顯示"), primary = true) {
                    val dir = if (files.size == 1 && File(files[0]).isDirectory) files[0] else File(files[0]).parent
                    s.navigate(dir); s.tab.selection = files.filter { Fs.parent(it).equals(dir, true) }.toSet(); s.flowRun = null
                }
                DialogButton(S.flowCopyResult, primary = false) { copyText(r.result.joinToString("\n")) }
            }
        }
    }
}

/** "Step 2 of 5: Resize images" */
private fun flowStepText(r: FlowRunState) = if (r.step == 0) S.flowRunning else tr("Step ${r.step} of ${r.flow.steps.size}: ", "第 ${r.step}／${r.flow.steps.size} 步：") + r.stepLabel

@Composable
private fun FlowProgress(r: FlowRunState, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val n = r.flow.steps.size.coerceAtLeast(1)
    val part by androidx.compose.animation.core.animateFloatAsState(if (!r.running) 1f else ((r.step - 0.5f) / n).coerceIn(0f, 1f))
    ProgressBar(part, modifier.fillMaxWidth(), color = if (r.running || r.outcome == S.flowDone) p.accent else p.danger)
}

/** The shortcut run as a card in the task center: name, what it is doing, show / stop / close. */
@Composable
fun FlowRunCard(s: AppState, r: FlowRunState) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().background(p.control, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp)).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(flowIcon(r.flow.icon), null, Modifier.size(16.dp), tint = p.accent)
            Spacer(Modifier.width(8.dp))
            T(r.flow.name + if (r.dryRun) "  (" + S.flowDryRun + ")" else "", Modifier.weight(1f), size = 13.sp, weight = FontWeight.SemiBold)
            IconBtn(Icons.Outlined.OpenInNew, S.flowShowPanel, { r.minimized = false; s.statusCenterOpen = false }, width = 28.dp, height = 24.dp, iconSize = 12.dp)
            if (r.running) IconBtn(Icons.Outlined.Stop, S.flowStop, { r.job?.cancel() }, width = 28.dp, height = 24.dp, iconSize = 12.dp)
            else IconBtn(Icons.Outlined.Close, S.close, { s.flowRun = null }, width = 28.dp, height = 24.dp, iconSize = 12.dp)
        }
        Spacer(Modifier.height(6.dp))
        FlowProgress(r)
        Spacer(Modifier.height(6.dp))
        T(if (r.running) flowStepText(r) else r.outcome ?: "", size = 12.sp, color = if (!r.running && r.outcome != S.flowDone) p.danger else p.textSecondary, maxLines = 2)
        // The latest log line: e.g. FFmpeg's "clip.mp4: 40%".
        r.log.lastOrNull()?.let { T(it.trim(), size = 12.sp, color = p.textTertiary, maxLines = 1) }
    }
}

/** Enter answers a question from any of its text boxes. */
private fun enter(done: () -> Unit) = Modifier.onPreviewKeyEvent { e -> (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)).also { if (it) done() } }

/** Questions while a shortcut runs (ui.input, ui.choose, ui.confirm, and its parameters). */
@Composable
fun FlowPromptDialog(s: AppState, q: FlowPrompt) {
    val p = LocalPalette.current
    var text by remember(q) { mutableStateOf(q.default) }
    val form = remember(q) { mutableStateListOf<String>().apply { q.fields.forEach { add(it.default) } } }
    val first = remember(q) { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(q) { if (q.kind == "input" || q.kind == "form") runCatching { first.requestFocus() } }
    fun done(v: String?) { s.flowPrompt = null; q.answer.complete(v) }
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.fillMaxSize().background(Color(0x66000000)).then(if (q.kind == "wait") Modifier.pointerInput(q) { detectTapGestures2 { done("skip") } } else Modifier),
        contentAlignment = Alignment.Center) {
        Column(Modifier.width(if (q.kind == "show") 640.dp else 460.dp).heightIn(max = 560.dp).softShadow(shape, 18.dp).background(p.solid, shape).border(1.dp, p.controlStroke, shape).padding(20.dp)) {
            T(if (q.kind == "form") tr("Before it runs", "執行前設定") else s.flowRun?.flow?.name ?: S.flows, size = 12.sp, color = p.textSecondary)
            Spacer(Modifier.height(4.dp))
            T(q.title, size = 16.sp, weight = FontWeight.SemiBold, maxLines = 4)
            Spacer(Modifier.height(12.dp))
            when (q.kind) {
                "input" -> PlainField(text, { text = it }, Modifier.fillMaxWidth().then(enter { done(text) }).focusRequester(first))
                "form" -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    q.fields.forEachIndexed { i, f ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            T(f.label.ifEmpty { f.id }, size = 12.sp, color = p.textSecondary, maxLines = 2)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PlainField(form[i], { form[i] = it }, Modifier.weight(1f).then(enter { done(form.joinToString(FlowPrompt.SEP)) }).then(if (i == 0) Modifier.focusRequester(first) else Modifier))
                                if (f.type == "folder") DialogButton(tr("Browse…", "瀏覽…"), primary = false) { chooseFolder(form[i])?.let { form[i] = it } }
                            }
                        }
                    }
                }
                "choose" -> Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                    q.options.forEach { o -> Hover(Modifier.fillMaxWidth().height(32.dp), onClick = { done(o) }) { T(File(o).name.ifEmpty { o }, Modifier.align(Alignment.CenterStart).padding(horizontal = 8.dp)) } }
                }
                "wait" -> {
                    // wait.skippable: a countdown; any key (Main.handleKey) or a click continues.
                    val total = q.default.toDoubleOrNull() ?: 0.0
                    var left by remember(q) { mutableStateOf(total) }
                    LaunchedEffect(q) { val t0 = System.nanoTime(); while (left > 0) { kotlinx.coroutines.delay(100); left = (total - (System.nanoTime() - t0) / 1e9).coerceAtLeast(0.0) } }
                    T(String.format("%.0f", kotlin.math.ceil(left)), size = 40.sp, weight = FontWeight.SemiBold, color = p.accentText)
                    T(S.flowWaitSkip, size = 12.sp, color = p.textSecondary)
                }
                "permission" -> {
                    // FlowSafety: what the step is about to do or where it connects; options are the buttons.
                    Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).background(if (p.dark) Color(0xFF1A1A1A) else Color(0xFFF6F6F6), RoundedCornerShape(4.dp))
                        .verticalScroll(rememberScrollState()).padding(8.dp)) {
                        T(q.default, size = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 60)
                    }
                }
                "show" -> {
                    // debug.show: every value, numbered.
                    T("${q.options.size} " + S.flowShowValues, size = 12.sp, color = p.textSecondary)
                    Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).background(if (p.dark) Color(0xFF1A1A1A) else Color(0xFFF6F6F6), RoundedCornerShape(4.dp))
                        .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(8.dp)) {
                        q.options.take(2000).forEachIndexed { i, v -> T("${i + 1}  $v", size = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 40) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (q.kind) {
                    "choose" -> {}
                    // Deny is the first (primary) button: Enter must never grant a permission.
                    "permission" -> { DialogButton(S.flowDeny, primary = true) { done(null) }; q.options.forEach { o -> DialogButton(o, primary = false) { done(o) } } }
                    "wait" -> DialogButton(S.flowContinue, primary = true) { done("skip") }
                    "show" -> { DialogButton(S.flowContinue, primary = true) { done("yes") }; DialogButton(S.flowCopyResult, primary = false) { copyText(q.options.joinToString("\n")) } }
                    else -> DialogButton(if (q.kind == "confirm") S.flowContinue else if (q.kind == "form") S.flowRun else (if (S.zh) "確定" else "OK"), primary = true) { done(when (q.kind) { "confirm" -> "yes"; "form" -> form.joinToString(FlowPrompt.SEP); else -> text }) }
                }
                if (q.kind != "permission") DialogButton(if (q.kind == "show") S.flowStop else if (S.zh) "取消" else "Cancel", primary = false) { done(if (q.kind == "wait") "skip" else null) }
            }
        }
    }
}
