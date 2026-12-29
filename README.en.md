<div align="center">

# FilesKmp

**A file manager that works as one with Windows**

Tabs, split panes, Quick Look, and shortcuts that do the work for you.

[繁體中文](README.md) · English

[Download](https://github.com/creamgod45/FilesKmp/releases) · [User guide](docs/USER-GUIDE.en.md) · [Changelog](CHANGELOG.en.md) · [Measurements (Chinese)](docs/PERFORMANCE.md)

<img src="docs/images/hero.webp" alt="The FilesKmp window: Cards layout and the details pane">

</div>

FilesKmp is a Windows file manager made with Kotlin and Compose Multiplatform. It uses Windows' own clipboard, drag and drop, permissions and network shares, so it mixes freely with Explorer. Windows only. The interface follows the system language: Traditional Chinese (as in these pictures) or English.

## Video to GIF from the right-click menu

Right-click a video → Shortcuts → Video to GIF, set the start, length, width and frames per second, and the GIF appears next to the video. Nothing else to install.

<div align="center"><img src="docs/images/video-to-gif.gif" alt="Right-clicking a video, choosing Video to GIF, filling in the settings and previewing the result"></div>

## Build your own shortcut

A shortcut is a stack of step cards: drag to reorder, insert an action anywhere, and undo with `Ctrl+Z`. Use a dry run to see what would happen before running it for real.

<div align="center"><img src="docs/images/shortcut-editor.gif" alt="Dragging steps, undoing, inserting an action and searching shortcuts"></div>

The right-click menu lists only the shortcuts that suit the selected files. Useful ones are built in:

| Tidy up | Photos and videos | Documents and lists |
| --- | --- | --- |
| Tidy this folder by type | **Video to GIF** | Clipboard to today's note |
| Find duplicate files (lists only, deletes nothing) | Shrink videos to 25 MB | File list for Excel (CSV) |
| Rename and number | Save a video's sound as MP3 | Copy as Markdown links |
| Put the date in front of names | Shrink photos and zip them | Compute and copy SHA-256 |
| Back up the selection | Sort photos by date taken | Extract each zip to its own folder |

<div align="center"><img src="docs/images/shortcuts.webp" alt="The shortcut window: grouped list on the left, step cards on the right"></div>

## Drop it where you want it

Drag from the desktop, Explorer, a browser, mail attachments or an archive straight onto a pane, folder or tab, and drag files out to other programs.

<div align="center"><img src="docs/images/drag-panes.gif" alt="Dragging a photo from the right pane into a folder on the left"></div>

- **Paste looks at the pointer.** `Ctrl+V` pastes into the pane under it. With the pointer elsewhere, a small map lets you choose a left/right or top/bottom pane, or another tab.
- **Text pastes too.** Save it as Markdown, TXT, HTML, JSON, CSV, XML or YAML; pictures become PNG files.
- **One failed file doesn't ruin the job.** Files without permission or in use are skipped and listed with the reason while the rest finishes; retry them, or continue as administrator.

## Easy on the eyes

<table>
<tr>
<td width="50%"><img src="docs/images/grid.webp" alt="Photo thumbnails in the Grid layout"><br>Large thumbnails</td>
<td width="50%"><img src="docs/images/gallery-dark.webp" alt="Gallery layout in the dark theme"><br>Gallery layout and dark theme</td>
</tr>
<tr>
<td><img src="docs/images/quicklook-dark.webp" alt="Quick Look showing a photo"><br>Press Space for Quick Look</td>
<td><img src="docs/images/markdown.webp" alt="Quick Look showing a Markdown document"><br>Previews Markdown, Office, PDF and code</td>
</tr>
<tr>
<td><img src="docs/images/split-dark.webp" alt="Side-by-side panes in the dark theme"><br>Split side by side or top and bottom</td>
<td><img src="docs/images/menu.webp" alt="Windows 11 style right-click menu"><br>Redesigned right-click menu</td>
</tr>
</table>

*The photos are drawings made for this demonstration.*

## And more

- **Safe folder sharing**: Windows' own encrypted SMB 3 shares, only for the accounts you choose and read-only by default; no SMB 1, guests or "Everyone".
- **Search**: names and paths, with extension, size, date, wildcard and regular expression filters.
- **File tools**: batch rename, ZIP creation and extraction, tags, metadata editing, disk usage analysis.
- **Lighter on memory**: the methods, the measurements and what did not get faster are in [the measurements](docs/PERFORMANCE.md) (Chinese).
- **Yours to shape**: customize the toolbar, keys, themes and background pictures; includes Git operations and an optional AI shortcut assistant.

Reference: [shortcut format and actions](docs/SHORTCUTS-SPEC.md), [interface and behavior notes](MECHANICS.md) (for developers).

## Install and launch

Choose a published build matching your computer's architecture from [GitHub Releases](https://github.com/creamgod45/FilesKmp/releases). These are packaging naming patterns; consult each release for its actual assets.

| Platform | Installer | Portable |
| --- | --- | --- |
| Windows x64 (Intel / AMD) | `FilesKmp-<version>-windows-x64.msi` | `FilesKmp-<version>-windows-x64-portable.zip` |
| Windows ARM64 | `FilesKmp-<version>-windows-arm64.msi` | `FilesKmp-<version>-windows-arm64-portable.zip` |

Run the MSI and follow the wizard, or extract the entire portable ZIP and launch `FilesKmp/FilesKmp.exe`. Keep the runtime and accompanying files together. Both packages include Java; users do not need to install it separately. The portable build still stores settings in your user profile.

Use PowerShell's `Get-FileHash <downloaded-file> -Algorithm SHA256` to compare a download with the release's SHA256SUMS. The packaging workflow currently does not configure code signing.

## Quick start

1. Choose a folder in the sidebar, or press `Ctrl+L` and enter a path.
2. Press `Ctrl+T` for a new tab or `Ctrl+Shift+S` for side-by-side panes.
3. Select files, then use `Ctrl+C` / `Ctrl+X` and `Ctrl+V` to copy or move them.
4. Press `Ctrl+F` to search, for example `ext:jpg;png`. Press `F1` to view and customize keyboard bindings.
5. Press `Ctrl+,` for Settings. The UI uses Traditional Chinese or English according to the system locale.

See the [user guide](docs/USER-GUIDE.en.md) for instructions and limitations. Features listed here describe the current source; older published builds may provide a subset.

## Build from source

Use Windows and a full JDK. Packaging looks for `jpackage.exe` from JDK 21 or later; CI uses JDK 25. Choose an x64 or ARM64 JDK matching the target architecture. The Gradle Wrapper is included; the first build needs access to dependency downloads. MSI packaging also needs WiX (CI uses 3.14.1).

```powershell
# Run during development
.\gradlew.bat run
# Build the application with its runtime: build/FilesKmp/FilesKmp.exe
.\gradlew.bat windowsApp
# Build an MSI in build/installers/
.\gradlew.bat windowsMsi -PappVersion=1.6.0
# Explicit packaging tool paths (replace with your actual locations)
.\gradlew.bat windowsMsi "-PjdkHome=C:\Java\jdk-25" "-PwixHome=C:\Tools\wix314"
```

`appVersion` in `build.gradle.kts` controls the application version and defaults to `1.6.0`. `package.json` exists for build integration; its version is not the application version source.

## Settings and issue reports

Settings, tags, and session data live in `%APPDATA%\FilesKmp`. Cache lives in `%LOCALAPPDATA%\FilesKmp\Cache`; disk history lives in `%LOCALAPPDATA%\FilesKmp\History`. Close the app before backing up its settings folder.

Report problems through [Issues](https://github.com/creamgod45/FilesKmp/issues), including the application version, Windows version and architecture, reproduction steps, and screenshots or error logs with personal information removed.
