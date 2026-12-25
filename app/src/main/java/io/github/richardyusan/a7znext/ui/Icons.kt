package io.github.richardyusan.a7znext.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private class IconScope(val b: ImageVector.Builder) {
    fun fill(d: String, color: Color, evenOdd: Boolean = false) = fill(d, SolidColor(color), evenOdd)
    fun fill(d: String, brush: Brush, evenOdd: Boolean = false) {
        b.addPath(addPathNodes(d), fill = brush, pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero)
    }
    fun line(d: String, color: Color = Color.Black, width: Float = 2f) {
        b.addPath(
            addPathNodes(d), stroke = SolidColor(color), strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }
    /** shape with thin outline as in the original toolbar */
    fun shape(d: String, brush: Brush, border: Color) {
        b.addPath(addPathNodes(d), fill = brush, stroke = SolidColor(border), strokeLineWidth = 1.2f, strokeLineJoin = StrokeJoin.Round)
    }
}

private fun icon(size: Float, block: IconScope.() -> Unit): ImageVector =
    ImageVector.Builder(defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size)
        .also { IconScope(it).block() }.build()

/** One color icon 24 x 24 from lines. The color is changed with tint. */
private fun lineIcon(vararg d: String) = icon(24f) { d.forEach { line(it) } }

private fun vertical(top: Long, bottom: Long, y1: Float = 4f, y2: Float = 28f) = Brush.verticalGradient(listOf(Color(top), Color(bottom)), y1, y2)

object Icons {
    // ---------- toolbar of 7-Zip: same signs and colors as in the original program ----------

    val Add by lazy { icon(32f) { shape("M12.5,4h7v8.500h8.500v7h-8.500v8.500h-7v-8.500h-8.500v-7h8.500z", vertical(0xFF4BE06A, 0xFF12A52E), Color(0xFF0B6B1E)) } }
    val Extract by lazy { icon(32f) { shape("M4,12h24v8h-24z", vertical(0xFF5B7BFF, 0xFF1630D8, 12f, 20f), Color(0xFF0A1A86)) } }
    val Test by lazy { icon(32f) { shape("M4,10.500h7.500l4.500,5.500l4.500,-5.500h7.500l-12,14.500z", vertical(0xFF7BF3FF, 0xFF14B7DC, 10f, 25f), Color(0xFF0B6C86)) } }
    val Copy by lazy {
        icon(32f) {
            shape("M3,12.500h3.200v7h-3.200z M7.600,12.500h2.800v7h-2.800z", vertical(0xFF3CC7C0, 0xFF0B8883, 12f, 20f), Color(0xFF064E4B))
            shape("M11.800,12.500h5.700v-6.500l11.500,10l-11.500,10v-6.500h-5.700z", vertical(0xFF3CC7C0, 0xFF0B8883, 6f, 26f), Color(0xFF064E4B))
        }
    }
    val Move by lazy { icon(32f) { shape("M3,12.500h14.500v-6.500l11.500,10l-11.500,10v-6.500h-14.500z", vertical(0xFF5563D6, 0xFF1A237E, 6f, 26f), Color(0xFF0D124F)) } }
    val Delete by lazy {
        icon(32f) { shape("M5,8.500l3.500,-3.500l7.500,7.500l7.500,-7.500l3.500,3.500l-7.500,7.500l7.500,7.500l-3.500,3.500l-7.500,-7.500l-7.500,7.500l-3.500,-3.500l7.500,-7.500z", vertical(0xFFFF6B61, 0xFFD91C15, 5f, 27f), Color(0xFF86100B)) }
    }
    val Info by lazy {
        icon(32f) {
            shape("M13,4h6v5.500h-6z", vertical(0xFFFFE34D, 0xFFF5B800, 4f, 28f), Color(0xFF7A5C00))
            shape("M11,12h8v12.500h2.500v3.500h-11v-3.500h2.500v-9h-2z", vertical(0xFFFFE34D, 0xFFF5B800, 4f, 28f), Color(0xFF7A5C00))
        }
    }

    // ---------- files ----------

    private const val FOLDER_BACK = "M4,11a4,4 0 0 1 4,-4h9.500a4,4 0 0 1 2.800,1.200l2.900,2.800h16.800a4,4 0 0 1 4,4v22a4,4 0 0 1 -4,4h-32a4,4 0 0 1 -4,-4z"
    private const val FOLDER_FRONT = "M4,17h40v20a4,4 0 0 1 -4,4h-32a4,4 0 0 1 -4,-4z"
    val Folder by lazy {
        icon(48f) {
            fill(FOLDER_BACK, Color(0xFFE59A12))
            fill(FOLDER_FRONT, vertical(0xFFFFDC73, 0xFFFFC02E, 17f, 41f))
        }
    }

    /** ".." */
    val FolderUp by lazy {
        icon(48f) {
            fill(FOLDER_BACK, Color(0xFFE59A12))
            fill(FOLDER_FRONT, vertical(0xFFFFDC73, 0xFFFFC02E, 17f, 41f))
            fill("M24,20l8.500,9h-5.500v8h-6v-8h-5.500z", Color(0xFF12852B))
        }
    }

    private const val PAGE = "M10,7a3,3 0 0 1 3,-3h15l10,10v27a3,3 0 0 1 -3,3h-22a3,3 0 0 1 -3,-3z"
    private fun page(block: IconScope.() -> Unit) = icon(48f) {
        fill(PAGE, vertical(0xFFFFFFFF, 0xFFE9EEF6, 4f, 44f))
        line("M10,7a3,3 0 0 1 3,-3h15l10,10v27a3,3 0 0 1 -3,3h-22a3,3 0 0 1 -3,-3z", Color(0xFF9FB0C8), 1.6f)
        fill("M28,4l10,10h-8a2,2 0 0 1 -2,-2z", Color(0xFFB9C7DB))
        block()
    }

    val File by lazy { page { } }
    val TextFile by lazy { page { for (y in listOf(20, 25, 30, 35)) line("M16,${y}h${if (y == 35) 9 else 16}", Color(0xFF5C8FD6), 2.2f) } }
    val CodeFile by lazy { page { line("M21,23l-6,6l6,6 M27,23l6,6l-6,6", Color(0xFF1B8A5A), 2.8f) } }
    val ImageFile by lazy {
        page {
            fill("M14,20h20v17h-20z", Color(0xFF8FD3FF))
            fill("M14,37l7,-9l4.500,5l3,-3l5.500,7z", Color(0xFF2E9E5B))
            fill("M29,22.500a2.200,2.200 0 1,0 0.010,0z", Color(0xFFFFC02E))
        }
    }
    val AudioFile by lazy { page { fill("M22,20l10,-2.500v14a3.800,3.200 0 1,1 -2.500,-3v-6.500l-5,1.200v10.300a3.800,3.200 0 1,1 -2.500,-3z", Color(0xFF8E44C9)) } }
    val VideoFile by lazy { page { fill("M14,20h20a1,1 0 0 1 1,1v14a1,1 0 0 1 -1,1h-20a1,1 0 0 1 -1,-1v-14a1,1 0 0 1 1,-1z", Color(0xFFE0483E)); fill("M21,23.500l8,4.500l-8,4.500z", Color.White) } }
    val AppFile by lazy {
        page {
            fill("M15,33a9,9 0 0 1 18,0z", Color(0xFF3DDC84))
            line("M18.500,24l-2,-3.200 M29.500,24l2,-3.200", Color(0xFF3DDC84), 1.8f)
            fill("M20,28.200a1.200,1.200 0 1,0 0.010,0z M28,28.200a1.200,1.200 0 1,0 0.010,0z", Color.White)
        }
    }
    val PdfFile by lazy { page { fill("M13,22h22a1.500,1.500 0 0 1 1.500,1.500v10a1.500,1.500 0 0 1 -1.500,1.500h-22a1.500,1.500 0 0 1 -1.500,-1.500v-10a1.500,1.500 0 0 1 1.500,-1.500z", Color(0xFFD6302A)) } }

    /** Folder with zipper. The text with type is added in [FileIcon]. */
    val Archive by lazy {
        icon(48f) {
            fill(FOLDER_BACK, Color(0xFFD98200))
            fill(FOLDER_FRONT, vertical(0xFFFFE066, 0xFFFFB300, 17f, 41f))
            for (y in 0..5) fill("M${if (y % 2 == 0) 10 else 13},${8 + y * 4}h4v2.400h-4z", Color(0xFF1B2140))
            fill("M10,33h7v6a2,2 0 0 1 -2,2h-3a2,2 0 0 1 -2,-2z", Color(0xFF1B2140))
        }
    }

    // ---------- places ----------

    val Phone by lazy {
        icon(48f) {
            fill("M13,7a4,4 0 0 1 4,-4h14a4,4 0 0 1 4,4v34a4,4 0 0 1 -4,4h-14a4,4 0 0 1 -4,-4z", Color(0xFF39415F))
            fill("M16,9h16v28h-16z", vertical(0xFF7CC8FF, 0xFF2F86E0, 9f, 37f))
            fill("M22,40.500h4v1.500h-4z", Color(0xFFC5CDDC))
        }
    }
    val SdCard by lazy {
        icon(48f) {
            fill("M12,8a4,4 0 0 1 4,-4h13l8,8v28a4,4 0 0 1 -4,4h-17a4,4 0 0 1 -4,-4z", vertical(0xFF5AA9F2, 0xFF1E63B8, 4f, 44f))
            for (x in listOf(16, 21, 26)) fill("M$x,8h3v8h-3z", Color(0xFFFFE08A))
        }
    }
    val Device by lazy {
        icon(48f) {
            fill("M6,28a4,4 0 0 1 4,-4h28a4,4 0 0 1 4,4v8a4,4 0 0 1 -4,4h-28a4,4 0 0 1 -4,-4z", Color(0xFF5B6684))
            fill("M12,10h24l5,14h-34z", Color(0xFFAAB6CE))
            fill("M33,30.500a2,2 0 1,0 0.010,0z", Color(0xFF3DDC84))
            fill("M12,31h14v3h-14z", Color(0xFFC5CDDC))
        }
    }
    val Root by lazy {
        icon(48f) {
            fill("M24,3l17,6v13c0,11 -7,18.500 -17,23c-10,-4.500 -17,-12 -17,-23v-13z", vertical(0xFFFF7A6E, 0xFFC62828, 3f, 45f))
            line("M17,31l14,-14 M17,17l14,14", Color.White, 3.4f)
            line("M24,13v22", Color.White, 3.4f)
        }
    }
    private fun special(block: IconScope.() -> Unit) = icon(48f) {
        fill(FOLDER_BACK, Color(0xFFE59A12))
        fill(FOLDER_FRONT, vertical(0xFFFFDC73, 0xFFFFC02E, 17f, 41f))
        block()
    }
    private val brown = Color(0xFF8A5200)
    val FolderDownload by lazy { special { line("M24,21v11 M19,28l5,5l5,-5 M17,37h14", brown, 2.8f) } }
    val FolderImage by lazy { special { line("M15,23h18v13h-18z M16,35l5.500,-6l4,4l2.500,-2.500l4,4.500", brown, 2.2f) } }
    val FolderText by lazy { special { line("M16,24h16 M16,29h16 M16,34h10", brown, 2.6f) } }
    val FolderMusic by lazy { special { line("M21,34v-11l9,-2v11", brown, 2.4f); fill("M18.500,31.500a2.800,2.800 0 1,0 0.010,0z M27.500,29.500a2.800,2.800 0 1,0 0.010,0z", brown) } }
    val FolderVideo by lazy { special { fill("M19.500,22l12,7l-12,7z", brown) } }

    // ---------- one color icons ----------

    val Up by lazy { lineIcon("M12,20V5 M5.500,11.500L12,5l6.500,6.500") }
    val Back by lazy { lineIcon("M20,12H5 M11.500,5.500L5,12l6.500,6.500") }
    val ChevronDown by lazy { lineIcon("M6,9.500l6,6l6,-6") }
    val ChevronRight by lazy { lineIcon("M9.500,6l6,6l-6,6") }
    val SortUp by lazy { lineIcon("M7,14l5,-5l5,5") }
    val SortDown by lazy { lineIcon("M7,10l5,5l5,-5") }
    val Close by lazy { lineIcon("M6,6l12,12 M18,6l-12,12") }
    val Check by lazy { lineIcon("M5,12.500l4.500,4.500l9.500,-10") }
    val SelectAll by lazy { lineIcon("M4,7V5.500A1.500,1.500 0 0 1 5.500,4H7 M10.500,4h3 M17,4h1.500A1.500,1.500 0 0 1 20,5.500V7 M20,10.500v3 M20,17v1.500a1.500,1.500 0 0 1 -1.500,1.500H17 M13.500,20h-3 M7,20H5.500A1.500,1.500 0 0 1 4,18.500V17 M4,13.500v-3 M8.500,12.300l2.300,2.300l4.700,-5") }
    val More by lazy { icon(24f) { for (y in listOf(5, 12, 19)) fill("M12,${y - 1.8f}a1.800,1.800 0 1,0 0.010,0z", Color.Black) } }
    val Search by lazy { lineIcon("M10.500,4.500a6,6 0 1,0 0.010,0z M15,15l5,5") }
    val Share by lazy { lineIcon("M15.500,6.500L8.500,10.700 M8.500,13.300l7,4.200 M18,3.500a2.300,2.300 0 1,0 0.010,0z M6,9.700a2.300,2.300 0 1,0 0.010,0z M18,15.900a2.300,2.300 0 1,0 0.010,0z") }
    val Trash by lazy { lineIcon("M4.500,7h15 M9,7V4.500h6V7 M6.500,7l1,13h9l1,-13 M10.300,11v5.500 M13.700,11v5.500") }
    val Rotate by lazy { lineIcon("M19.500,12a7.500,7.500 0 1 1 -2.300,-5.400 M19.500,3.500v4h-4") }
    val InfoLine by lazy { lineIcon("M12,3.500a8.500,8.500 0 1,0 0.010,0z M12,11v5.500 M12,7.600v0.100") }
    val Question by lazy { lineIcon("M12,3.500a8.500,8.500 0 1,0 0.010,0z M9.500,9.800a2.500,2.500 0 1 1 3.700,2.200c-0.800,0.450 -1.200,0.900 -1.200,1.800 M12,16.400v0.100") }
    val OpenIn by lazy { lineIcon("M10,5H6A1.500,1.500 0 0 0 4.500,6.500v11.500A1.500,1.500 0 0 0 6,19.500h11.500a1.500,1.500 0 0 0 1.500,-1.500v-4 M13.500,4.500h6v6 M19,5l-8.500,8.500") }
    val Save by lazy { lineIcon("M5,4.500h11l3.500,3.500v10.500a1,1 0 0 1 -1,1h-13.500a1,1 0 0 1 -1,-1v-13a1,1 0 0 1 1,-1z M8,4.500v4.500h7V4.500 M7.500,19.500v-6h9v6") }
    val Undo by lazy { lineIcon("M9,5L4.500,9.500L9,14 M5,9.500h9.500a5,5 0 0 1 0,10H9") }
    val Redo by lazy { lineIcon("M15,5l4.500,4.500L15,14 M19,9.500H9.500a5,5 0 0 0 0,10H15") }
    val Eye by lazy { lineIcon("M2.500,12C5,7.500 8.300,5.500 12,5.500s7,2 9.500,6.500c-2.500,4.500 -5.800,6.500 -9.500,6.500S5,16.500 2.500,12z M12,9.200a2.800,2.800 0 1,0 0.010,0z") }
    val EyeOff by lazy { lineIcon("M4,4l16,16 M9.500,5.800C10.300,5.600 11.100,5.500 12,5.500c3.700,0 7,2 9.500,6.500c-0.800,1.500 -1.800,2.700 -2.800,3.700 M6.300,7.300C4.900,8.400 3.600,10 2.500,12c2.500,4.500 5.800,6.500 9.500,6.500c1.500,0 3,-0.300 4.300,-1 M10,10a2.800,2.800 0 0 0 4,4") }
    val Paste by lazy { lineIcon("M8.500,5H6.500A1.500,1.500 0 0 0 5,6.500v12A1.500,1.500 0 0 0 6.500,20h11a1.500,1.500 0 0 0 1.500,-1.500v-12A1.500,1.500 0 0 0 17.500,5h-2 M8.500,3.500h7v3.500h-7z") }
    val Star by lazy { lineIcon("M12,4l2.500,5.200l5.700,0.800l-4.100,4l1,5.700L12,17l-5.100,2.700l1,-5.700l-4.100,-4l5.700,-0.800z") }
    val Edit by lazy { lineIcon("M4.500,19.500l1,-4.500L16,4.500l3.500,3.500L9,18.500z M13.500,7l3.500,3.500") }
    val Refresh by lazy { lineIcon("M19,8a7.800,7.800 0 0 0 -14.500,2 M5,16a7.800,7.800 0 0 0 14.500,-2 M19.500,3.500v5h-5 M4.500,20.500v-5h5") }
    val Lock by lazy { lineIcon("M6,10.500h12a1,1 0 0 1 1,1v7.500a1,1 0 0 1 -1,1h-12a1,1 0 0 1 -1,-1v-7.500a1,1 0 0 1 1,-1z M8,10.500V8a4,4 0 0 1 8,0v2.500 M12,14.500v2") }
    val Play by lazy { lineIcon("M8,5l11,7l-11,7z") }
    val Panels by lazy { lineIcon("M4,5h16v14h-16z M12,5v14") }
    val KeyLeft by lazy { lineIcon("M14.500,6l-6,6l6,6") }
}
