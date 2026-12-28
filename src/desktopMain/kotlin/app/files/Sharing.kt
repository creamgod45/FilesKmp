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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Folder sharing with Windows' own file server (SMB), set up the safe way: only named accounts that sign in
 * (never Everyone or Guest), SMB 3 encryption required for the share, and people only see what they may open.
 * Creating or stopping a share needs an administrator, so Windows asks (UAC).
 */
object Sharing {
    class Share(val name: String, val path: String, val encrypted: Boolean)
    /** [sid] identifies the account; the name is only for showing. */
    class Account(val name: String, val sid: String, val me: Boolean)
    class State(val shares: List<Share>, val accounts: List<Account>, val smb1: Boolean, val publicNetwork: Boolean, val computer: String)

    /** Read-only; needs no administrator. */
    fun load(): State? {
        val out = Fs.powershell(
            "Get-SmbShare | Where-Object { -not \$_.Special -and \$_.Path } | ForEach-Object { \"S`t\$(\$_.Name)`t\$(\$_.Path)`t\$(\$_.EncryptData)\" };" +
                "\$me=[Security.Principal.WindowsIdentity]::GetCurrent(); \"A`t\$(\$me.Name.Split('\\')[-1])`t\$(\$me.User.Value)`t1\";" +
                "Get-LocalUser | Where-Object { \$_.Enabled -and \$_.SID.Value -ne \$me.User.Value } | ForEach-Object { \"A`t\$(\$_.Name)`t\$(\$_.SID.Value)`t0\" };" +
                // Absent on current Windows (SMB 1 not installed); the driver's start type tells when it is.
                "\$d=Get-ItemProperty 'HKLM:\\SYSTEM\\CurrentControlSet\\Services\\LanmanServer\\Parameters' -Name SMB1 -ErrorAction SilentlyContinue; \"1`t\$(if(\$d){\$d.SMB1}else{0})`t`t\";" +
                "Get-NetConnectionProfile | ForEach-Object { \"N`t\$(\$_.NetworkCategory)`t`t\" }", 15_000) ?: return null
        val rows = out.lines().map { it.trimEnd('\r').split('\t') }.filter { it.size == 4 }
        if (rows.none { it[0] == "A" }) return null
        return State(
            rows.filter { it[0] == "S" }.map { Share(it[1], it[2], it[3].equals("True", true)) },
            rows.filter { it[0] == "A" }.map { Account(it[1], it[2], it[3] == "1") },
            smb1 = rows.any { it[0] == "1" && it[1].trim() == "1" },
            publicNetwork = rows.any { it[0] == "N" && it[1].trim() == "Public" },
            computer = System.getenv("COMPUTERNAME") ?: "localhost",
        )
    }

    /** What can be in a share name; anything else is refused before it gets near a script. */
    fun validName(n: String) = n.isNotBlank() && n.length <= 80 && !n.endsWith("$") && n.none { it < ' ' || it in "\\/[]:|<>+=;,*?\"%" } && n.lowercase() !in setOf("ipc", "pipe", "mailslot")
    private fun validSid(s: String) = Regex("S-1-\\d+(-\\d+)+").matches(s)

    fun createScript(name: String, path: String, sids: List<String>, write: Boolean, folderRights: List<String>): String {
        require(validName(name) && sids.isNotEmpty() && (sids + folderRights).all { validSid(it) })
        val q = Elevated::quote
        return buildString {
            append("\$ErrorActionPreference='Stop'\ntry {\n")
            append("function Acc(\$s){ (New-Object Security.Principal.SecurityIdentifier \$s).Translate([Security.Principal.NTAccount]).Value }\n")
            append("\$who=@(${sids.joinToString(",") { "(Acc '$it')" }})\n")
            append("New-SmbShare -Name ${q(name)} -Path ${q(path)} -${if (write) "ChangeAccess" else "ReadAccess"} \$who -EncryptData \$true -FolderEnumerationMode AccessBased -CachingMode None | Out-Null\n")
            // Only for accounts the person ticked: Windows also checks the folder's own permissions.
            folderRights.forEach { append("& \"\$env:SystemRoot\\System32\\icacls.exe\" ${q(path)} /grant '*$it:(OI)(CI)${if (write) "M" else "RX"}' | Out-Null\nif(\$LASTEXITCODE){ throw 'icacls' }\n") }
            append("exit 0 } catch { exit 2 }\n")
        }
    }

    fun stopScript(name: String) = "\$ErrorActionPreference='Stop'\ntry { Remove-SmbShare -Name ${Elevated.quote(name)} -Force; exit 0 } catch { exit 2 }\n"
}

@Composable
fun ShareDialog(s: AppState, path: String) {
    val p = LocalPalette.current
    var st by remember { mutableStateOf<Sharing.State?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) { val r = withContext(Dispatchers.IO) { Sharing.load() }; st = r; failed = r == null }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(safeName(Fs.displayName(path)).filter { it !in "[]+=;,%\\$" }.ifBlank { "Share" }) }
    var write by remember { mutableStateOf(false) }
    val chosen = remember { mutableStateMapOf<String, Boolean>() }
    var grant by remember { mutableStateOf(false) }
    fun run(script: String, done: (Sharing.State?) -> Boolean) {
        busy = true; message = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { Elevated.run(script, 3) }
            val now = withContext(Dispatchers.IO) { Sharing.load() }
            st = now; busy = false
            // What Windows reports now decides, not the script's word for it.
            message = when {
                done(now) -> null
                r == Elevated.Outcome.Declined -> tr("Cancelled: Windows needs an administrator's approval for this.", "已取消：這個動作需要系統管理員同意。")
                else -> tr("Windows couldn't change the share.", "Windows 無法變更共用設定。")
            }
        }
    }
    SmallDialog(560, tr("Share folder on the network", "在網路上分享資料夾"), { if (!busy) s.shareFor = null }) {
        T(path, size = 12.sp, color = p.textSecondary)
        Spacer(Modifier.height(12.dp))
        val state = st
        when {
            failed -> T(tr("Windows' file sharing service didn't answer.", "Windows 檔案共用服務沒有回應。"), color = p.danger, maxLines = 2)
            state == null -> BusyBar(Modifier.fillMaxWidth())
            else -> {
                val mine = state.shares.filter { it.path.trimEnd('\\').equals(path.trimEnd('\\'), true) }
                if (state.smb1) Notice(Icons.Outlined.Warning, p.danger, tr("SMB 1 is turned on on this PC. It is insecure: turn it off in Windows Features before sharing.", "這台電腦啟用了不安全的 SMB 1，請先到「Windows 功能」關閉再分享。"))
                if (state.publicNetwork) Notice(Icons.Outlined.Info, p.accent, tr("You are on a public network, where Windows blocks incoming sharing. At home or work, set the network to Private in Windows Settings.",
                    "目前是「公用」網路，Windows 會擋住外來連線。若在家中或公司，請到 Windows 設定把網路改為「私人」。"))
                mine.forEach { sh ->
                    val unc = "\\\\${state.computer}\\${sh.name}"
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).background(p.accent.copy(alpha = 0.08f), RoundedCornerShape(8.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.FolderShared, null, Modifier.size(22.dp), tint = p.accent)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T(unc)
                            T(if (sh.encrypted) tr("Shared, encrypted", "分享中，連線已加密") else tr("Shared, NOT encrypted (made outside this app)", "分享中，連線未加密（由其他程式建立）"), size = 12.sp, color = if (sh.encrypted) p.textSecondary else p.danger)
                        }
                        DialogButton(tr("Copy", "複製"), primary = false) { copyText(unc); s.toast = tr("Path copied", "已複製路徑") }
                        Spacer(Modifier.width(8.dp))
                        if (!busy) DialogButton(tr("Stop", "停止分享"), primary = false) { run(Sharing.stopScript(sh.name)) { now -> now != null && now.shares.none { it.name.equals(sh.name, true) } } }
                    }
                }
                if (mine.isEmpty()) {
                    T(tr("Share name", "共用名稱"), size = 12.sp, color = p.textSecondary)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth().height(36.dp).background(p.control, RoundedCornerShape(6.dp)).border(1.dp, p.controlStroke, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        T("\\\\${state.computer}\\", color = p.textTertiary)
                        BasicTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.text))
                    }
                    Spacer(Modifier.height(12.dp))
                    T(tr("Who can sign in to it", "允許登入的帳戶"), size = 12.sp, color = p.textSecondary)
                    state.accounts.forEach { a ->
                        CheckRow(a.name + if (a.me) tr(" (you)", "（您）") else "", chosen[a.sid] ?: a.me) { chosen[a.sid] = it }
                    }
                    Spacer(Modifier.height(8.dp))
                    CheckRow(tr("They can also change and delete files", "允許變更與刪除檔案"), write) { write = it }
                    val others = state.accounts.filter { !it.me && chosen[it.sid] == true }
                    if (others.isNotEmpty()) CheckRow(tr("Also give the other accounts access to the folder itself", "同時授予其他帳戶此資料夾本身的權限"), grant) { grant = it }
                    Spacer(Modifier.height(10.dp))
                    Notice(Icons.Outlined.Lock, p.accent, tr("Signing in with a Windows password is required (a PIN doesn't work over the network). Guests are never let in, and the connection is encrypted with SMB 3.",
                        "連線必須輸入 Windows 密碼（PIN 無法用於網路登入），不開放訪客，並以 SMB 3 加密連線。"))
                    val sids = state.accounts.filter { chosen[it.sid] ?: it.me }.map { it.sid }
                    val taken = state.shares.any { it.name.equals(name.trim(), true) }
                    if (taken) T(tr("That name is already in use.", "這個名稱已被使用。"), size = 12.sp, color = p.danger)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1f))
                        if (!busy && sids.isNotEmpty() && Sharing.validName(name.trim()) && !taken) DialogButton(tr("Share (asks for administrator)", "開始分享（需系統管理員同意）"), primary = true) {
                            val n = name.trim()
                            run(Sharing.createScript(n, path, sids, write, if (grant) others.map { it.sid } else emptyList())) { now -> now?.shares?.any { it.name.equals(n, true) && it.encrypted } == true }
                        }
                    }
                }
            }
        }
        if (busy) { Spacer(Modifier.height(8.dp)); BusyBar(Modifier.fillMaxWidth()) }
        message?.let { Spacer(Modifier.height(8.dp)); T(it, size = 12.sp, color = p.danger, maxLines = 3) }
        Spacer(Modifier.height(12.dp))
        Row { Spacer(Modifier.weight(1f)); DialogButton(S.close, primary = false) { if (!busy) s.shareFor = null } }
    }
}

@Composable
private fun Notice(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color, text: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).background(tint.copy(alpha = 0.08f), RoundedCornerShape(8.dp)).padding(10.dp)) {
        Icon(icon, null, Modifier.size(16.dp), tint = tint); Spacer(Modifier.width(8.dp)); T(text, size = 12.sp, maxLines = 5)
    }
}

@Composable
private fun CheckRow(label: String, on: Boolean, set: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Hover(Modifier.fillMaxWidth().height(32.dp), onClick = { set(!on) }) {
        Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (on) Icons.Filled.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null, Modifier.size(18.dp), tint = if (on) p.accent else p.textSecondary)
            Spacer(Modifier.width(10.dp)); T(label)
        }
    }
}
