<div align="center">

# FilesKmp

**和 Windows 合而為一的檔案管理器**

分頁、分割畫面、快速預覽，還有會幫你做事的捷徑。

繁體中文 · [English](README.en.md)

[下載](https://github.com/creamgod45/FilesKmp/releases) · [使用者手冊](docs/USER-GUIDE.zh-TW.md) · [更新紀錄](CHANGELOG.md) · [效能實測](docs/PERFORMANCE.md)

<img src="docs/images/hero.webp" alt="FilesKmp 主視窗：卡片檢視與詳細資料面板">

</div>

FilesKmp 是以 Kotlin 與 Compose Multiplatform 製作的 Windows 檔案管理器。它使用 Windows 自己的剪貼簿、拖放、權限與網路分享，因此可以和檔案總管混著用。僅支援 Windows。

## 影片轉 GIF，按右鍵就好

在影片上按右鍵 →「捷徑」→「影片轉 GIF」，設定開始時間、長度、寬度與每秒張數，做好的 GIF 會放在影片旁邊。不必安裝其他軟體。

<div align="center"><img src="docs/images/video-to-gif.gif" alt="在影片上按右鍵，選擇影片轉 GIF，填寫設定後產生 GIF 並預覽"></div>

## 自己拼一個捷徑

捷徑由一張張步驟卡片組成：拖曳就能換順序，步驟之間可以隨時插入新動作，做錯了按 `Ctrl+Z` 復原。先「試跑」看看會發生什麼事，再正式執行。

<div align="center"><img src="docs/images/shortcut-editor.gif" alt="拖曳步驟、復原、插入動作與搜尋捷徑"></div>

右鍵選單只會列出適合目前選取檔案的捷徑。內建的實用捷徑：

| 整理 | 照片與影片 | 文件與清單 |
| --- | --- | --- |
| 依類型整理此資料夾 | **影片轉 GIF** | 剪貼簿存到今天的筆記 |
| 找出重複的檔案（只列出，不刪除） | 影片壓到 25 MB 以內 | 檔案清單匯出成 Excel（CSV） |
| 重新命名並編號 | 影片轉存 MP3 | 複製成 Markdown 連結 |
| 檔名前面加上日期 | 照片縮小後打包 | 計算 SHA-256 並複製 |
| 備份選取的項目 | 相片依拍攝日期整理 | 每個 zip 解壓到自己的資料夾 |

<div align="center"><img src="docs/images/shortcuts.webp" alt="捷徑視窗：左側為分類清單，右側為步驟卡片"></div>

## 拖到哪裡，就放到哪裡

從桌面、檔案總管、瀏覽器、郵件附件或壓縮檔拖進來，直接放到想要的窗格、資料夾或分頁；也能拖出去給其他程式。

<div align="center"><img src="docs/images/drag-panes.gif" alt="把照片從右邊窗格拖到左邊的資料夾"></div>

- **貼上會看滑鼠在哪裡。** `Ctrl+V` 貼到滑鼠所在的窗格；滑鼠不在任何窗格上時，會顯示位置圖讓你選左右、上下分割或其他分頁。
- **貼上文字也可以。** 選擇存成 Markdown、TXT、HTML、JSON、CSV、XML 或 YAML；圖片存成 PNG。
- **一個檔案失敗，不會毀掉整個工作。** 沒有權限或使用中的檔案會略過並列出原因，其餘照常完成；可以重試，或以系統管理員身分繼續。

## 看得舒服

<table>
<tr>
<td width="50%"><img src="docs/images/grid.webp" alt="照片縮圖格狀檢視"><br>大縮圖，一眼找到照片</td>
<td width="50%"><img src="docs/images/gallery-dark.webp" alt="深色主題的圖庫檢視"><br>圖庫檢視與深色主題</td>
</tr>
<tr>
<td><img src="docs/images/quicklook-dark.webp" alt="以空白鍵快速預覽照片"><br>按空白鍵快速預覽</td>
<td><img src="docs/images/markdown.webp" alt="快速預覽 Markdown 文件"><br>Markdown、Office、PDF、程式碼都能預覽</td>
</tr>
<tr>
<td><img src="docs/images/split-dark.webp" alt="深色主題的左右分割畫面"><br>左右或上下分割</td>
<td><img src="docs/images/menu.webp" alt="Windows 11 風格的右鍵選單"><br>重新設計的右鍵選單</td>
</tr>
</table>

*照片均為示範用的繪製圖片。*

## 更多功能

- **安全的資料夾分享**：使用 Windows 內建的 SMB 3 加密分享，只開放給你指定的帳號，預設唯讀；不使用 SMB 1、訪客或「Everyone」。
- **搜尋**：檔名與路徑，加上副檔名、大小、日期、萬用字元與正規表示式條件。
- **檔案工具**：批次重新命名、ZIP 壓縮與解壓縮、標籤、中繼資料編輯、磁碟空間分析。
- **更省記憶體**：做法、實測數字與沒有變快的部分，都寫在[效能實測](docs/PERFORMANCE.md)。
- **照你的習慣**：工具列、快速鍵、主題與背景圖片都能自訂；含 Git 操作與選用的 AI 捷徑助手。

進階資料：[捷徑格式與動作參考](docs/SHORTCUTS-SPEC.md)、[介面與行為研究筆記](MECHANICS.md)（開發參考）。

## 安裝與啟動

從 [GitHub Releases](https://github.com/creamgod45/FilesKmp/releases) 選擇符合電腦架構的已發布版本。下列為封裝命名格式，實際檔案依各 Release 為準。

| 平台 | 安裝版 | 免安裝版 |
| --- | --- | --- |
| Windows x64（Intel / AMD） | `FilesKmp-<版本>-windows-x64.msi` | `FilesKmp-<版本>-windows-x64-portable.zip` |
| Windows ARM64 | `FilesKmp-<版本>-windows-arm64.msi` | `FilesKmp-<版本>-windows-arm64-portable.zip` |

安裝版執行 MSI 後依精靈操作；免安裝版須完整解壓縮，再執行 `FilesKmp/FilesKmp.exe`，並保留同目錄的 runtime 等檔案。兩種封裝均內含 Java runtime，使用者不需另裝 Java。免安裝版仍會將設定寫入使用者資料夾。

可用 PowerShell 的 `Get-FileHash <下載檔案> -Algorithm SHA256` 與該版本的 SHA256SUMS 比對。封裝流程目前未設定程式碼簽章。

## 快速開始

1. 從側邊欄選擇資料夾，或按 `Ctrl+L` 輸入路徑。
2. 按 `Ctrl+T` 開新分頁，或按 `Ctrl+Shift+S` 分割為左右畫面。
3. 選取檔案後以 `Ctrl+C`／`Ctrl+X` 與 `Ctrl+V` 複製或移動。
4. 按 `Ctrl+F` 搜尋，例如 `ext:jpg;png`；按 `F1` 查看與調整快速鍵。
5. 按 `Ctrl+,` 開啟設定。介面會依系統語言環境顯示繁體中文或英文。

完整操作與限制請見[使用者手冊](docs/USER-GUIDE.zh-TW.md)。此處列的是目前原始碼功能；較舊的已發布版本可能尚未包含全部功能。

## 從原始碼建置

在 Windows 使用完整 JDK；封裝程式尋找 JDK 21 以上的 `jpackage.exe`，CI 使用 JDK 25。請使用與目標平台相符的 x64 或 ARM64 JDK。Gradle Wrapper 已包含於專案，首次建置需能下載相依套件。MSI 封裝另需 WiX（CI 使用 3.14.1）。

```powershell
# 開發啟動
.\gradlew.bat run
# 建置含 runtime 的應用程式：build/FilesKmp/FilesKmp.exe
.\gradlew.bat windowsApp
# 建置 MSI：build/installers/
.\gradlew.bat windowsMsi -PappVersion=1.5.1
# 指定封裝工具位置（請換成實際路徑）
.\gradlew.bat windowsMsi "-PjdkHome=C:\Java\jdk-25" "-PwixHome=C:\Tools\wix314"
```

版本以 `build.gradle.kts` 的 `appVersion` 為準，預設 `1.5.1`。`package.json` 僅供建置整合使用，其版本不是應用程式版本來源。

## 設定與回報問題

設定、標籤及工作階段儲存在 `%APPDATA%\FilesKmp`；快取位於 `%LOCALAPPDATA%\FilesKmp\Cache`，磁碟歷史位於 `%LOCALAPPDATA%\FilesKmp\History`。關閉程式後備份設定資料夾，可保留個人設定。

請透過 [Issues](https://github.com/creamgod45/FilesKmp/issues) 附上應用程式版本、Windows 版本與架構、重現步驟及經遮蔽個資的截圖或錯誤記錄。
