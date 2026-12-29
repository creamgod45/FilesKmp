# Changelog

[繁體中文](CHANGELOG.md) | English · [README](README.en.md) · [User guide](docs/USER-GUIDE.en.md)

Released entries are based on local Git tags and commit history. Dates are the corresponding commit dates. Unreleased changes are not necessarily available for download. The default build version is `appVersion` in `build.gradle.kts`.

## [1.6.0] — 2026-12-29

### Added

- `Ctrl+Z` takes back file operations: copy, move, rename, delete to the Recycle Bin, new items, zip and extract, up to 50 steps; also in the right-click menu of empty space. Undoing never overwrites something newer.
- Hold `Alt` while dragging to copy and give the new file another name if its name is taken.
- What's new covers every version since 1.3.0, and earlier versions can be expanded.

### Changed

- Files dropped in FilesKmp now replace those with the same name, and folders are merged, instead of being saved as "- Copy". The old file is only replaced once the new one is complete, and goes to the Recycle Bin. The drag label says how many files will be replaced. Moving within a drive and copying to another is unchanged.

### Fixed

- After a `Ctrl` shortcut, the next drag no longer copies as if `Ctrl` were still held.

## [1.5.1] — 2026-12-28

### Fixed

- Columns layout: switching hidden or system items on or off now updates every open column, not only the first, and the folders expanded in the sidebar.

## [1.5.0] — 2026-12-28

### Added

- Shared clipboard with Windows: files copied or cut in Explorer or other programs can be pasted here, and the other way round.
- `Ctrl+V` pastes into the pane or tab under the pointer. With the pointer elsewhere and several folders open, a small map asks where to paste (left/right or top/bottom pane, or another tab; keys `1`–`9`).
- Pasted or dropped text can be saved as Markdown, TXT, HTML, JSON, CSV, XML or YAML; pictures become PNG files and links `.url` files.
- Drag from the desktop, Explorer, browsers, mail attachments and archive windows onto any pane, folder or tab, and drag files out of the window.
- Folder sharing with Windows' own encrypted SMB 3 shares, for chosen accounts only and read-only by default; no SMB 1, guests or "Everyone".
- Items that failed to copy can be retried from the job card, or continued as administrator (Windows asks through UAC).
- With split panes, the right-click menu copies or moves straight to the other pane.
- Video to GIF from a video's right-click menu, with start, length, width and frames per second; your own shortcuts can use the new `video.gif` action.
- 13 built-in shortcuts: tidy by type, find duplicates, rename and number, date in front of names, backup, clipboard to note, shrink and zip photos, videos to 25 MB, video to GIF, video to MP3, extract each zip, file list CSV, and Markdown links.
- A Shortcuts submenu in the right-click menu that lists only those suiting the selection.

### Changed

- New icons for file types, folders and drives; programs and shortcuts show their own.
- Redesigned shortcut window: searchable groups, step cards, drag to reorder, insert between steps, undo and redo; settings asked before a run are now one form.
- Windows 11 style right-click menu: a row of buttons for common actions, and arrow-key navigation.
- Lower memory use: methods and measurements are in [docs/PERFORMANCE.md](docs/PERFORMANCE.md) (Chinese).
- Lists refresh when the window comes back to the front or another program changes the folder.
- Kotlin 2.5.0, Compose Multiplatform 1.13.0, coroutines 1.11.0, anthropic-java 3.27.0 and Gradle 9.9.4.

### Fixed

- A file without permission or in use no longer stops a whole copy, move, delete or zip: it is skipped, the rest is finished, and the reasons are listed.
- A move to another drive deletes a source only after a complete copy whose size matches, and never empties the target of a linked folder.
- Same-named files from different folders no longer overwrite each other when copied together.
- Opening a file whose name contains characters such as `&` can no longer run part of the name as a command.
- One failed file no longer stops a shortcut that handles several.
- The right-click menu stays in place while Windows' entries load, and keys pressed in a menu no longer reach the list behind it.
- Preview & clean for temporary files no longer removes files that were only just unpacked or copied there but carry an old modified date.
- A delete started while another is running waits its turn instead of being ignored.

## [1.4.1] — 2026-12-07

- Columns and Gallery layouts, dragging to the sidebar and split panes, mouse side buttons, operation progress, and drive hot-plug detection.

Source: tag `v1.4.1`, commit `d261925` (PR #5).

## [1.4.0] — 2026-12-05

- Adjusted the update information interface.

Source: tag `v1.4.0`, commit `ff3bf28`.

## [1.3.0] — 2026-11-08

### Added

- "Video & audio" shortcut actions (FFmpeg): convert video (webm → mp4, ts → mp4 and more; streams that fit the new format are copied, not re-encoded; optionally scaled down to 1080p, 720p, 480p and so on in the same pass), compress (by quality or to a target size), scale, video info, and custom FFmpeg arguments. The installer and the portable build include FFmpeg (BtbN's static GPL build).
- Quick Look shows the text, tables and slides of Word (.docx, .doc), OpenDocument (.odt, .ods, .odp) and PowerPoint (.pptx) files itself; Excel files use the installed Office preview first and the built-in table otherwise.
- Shortcuts can set custom fields (`meta.set`), file dates (`file.setDates`) and the read-only / hidden / archive / system attributes (`file.setAttributes`); the search syntax gains `field:Status=Pending` to filter by a custom field, and `file.detail` reads custom fields and the system and archive attributes.
- A running shortcut can be minimized to the task center, which shows its progress and latest log line and can bring it back or stop it.
- MSI installer artwork and product information, and local packaging scripts (`package.ps1`, `package.sh`).
- Chinese and English READMEs, user guides, and changelogs, with existing UI screenshots and a bilingual release template.

### Changed

- Shortcut AI assistant: when a check fails, the chat lists the actual problems and the assistant fixes them and retries; the spec includes worked designs (such as a video conversion with a chosen resolution and format).

### Fixed

- A maximized window no longer covers the taskbar (including on HiDPI displays).
- Long right-click menus in short windows open up or down to fit, and scroll when they still don't fit.
- Quick Look sizes Windows preview handlers in physical pixels and gives keyboard focus back to the file list after closing.

Source: tag `v1.3.0`, commit `8c78b57` (PR #4).

## [1.2.0] — 2026-11-05

### Added

- Expanded shortcut actions for text, dates, images, HTTP, apps, Windows, speech, email, and SMS, plus flow control and an action reference.
- AI-assisted workflow editing, provider configuration, tool permissions, and workflow checks.
- Custom keyboard bindings, conflict inspection, and settings/key migration reports with backups.

### Changed

- Background picture triggers are separate, combinable options, with migration from the old setting.

Source: tag `v1.2.0`, commit `32ef022` (PR #3).

## [1.0.1] — 2026-11-04

### Added

- Recycle Bin browsing and restoration, Quick Look, and Markdown previews.
- Shortcut workflows, instant search, and query syntax.
- Batch rename, safe deletion, and file metadata editing.
- Configurable Details columns and Git patch operations.

Source: tag `v1.0.1`, commit `a654e3f` (PR #2).

## [1.0.0] — 2026-11-04

### Added

- Initial tagged version: file browsing, tabs, split panes, layouts, tags, settings, customizable toolbar, thumbnails, and backgrounds.
- Windows MSI packaging and an application icon.
- Network locations and disk usage analysis/history.
- Qodana configuration and hidden/system file visibility support.

### Changed

- Rebuildable cache is managed separately from user settings and the program installation.

Source: tag `v1.0.0`, commit `c988a5d` (PR #1), and preceding initial commits.

[1.5.0]: https://github.com/creamgod45/FilesKmp/releases/tag/v1.5.0
[1.4.1]: https://github.com/creamgod45/FilesKmp/releases/tag/v1.4.1
[1.4.0]: https://github.com/creamgod45/FilesKmp/releases/tag/v1.4.0
[1.3.0]: https://github.com/creamgod45/FilesKmp/releases/tag/v1.3.0
[1.2.0]: https://github.com/creamgod45/FilesKmp/releases/tag/v1.2.0
[1.0.1]: https://github.com/creamgod45/FilesKmp/releases/tag/v1.0.1
[1.0.0]: https://github.com/creamgod45/FilesKmp/releases/tag/v1.0.0
