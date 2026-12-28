package app.files

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.File

/** What a file is, for its icon: a symbol and a two-tone colour. */
enum class DocKind(val icon: ImageVector, val light: Color, val deep: Color) {
    Image(Icons.Filled.Image, Color(0xFF34C99A), Color(0xFF0E8F72)), Video(Icons.Filled.Movie, Color(0xFFA57BF2), Color(0xFF6B3FD0)),
    Audio(Icons.Filled.MusicNote, Color(0xFFFF7FA8), Color(0xFFD93A72)), Archive(Icons.Filled.FolderZip, Color(0xFFF5B93F), Color(0xFFC98208)),
    Pdf(Icons.Filled.PictureAsPdf, Color(0xFFFF6F61), Color(0xFFC9281C)), Word(Icons.Filled.Description, Color(0xFF4F9BF5), Color(0xFF1B5DBE)),
    Sheet(Icons.Filled.TableChart, Color(0xFF45C27A), Color(0xFF137A43)), Slides(Icons.Filled.Slideshow, Color(0xFFFF9361), Color(0xFFCB4A1E)),
    Code(Icons.Filled.Code, Color(0xFF52B7E8), Color(0xFF1474B4)), Text(Icons.AutoMirrored.Filled.Article, Color(0xFF8FA3BA), Color(0xFF566B84)),
    App(Icons.Filled.Terminal, Color(0xFF6E8BFF), Color(0xFF3A50C8)), Font(Icons.Filled.TextFields, Color(0xFF9D8BD8), Color(0xFF5F4BA8)),
    Disc(Icons.Filled.Album, Color(0xFF8E9BA8), Color(0xFF515D69)), Data(Icons.Filled.Storage, Color(0xFF55BDB4), Color(0xFF1E7F78)),
    Link(Icons.Filled.Link, Color(0xFF5AA9F0), Color(0xFF2169B8)), Other(Icons.AutoMirrored.Filled.InsertDriveFile, Color(0xFFA3AEBA), Color(0xFF6C7884));

    companion object {
        private val byExt: Map<String, DocKind> = buildMap {
            fun put(k: DocKind, exts: String) = exts.split(' ').forEach { put(it, k) }
            put(Image, "png jpg jpeg gif bmp webp svg ico heic heif tif tiff avif jfif psd raw cr2 nef arw dng ai"); put(Video, "mp4 mkv avi mov wmv webm m4v mpg mpeg flv 3gp m2ts")
            put(Audio, "mp3 wav flac aac ogg m4a wma opus mid"); put(Archive, "zip 7z rar tar gz xz bz2 zst cab"); put(Pdf, "pdf"); put(Word, "doc docx odt rtf pages")
            put(Sheet, "xls xlsx xlsm ods csv tsv numbers"); put(Slides, "ppt pptx odp key")
            put(Code, "kt kts java cs rs js mjs ts tsx jsx py c cpp cc h hpp go rb php swift lua sh html htm css scss vue sql gradle dart r pl")
            put(Data, "json xml yaml yml toml db sqlite sqlite3 parquet"); put(Text, "txt md log ini cfg conf env properties nfo srt")
            put(App, "exe msi msix msixbundle appx appinstaller bat cmd ps1 jar com scr"); put(Font, "ttf otf woff woff2 ttc"); put(Disc, "iso img vhd vhdx vmdk"); put(Link, "lnk url")
        }
        fun of(ext: String): DocKind = byExt[ext] ?: Other
    }
}

/**
 * A file's icon: at list sizes a coloured tile with the type's symbol (readable at 16 px); larger, a sheet
 * of paper with a folded corner, the symbol and the extension.
 */
@Composable
fun DocGlyph(ext: String, size: Dp) {
    val kind = DocKind.of(ext)
    val dark = LocalPalette.current.dark
    if (size < 30.dp) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val s = this.size.minDimension; val m = s * 0.04f
                drawRoundRect(Brush.linearGradient(listOf(kind.light, kind.deep), Offset.Zero, Offset(s, s)), Offset(m, m), Size(s - 2 * m, s - 2 * m), CornerRadius(s * 0.24f))
            }
            Icon(kind.icon, null, Modifier.size(size * 0.66f), tint = Color.White)
        }
        return
    }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = this.size.minDimension
            val l = s * 0.15f; val r = s * 0.85f; val t = s * 0.04f; val b = s * 0.96f; val c = s * 0.07f; val f = s * 0.22f
            val sheet = Path().apply {
                moveTo(l + c, t); lineTo(r - f, t); lineTo(r, t + f); lineTo(r, b - c); quadraticTo(r, b, r - c, b); lineTo(l + c, b)
                quadraticTo(l, b, l, b - c); lineTo(l, t + c); quadraticTo(l, t, l + c, t); close()
            }
            drawPath(sheet, Brush.verticalGradient(if (dark) listOf(Color(0xFFF1F4F8), Color(0xFFD3DAE2)) else listOf(Color.White, Color(0xFFEBEFF4)), t, b))
            drawPath(sheet, Color(0x26000000), style = androidx.compose.ui.graphics.drawscope.Stroke(s * 0.012f))
            drawPath(Path().apply { moveTo(r - f, t); lineTo(r - f, t + f - c); quadraticTo(r - f, t + f, r - f + c, t + f); lineTo(r, t + f); close() }, kind.light.copy(alpha = 0.55f))
            drawPath(Path().apply { moveTo(l, b - s * 0.24f); lineTo(r, b - s * 0.24f); lineTo(r, b - c); quadraticTo(r, b, r - c, b); lineTo(l + c, b); quadraticTo(l, b, l, b - c); close() },
                Brush.horizontalGradient(listOf(kind.light, kind.deep), l, r))
        }
        Icon(kind.icon, null, Modifier.size(size * 0.34f).offset(y = -size * 0.05f), tint = kind.deep)
        if (size >= 44.dp && ext.length in 1..5) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = size * 0.04f).height(size * 0.24f), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.text.BasicText(ext.uppercase(), maxLines = 1, style = androidx.compose.ui.text.TextStyle(color = Color.White, fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.13f).coerceAtLeast(8f).sp, lineHeight = (size.value * 0.13f).coerceAtLeast(8f).sp,
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both)))
        }
    }
}

/** Windows' own icon for programs and shortcuts, which carry their own picture. Read in the background. */
object NativeIcons {
    private val own = setOf("exe", "lnk", "url", "appref-ms", "msc", "cpl", "scr")
    private val cache = BitmapCache<String>(M.ICON_MEMORY_BYTES)
    fun trim() = cache.trim()
    private val io = Dispatchers.IO.limitedParallelism(2)
    fun has(item: FileItem) = !item.isDir && item.ext in own && !NetworkFs.isUnc(item.path)
    private fun bucket(px: Int) = when { px <= 32 -> 32; px <= 64 -> 64; else -> 256 }
    private fun key(item: FileItem, px: Int) = "${item.path}|${item.modified}|${bucket(px)}"
    fun cached(item: FileItem, px: Int): ImageBitmap? = cache[key(item, px)]

    suspend fun get(item: FileItem, px: Int): ImageBitmap? = cached(item, px) ?: withContext(io) {
        runCatching {
            val n = bucket(px)
            val icon = javax.swing.filechooser.FileSystemView.getFileSystemView().getSystemIcon(File(item.path), n, n) ?: return@withContext null
            val b = BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB)
            b.createGraphics().apply {
                setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                val img = (icon as? javax.swing.ImageIcon)?.image
                if (img != null) drawImage(img, 0, 0, n, n, null) else icon.paintIcon(null, this, 0, 0)
                dispose()
            }
            b.toComposeImageBitmap().also { cache[key(item, px)] = it }
        }.getOrNull()
    }
}

/** The icon for a file or folder without its thumbnail. */
@Composable
fun TypeIcon(item: FileItem, size: Dp, px: Int) {
    when {
        item.isDir && item.typeLabel == null && !NetworkFs.isServer(item.path) -> FolderGlyph(size)
        item.isDir -> Icon(iconFor(item), null, Modifier.size(size), tint = fileTint(item))
        NativeIcons.has(item) -> {
            val icon by produceState(NativeIcons.cached(item, px), item.path, item.modified, px) { if (value == null) value = NativeIcons.get(item, px) }
            icon?.let { Image(it, null, Modifier.size(size), filterQuality = FilterQuality.High) } ?: DocGlyph(item.ext, size)
        }
        else -> DocGlyph(item.ext, size)
    }
}
