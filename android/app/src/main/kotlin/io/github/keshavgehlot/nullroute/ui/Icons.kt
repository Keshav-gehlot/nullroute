package io.github.keshavgehlot.nullroute.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** One 24 dp line icon set, drawn for this app: 1.8 stroke, round ends, no icon library to ship. */
object Ic {
    private fun line(path: String, mirror: Boolean = false, filled: Boolean = false): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f, autoMirror = mirror)
            .addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = if (filled) 1.4f else 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ).build()

    val Back by lazy { line("M19 12H5M11 6l-6 6 6 6", mirror = true) }
    val Forward by lazy { line("M5 12h14M13 6l6 6-6 6", mirror = true) }
    val Reload by lazy { line("M19.5 12a7.5 7.5 0 1 1-2.3-5.4L19.5 9M19.5 4.5V9H15") }
    val Close by lazy { line("M6 6l12 12M18 6L6 18") }
    val More by lazy {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).addPath(
            pathData = PathParser().parsePathString("M12 5.2v.01M12 12v.01M12 18.8v.01").toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = 3f, strokeLineCap = StrokeCap.Round,
        ).build()
    }
    val Plus by lazy { line("M12 5v14M5 12h14") }
    val Lock by lazy { line("M8 11V8a4 4 0 0 1 8 0v3M6.5 11h11a1.5 1.5 0 0 1 1.5 1.5v6a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 18.5v-6A1.5 1.5 0 0 1 6.5 11z") }
    val Warning by lazy { line("M12 4.5L21 19.5H3L12 4.5zM12 10.5v4M12 17v.01") }
    val Search by lazy { line("M10.5 17.5a7 7 0 1 0 0-14 7 7 0 0 0 0 14zM15.6 15.6l4.9 4.9") }
    private const val STAR = "M12 3.8l2.5 5.2 5.7.8-4.1 4 1 5.7L12 16.8l-5.1 2.7 1-5.7-4.1-4 5.7-.8z"
    val Star by lazy { line(STAR) }
    val StarFilled by lazy { line(STAR, filled = true) }
    val Share by lazy { line("M12 15V4M8 7.5L12 3.5l4 4M7 11H5.5A1.5 1.5 0 0 0 4 12.5v6A1.5 1.5 0 0 0 5.5 20h13a1.5 1.5 0 0 0 1.5-1.5v-6a1.5 1.5 0 0 0-1.5-1.5H17") }
    val Download by lazy { line("M12 4v11M7.5 11l4.5 4.5 4.5-4.5M5 20h14") }
    val History by lazy { line("M4.5 12a7.5 7.5 0 1 0 2.3-5.4L4.5 9M4.5 4.5V9H9M12 8v4.5l3 1.8") }
    val Bookmark by lazy { line("M6.5 4h11a.5.5 0 0 1 .5.5V20l-6-4.2L6 20V4.5a.5.5 0 0 1 .5-.5z") }
    val Tune by lazy { line("M4 7h9M17 7h3M4 17h3M11 17h9M17 7a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM11 17a2 2 0 1 1-4 0 2 2 0 0 1 4 0z") }
    val Mask by lazy { line("M3.5 8.5c3-1.5 5.7-1.5 8.5 0 2.8-1.5 5.5-1.5 8.5 0 .4 4.9-1.5 8.3-4.5 8.3-1.9 0-2.7-1.7-4-1.7s-2.1 1.7-4 1.7c-3 0-4.9-3.4-4.5-8.3zM7 11.9c1.1-.9 2.3-.9 3.3.2M13.7 12.1c1-1.1 2.2-1.1 3.3-.2") }
    val Desktop by lazy { line("M4.5 5h15A1.5 1.5 0 0 1 21 6.5v8a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 14.5v-8A1.5 1.5 0 0 1 4.5 5zM9 20h6M12 16v4") }
    val Copy by lazy { line("M10 9h8.5a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1-1.5 1.5H10a1.5 1.5 0 0 1-1.5-1.5v-8A1.5 1.5 0 0 1 10 9zM15.5 9V5.5A1.5 1.5 0 0 0 14 4H5.5A1.5 1.5 0 0 0 4 5.5V14a1.5 1.5 0 0 0 1.5 1.5h3") }
    val Edit by lazy { line("M4 20l1-4.2L16.3 4.5a1.5 1.5 0 0 1 2.1 0l1.1 1.1a1.5 1.5 0 0 1 0 2.1L8.2 19zM14 7l3 3") }
    val Trash by lazy { line("M5 7h14M10 4h4M7 7l.8 11.6A1.5 1.5 0 0 0 9.3 20h5.4a1.5 1.5 0 0 0 1.5-1.4L17 7M10.2 11v5M13.8 11v5") }
    val Right by lazy { line("M9.5 6l6 6-6 6", mirror = true) }
    val Down by lazy { line("M6 9.5l6 6 6-6") }
    val Up by lazy { line("M6 14.5l6-6 6 6") }
    val Check by lazy { line("M5 12.5l5 5L19 7") }
    val Info by lazy { line("M12 20.5a8.5 8.5 0 1 0 0-17 8.5 8.5 0 0 0 0 17zM12 11v5M12 8v.01") }
    val Globe by lazy { line("M12 20.5a8.5 8.5 0 1 0 0-17 8.5 8.5 0 0 0 0 17zM3.5 12h17M12 3.5c2.4 2.4 3.6 5.2 3.6 8.5s-1.2 6.1-3.6 8.5c-2.4-2.4-3.6-5.2-3.6-8.5S9.6 5.9 12 3.5z") }
    val External by lazy { line("M14 4h6v6M20 4l-9 9M18 13.5v5a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 4 18.5v-11A1.5 1.5 0 0 1 5.5 6h5") }
    val Power by lazy { line("M12 4v8M7.5 6.8a7.5 7.5 0 1 0 9 0") }
    val Pulse by lazy { line("M3.5 12H7l2.5-7 4.5 14 2.5-7h4") }
    val Dns by lazy { line("M5.5 4.5h13A1.5 1.5 0 0 1 20 6v3a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 9V6a1.5 1.5 0 0 1 1.5-1.5zM5.5 13.5h13A1.5 1.5 0 0 1 20 15v3a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18v-3a1.5 1.5 0 0 1 1.5-1.5zM7.5 7.5v.01M7.5 16.5v.01") }
    val Apps by lazy { line("M5 4.5h4.5V9H5zM14.5 4.5H19V9h-4.5zM5 15h4.5v4.5H5zM14.5 15H19v4.5h-4.5z") }
    val Sync by lazy { line("M4.5 10.5a7.7 7.7 0 0 1 13.7-3.3L20 9M20 4.5V9h-4.5M19.5 13.5a7.7 7.7 0 0 1-13.7 3.3L4 15M4 19.5V15h4.5") }
    val User by lazy { line("M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM4.5 20c.9-3.6 3.8-5.5 7.5-5.5s6.6 1.9 7.5 5.5") }
    val Popup by lazy { line("M8 8V5.5A1.5 1.5 0 0 1 9.5 4h9A1.5 1.5 0 0 1 20 5.5v7a1.5 1.5 0 0 1-1.5 1.5H16M5.5 9h9a1.5 1.5 0 0 1 1.5 1.5v8a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 4 18.5v-8A1.5 1.5 0 0 1 5.5 9z") }
    val Fingerprint by lazy { line("M12 4.5a7.5 7.5 0 0 1 7.5 7.5v2M4.5 14v-2a7.5 7.5 0 0 1 3.8-6.5M8 19c.6-1.7 1-3.6 1-6.5a3 3 0 0 1 6 0c0 2.6-.3 4.7-1 6.5M12 13c0 3-.3 5-1.2 7.3M18 17.5c-.2 1-.4 1.8-.6 2.5M5.7 17.5c.3-.9.5-1.7.6-2.5") }
    val Code by lazy { line("M8.5 7l-5 5 5 5M15.5 7l5 5-5 5M13.5 5l-3 14") }
    val Link by lazy { line("M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.3l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1") }
    val Image by lazy { line("M5 4.5h14A1.5 1.5 0 0 1 20.5 6v12a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18V6A1.5 1.5 0 0 1 5 4.5zM4 17l5-5 4 4 2.5-2.5L20 18M15.5 9v.01") }
    val File by lazy { line("M7.5 3.5H14L19 8.5V19a1.5 1.5 0 0 1-1.5 1.5h-10A1.5 1.5 0 0 1 6 19V5a1.5 1.5 0 0 1 1.5-1.5zM14 3.5V8.5H19") }
    val Find by lazy { line("M4 6h16M4 11h6M4 16h5M14.5 17a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM17.1 16.1l3.4 3.4") }
    val Phone by lazy { line("M8.5 3.5h7A1.5 1.5 0 0 1 17 5v14a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 0 1 7 19V5a1.5 1.5 0 0 1 1.5-1.5zM11 17.5h2") }
    val Theme by lazy { line("M12 20.5a8.5 8.5 0 1 0 0-17 8.5 8.5 0 0 0 0 17zM12 3.5v17M12 8h4.8M12 12h8M12 16h4.8") }
    val Bolt by lazy { line("M13 3.5L5.5 13.5H11L10 20.5 18.5 10.5H13z") }
    val Rules by lazy { line("M4 6.5l1.5 1.5L8.5 5M11.5 6.5H20M4 16l4 4M8 16l-4 4M11.5 18H20") }
    val Document by lazy { line("M7.5 3.5h9A1.5 1.5 0 0 1 18 5v14a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 6 19V5a1.5 1.5 0 0 1 1.5-1.5zM9 8h6M9 12h6M9 16h3.5") }
}
