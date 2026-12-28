package app.files

/**
 * Ready-made shortcuts for everyday file work (Shortcuts → Samples). They only use file, picture, video and
 * text actions: no scripts, programs or network. Whatever moves many files asks first, and nothing the person
 * made is deleted.
 */
internal fun practicalSamples(): List<Flow> {
    fun step(action: String, vararg args: Pair<String, Any?>, input: String = "", saveAs: String = "") = FlowStep(action, mapOf(*args), input = input, saveAs = saveAs)
    fun stopIfEmpty(en: String, zh: String) = step("stop.if", "when" to "empty", "message" to tr(en, zh))
    fun done(title: String, en: String, zh: String) = step("notify", "title" to title, "text" to tr(en, zh))
    val video = "ext:mp4;mkv;mov;webm;avi;m4v;ts;m2ts;wmv;flv"

    fun byType(ext: String, en: String, zh: String) = listOf(
        step("files.filter", "query" to ext, input = "var:files"), step("file.move", "to" to "{folder}\\" + tr(en, zh)))

    return listOf(
        Flow("builtin:organize", tr("Tidy this folder by type", "依類型整理此資料夾"),
            tr("Moves the files of the open folder into Pictures, Videos, Music, Documents, Archives and Installers. Asks first; folders and other files stay.",
                "把目前資料夾的檔案分到「圖片、影片、音樂、文件、壓縮檔、安裝程式」。會先確認；資料夾與其他類型的檔案不動。"), "broom",
            accepts = listOf("none"),
            steps = listOf(step("files.list", "folder" to "{folder}", "query" to "file:", saveAs = "files"), stopIfEmpty("No files here", "這裡沒有檔案"),
                step("ui.confirm", "message" to tr("Sort the {count} files in {folder} into folders by type?", "要把 {folder} 裡的 {count} 個檔案依類型分到子資料夾嗎？"))) +
                byType("ext:jpg;jpeg;png;gif;webp;bmp;heic;heif;tif;tiff;svg;avif;psd;raw;cr2;nef;arw;dng", "Pictures", "圖片") +
                byType(video, "Videos", "影片") + byType("ext:mp3;wav;flac;aac;ogg;m4a;wma;opus", "Music", "音樂") +
                byType("ext:pdf;doc;docx;odt;rtf;txt;md;xls;xlsx;ods;csv;ppt;pptx;odp;epub", "Documents", "文件") +
                byType("ext:zip;7z;rar;tar;gz;xz;bz2;zst;iso", "Archives", "壓縮檔") + byType("ext:exe;msi;msix;msixbundle;appx;appinstaller", "Installers", "安裝程式") +
                done(tr("Folder tidied", "整理完成"), "{folder}", "{folder}"), builtIn = true),
        Flow("builtin:duplicates", tr("Find duplicate files", "找出重複的檔案"),
            tr("Compares the contents of files over 100 KB here and in subfolders, then lists the extra copies and puts the list on the clipboard. Deletes nothing.",
                "比對此處與子資料夾中 100 KB 以上檔案的內容，列出多餘的副本並複製清單。不會刪除任何檔案。"), "fingerprint",
            accepts = listOf("none"),
            steps = listOf(step("files.list", "folder" to "{folder}", "query" to "file: size:>100kb", "recursive" to true), stopIfEmpty("No files over 100 KB here", "這裡沒有大於 100 KB 的檔案"),
                step("each", "steps" to listOf(step("file.hash", saveAs = "hash"), step("text.set", "text" to "{var.hash}|{var.item}", input = "nothing"))),
                step("list.sort"), step("text.join"),
                // Sorted, so equal files are neighbours: every line whose next line has the same hash is an extra copy.
                step("text.find", "find" to "([0-9a-f]{64})\\|([^\\n]*)(?=\\n\\1\\|)", "regex" to true, "group" to 2),
                stopIfEmpty("No duplicates found", "沒有重複的檔案"), step("clipboard.set"),
                step("debug.show", "title" to tr("{count} extra copies (list copied)", "{count} 個多餘的副本（清單已複製）"))), builtIn = true),
        Flow("builtin:number", tr("Rename and number", "重新命名並編號"),
            tr("Asks for a name and gives the selected files name_001, name_002, … in name order.", "詢問名稱，依檔名順序把選取的檔案命名為「名稱_001、名稱_002…」。"), "bolt",
            steps = listOf(step("files.selected"), step("files.filter", "query" to "file:"), step("files.sort", "by" to "name", saveAs = "files"), stopIfEmpty("Select some files first", "請先選取檔案"),
                step("ui.input", "label" to tr("New name", "新名稱"), "default" to "{date:yyyy-MM-dd}", saveAs = "name"),
                step("file.rename", "name" to "{var.name}_{item.index:000}.{item.ext}", input = "var:files"), step("app.navigate")), builtIn = true),
        Flow("builtin:date-prefix", tr("Put the date in front of names", "檔名前面加上日期"),
            tr("report.docx becomes 2026-01-31_report.docx (date modified). Names that already start with a date are left alone.", "report.docx 變成 2026-01-31_report.docx（修改日期）。已經以日期開頭的檔案不變。"), "bolt",
            steps = listOf(step("files.selected"), step("files.filter", "query" to "file: !regex:^\\d{4}-\\d{2}-\\d{2}"), stopIfEmpty("Nothing to rename", "沒有需要改名的檔案"),
                step("file.rename", "name" to "{item.modified:yyyy-MM-dd}_{item.name}"), step("app.navigate")), builtIn = true),
        Flow("builtin:backup", tr("Back up the selection", "備份選取的項目"),
            tr("Copies the selection into a new folder named after the date and time.", "把選取的項目複製到以日期時間命名的新資料夾。"), "archive",
            params = listOf(FlowParam("dest", tr("Backup folder", "備份資料夾"), "folder", tr("{documents}\\Backups", "{documents}\\備份"))),
            steps = listOf(step("files.selected"), stopIfEmpty("Select something first", "請先選取項目"), step("file.copy", "to" to "{param.dest}\\{date:yyyy-MM-dd HHmm}"),
                done(tr("Backed up", "備份完成"), "{count} items copied to {param.dest}", "已複製 {count} 個項目到 {param.dest}")), builtIn = true),
        Flow("builtin:clip-note", tr("Clipboard to today's note", "剪貼簿存到今天的筆記"),
            tr("Adds the text on the clipboard, with the time, to Documents\\Notes\\<date>.md.", "把剪貼簿的文字加上時間，附加到「文件\\筆記\\日期.md」。"), "bolt",
            accepts = listOf("none"),
            steps = listOf(step("clipboard.get"), step("text.test", "op" to "notEmpty"), stopIfEmpty("There is no text on the clipboard", "剪貼簿沒有文字"),
                step("text.template", "template" to "## {date:HH:mm}\n\n{item}\n"), step("file.writeText", "path" to tr("{documents}\\Notes\\{date:yyyy-MM-dd}.md", "{documents}\\筆記\\{date:yyyy-MM-dd}.md"), "append" to true),
                done(tr("Added to today's note", "已加入今天的筆記"), "{first}", "{first}")), builtIn = true),
        Flow("builtin:mail-photos", tr("Shrink photos and zip them", "照片縮小後打包"),
            tr("Makes 1600-pixel copies of the selected pictures and zips them onto the desktop, ready to send. The originals are not changed.", "把選取圖片的副本縮到 1600 像素，壓縮成桌面上的 zip 方便傳送。原圖不變。"), "image",
            steps = listOf(step("files.selected"), step("files.filter", "query" to "ext:jpg;jpeg;png;webp;bmp"), stopIfEmpty("No pictures selected", "選取的項目中沒有圖片"),
                step("image.resize", "max" to 1600, "to" to "{temp}\\FilesKmp-{date:yyyyMMdd-HHmmss}", saveAs = "small"),
                step("file.zip", "to" to tr("{desktop}\\Photos {date:yyyy-MM-dd HHmm}.zip", "{desktop}\\照片 {date:yyyy-MM-dd HHmm}.zip"), saveAs = "zip"),
                // Only the temporary copies made two steps above.
                step("file.delete", "recycle" to false, input = "var:small"),
                step("var.get", "name" to "zip"), step("app.navigate")), builtIn = true),
        Flow("builtin:video-25mb", tr("Shrink videos to 25 MB", "影片壓到 25 MB 以內"),
            tr("Makes a copy of each selected video small enough for mail and chat limits, next to the original.", "為選取的影片產生適合郵件與通訊軟體大小限制的副本，放在原檔旁。"), "video",
            steps = listOf(step("files.selected"), step("files.filter", "query" to video), stopIfEmpty("No videos selected", "選取的項目中沒有影片"),
                step("video.compress", "method" to "size", "sizeMB" to 24, "name" to "{item.stem}_25MB"), step("app.navigate")), builtIn = true),
        Flow("builtin:gif", tr("Video to GIF", "影片轉 GIF"),
            tr("Turns the selected videos, or a part of them, into looping GIFs. Asks for start, length, width and frames per second.", "把選取的影片（或其中一段）做成循環播放的 GIF。會詢問開始時間、長度、寬度與每秒張數。"), "video",
            params = listOf(FlowParam("start", tr("Start (seconds or m:ss)", "開始時間（秒或 分:秒）"), "text", "0"), FlowParam("length", tr("Length in seconds (empty = to the end)", "長度，秒（空白 = 到結尾）"), "text", "10"),
                FlowParam("width", tr("Width (px)", "寬度（px）"), "text", "640"), FlowParam("fps", tr("Frames per second", "每秒張數"), "text", "12")),
            steps = listOf(step("files.selected"), step("files.filter", "query" to video), stopIfEmpty("No videos selected", "選取的項目中沒有影片"),
                step("video.gif", "start" to "{param.start}", "length" to "{param.length}", "width" to "{param.width}", "fps" to "{param.fps}"), step("app.navigate")), builtIn = true),
        Flow("builtin:audio", tr("Save a video's sound as MP3", "影片轉存 MP3"),
            tr("Saves the sound of each selected video as an MP3 next to it.", "把選取影片的聲音存成 MP3，放在原檔旁。"), "music",
            steps = listOf(step("files.selected"), step("files.filter", "query" to video), stopIfEmpty("No videos selected", "選取的項目中沒有影片"),
                step("video.convert", "format" to "mp3", "quality" to "high"), step("app.navigate")), builtIn = true),
        Flow("builtin:unzip-each", tr("Extract each zip to its own folder", "每個 zip 解壓到自己的資料夾"),
            tr("Extracts all selected zip files, each into a folder with its name.", "一次解壓縮選取的所有 zip，各自放進同名資料夾。"), "archive",
            steps = listOf(step("files.selected"), step("files.filter", "query" to "ext:zip"), stopIfEmpty("No zip files selected", "選取的項目中沒有 zip"),
                step("file.unzip", "to" to "{item.parent}\\{item.stem}"), done(tr("Extracted", "解壓縮完成"), "{count} folders", "{count} 個資料夾")), builtIn = true),
        Flow("builtin:csv", tr("File list for Excel (CSV)", "檔案清單匯出成 Excel（CSV）"),
            tr("Writes name, type, size, date and path of every file here and in subfolders to a CSV file on the desktop.", "把此處與子資料夾所有檔案的名稱、類型、大小、日期與路徑，寫成桌面上的 CSV。"), "chart",
            accepts = listOf("none"),
            steps = listOf(step("files.list", "folder" to "{folder}", "query" to "file:", "recursive" to true), stopIfEmpty("No files here", "這裡沒有檔案"),
                step("text.template", "template" to "\"{item.name}\",\"{item.ext}\",\"{item.size}\",\"{item.modified:yyyy-MM-dd}\",\"{item}\""),
                // The mark in front tells Excel the text is UTF-8.
                step("list.add", "items" to "\uFEFF" + tr("Name,Type,Size,Modified,Path", "名稱,類型,大小,修改日期,路徑"), "at" to "start"),
                step("file.writeText", "path" to tr("{desktop}\\File list {date:yyyyMMdd-HHmm}.csv", "{desktop}\\檔案清單 {date:yyyyMMdd-HHmm}.csv")), step("app.navigate")), builtIn = true),
        Flow("builtin:md-links", tr("Copy as Markdown links", "複製成 Markdown 連結"),
            tr("Copies a Markdown link to each selected file, for notes and READMEs in the same folder.", "把選取的檔案複製成 Markdown 連結，可貼到同一資料夾的筆記或 README。"), "web",
            steps = listOf(step("files.selected"), step("files.filter", "query" to "file:"), stopIfEmpty("Select some files first", "請先選取檔案"),
                step("text.template", "template" to "- [{item.stem}](<{item.name}>)"), step("text.join"), step("clipboard.set"),
                step("notify", "title" to "Markdown", "text" to tr("Copied to the clipboard", "已複製到剪貼簿"))), builtIn = true),
    )
}

/** Where a sample is listed in the shortcut window. */
internal enum class SampleGroup(val zh: String, val en: String) {
    Tidy("整理檔案", "Tidy files"), Media("照片與影片", "Photos and videos"), Text("清單與筆記", "Lists and notes"), Tools("電腦與網路", "PC and web");
    val text get() = tr(en, zh)
}

internal fun sampleGroup(id: String): SampleGroup = when (id.removePrefix("builtin:")) {
    "webp", "photos-by-date", "mail-photos", "video-25mb", "audio", "gif" -> SampleGroup.Media
    "hash", "largest", "csv", "md-links", "clip-note" -> SampleGroup.Text
    "mail-files", "focus", "cli", "api", "battery", "screenshot" -> SampleGroup.Tools
    else -> SampleGroup.Tidy
}
