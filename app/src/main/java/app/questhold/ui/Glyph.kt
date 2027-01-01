package app.questhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private val outlines = mapOf(
    "bug" to "M8.500 8V7a3.500 3.500 0 0 1 7 0v1M7 8h10v6a5 5 0 0 1-10 0ZM12 12v7M3 13h4M17 13h4M4 6.500l3 3M20 6.500l-3 3M4.500 20l3.200-3M19.500 20l-3.200-3",
    "bulb" to "M9.500 18h5M10.500 21.500h3M12 2.500a6.500 6.500 0 0 0-3.900 11.700q1.400 1.100 1.400 3.300h5q0-2.200 1.400-3.300A6.500 6.500 0 0 0 12 2.500Z",
    "squarePen" to "M12 4H5a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h13a2 2 0 0 0 2-2v-7M17 3a2.8 2.8 0 0 1 4 4l-9 9-5 1 1-5zM15 5l4 4",
    "hand" to "M8 13V5.5a1.5 1.5 0 0 1 3 0V12M11 5.5v-2a1.5 1.5 0 1 1 3 0V12M14 5.5a1.5 1.5 0 0 1 3 0V12M17 7.5a1.5 1.5 0 0 1 3 0V16a6 6 0 0 1-6 6h-2c-2.1-.3-4-1.4-5-3l-2.7-5.2a1.7 1.7 0 0 1 2.8-2L8 13.5",
    "flag" to "M5 21V4q4-3 8 0t7 0v10q-3 3-7 0t-8 0",
    "task" to "M20 12v6a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3h9M8 11l4 4L21 5",
    "chat" to "M21 11a9 8.5 0 0 1-9 8.5 11 11 0 0 1-4-.8L3 21l1.5-5A9 8.5 0 1 1 21 11ZM8 10h8m-8 4h5",
    "info" to "M12 2a10 10 0 1 0 0 20 10 10 0 1 0 0-20ZM12 11v6M12 7v.5",
    "instant" to "M14 2 4 14h7l-1 8 10-12h-7z",
    "time" to "M5 3h14M5 21h14M7 3v3q0 3 5 6-5 3-5 6v3m10-18v3q0 3-5 6 5 3 5 6v3M9 17h6",
    "people" to "M2 20v-1a6 5 0 0 1 6-5h2a6 5 0 0 1 6 5v1M9 3a4 4 0 1 1 0 8 4 4 0 1 1 0-8Zm7 1a4 4 0 0 1 0 7m2 3q4 1 4 6",
    "down" to "m6 9 6 6 6-6",
    "up" to "m6 15 6-6 6 6",
    "right" to "m9 6 6 6-6 6",
    "left" to "m15 6-6 6 6 6",
    "calendar" to "M6.500 5.500h11a2.500 2.500 0 0 1 2.500 2.500v9.500a2.500 2.500 0 0 1-2.500 2.500h-11a2.500 2.500 0 0 1-2.500-2.500V8a2.500 2.500 0 0 1 2.500-2.500ZM4 10.500h16M8.500 3v4M15.500 3v4",
    "timer" to "M12 6.500a7 7 0 1 0 0 14 7 7 0 1 0 0-14ZM12 10v3.500M10 3h4M18 6.500l1.500 1.500",
    "closed" to "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18ZM8 12.500l2.700 2.700L16 9.800",
    "failed" to "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18ZM9 9l6 6M15 9l-6 6",
    "deadline" to "M6 21V4M6 5h11l-2.500 4L17 13H6",
    "refresh" to "M19.9 11A8 8 0 1 0 17.7 17.7M20 4v7h-7",
    "more" to "M12 5v.1M12 12v.1M12 19v.1",
    "photo" to "M6 4h12a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3ZM8.5 8a1.5 1.5 0 1 0 0 3 1.5 1.5 0 1 0 0-3ZM3.500 18l5-4.500 3 2.500 4.500-4.500 5 4.500",
    "video" to "M5.500 6h8a2.500 2.500 0 0 1 2.500 2.500v7a2.500 2.500 0 0 1-2.500 2.500h-8A2.500 2.500 0 0 1 3 15.500v-7A2.500 2.500 0 0 1 5.500 6ZM16 10.500l5-3v9l-5-3",
    "file" to "M13 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V9ZM13 3v6h6M9 13h6M9 17h4",
    "plus" to "M12 4v16M4 12h16",
    "minus" to "M4 12h16",
    "close" to "M5 5l14 14M19 5 5 19",
    "check" to "m4 12 5 5 11-11",
    "filter" to "M3 7h3m5 0h10M3 17h10m5 0h3M8.5 4.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5ZM15.5 14.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5Z",
    "withdrawn" to "M9 14 4 9l5-5M4 9h10.5a5.5 5.5 0 0 1 0 11H9",
    "clockClosed" to "M11.74 19.47A8.5 8.5 0 1 1 19.47 11.74M11 6.2v4.8l2.8 1.8M15.6 15.6l5.6 5.6M21.2 15.6l-5.6 5.6",
    "clock" to "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18ZM12 7v5l3 2",
    "search" to "M10 3a7 7 0 1 0 0 14 7 7 0 1 0 0-14Zm5 12 6 6",
    "share" to "M12 15V3M8 7l4-4 4 4M5 12v8h14v-8",
    "copy" to "M9 9h11v11H9zM5 15H4V4h11v1",
    "qr" to "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 18h2v2h-2zM20 14v1M14 20v-1",
    "door" to "M6 21V3h12v18M3 21h18M14.500 12v1",
    "link" to "M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1",
    "warn" to "M12 4 22 20H2zM12 10v4M12 17v.4",
    "lock" to "M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3M12 15v2",
    "send" to "m3 3 18 9-18 9 3-9zM6 12h15",
    "smile" to "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20ZM8.5 9v1m7-1v1M8 14q4 5 8 0",
    "keyboard" to "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2ZM6 9h.01M10 9h.01M14 9h.01M18 9h.01M6 12h.01M10 12h.01M14 12h.01M18 12h.01M8 15.500h8",
    "backspace" to "M9 5h11a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H9l-7-7zM12 9l6 6M18 9l-6 6",
    "shield" to "m12 2 8 3v6q0 6-8 11-8-5-8-11V5zM9 11l2 2 4-4",
    "mail" to "M3 5h18v14H3zM3 5l9 8 9-8",
    "mic" to "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3ZM5 11a7 7 0 0 0 14 0M12 18v3",
    "text" to "M5 7V4h14v3M12 4v16M9 20h6",
    "wave" to "M4 10v4M8 7v10M12 4v16M16 7v10M20 10v4",
    "play" to "M8 5l11 7-11 7z",
    "pause" to "M8 5v14M16 5v14",
    "bin" to "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5",
    "stop" to "M7 7h10v10H7z",
    "torch" to "M8 3h8v4l-2 3v11h-4V10L8 7zM8 7h8M12 13v2",
    "phone" to "M6 2h12v20H6ZM11 18h2",
    "bell" to "M6 9a6 6 0 0 1 12 0c0 6 2 6.500 2 8H4c0-1.500 2-2 2-8ZM10 20.500q2 1.500 4 0",
    "repeat" to "m15 2 4 4-4 4M19 6H8q-5 0-5 6m6 10-4-4 4-4m-4 4h11q5 0 5-6"
)

@Composable
internal fun Glyph(name:String, size:Int=21, tint:Color=LocalContentColor.current, bold:Boolean=false) {
    val path=remember(name){PathParser().parsePathString(outlines.getValue(name)).toPath()}
    Canvas(Modifier.size(size.dp)) {
        scale(this.size.width / 24f, pivot=androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path,tint,style=Stroke(if(bold)2.2f else 1.7f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}
