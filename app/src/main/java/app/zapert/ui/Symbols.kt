package app.zapert.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.zapert.R

@Composable
internal fun Mark(size: Dp) {
    // Remove the adaptive icon's outer padding while keeping the requested layout size.
    Icon(
        painter = painterResource(R.drawable.ic_launcher_monochrome),
        contentDescription = null,
        modifier = Modifier.size(size)
            .wrapContentSize(unbounded = true)
            .size(size * (108f / 62f)),
        tint = colors.primary,
    )
}

// A shared 24-unit grid for the navigation, controls and status indicators.
internal enum class Glyph(data: String) {
    Home("M3 10 Q3 9 4 8 L10.5 3 Q12 1.8 13.5 3 L20 8 Q21 9 21 10 V18 Q21 21 18 21 H6 Q3 21 3 18 Z M9.5 16 H14.5"),
    Layers("M2 7 L12 2 L22 7 L12 12 Z M2 12 L12 17 L22 12 M2 17 L12 22 L22 17"),
    Globe("M21.5 12 A9.5 9.5 0 1 1 2.5 12 A9.5 9.5 0 1 1 21.5 12 Z M2.5 12 H21.5 M12 2.5 C6 6 6 18 12 21.5 C18 18 18 6 12 2.5 Z"),
    Log("M6 3.5 H18 Q22 3.5 22 7.5 V16.5 Q22 20.5 18 20.5 H6 Q2 20.5 2 16.5 V7.5 Q2 3.5 6 3.5 Z M6.5 9 L9.5 12 L6.5 15 M12.5 15 H17"),
    Gear("M10 2 H14 L14.7 4.5 L17 5.8 L19.5 5.2 L21.5 8.6 L19.7 10.6 V13.4 L21.5 15.4 L19.5 18.8 L17 18.2 L14.7 19.5 L14 22 H10 L9.3 19.5 L7 18.2 L4.5 18.8 L2.5 15.4 L4.3 13.4 V10.6 L2.5 8.6 L4.5 5.2 L7 5.8 L9.3 4.5 Z M15.4 12 A3.4 3.4 0 1 1 8.6 12 A3.4 3.4 0 1 1 15.4 12 Z"),
    Next("M9 6 L15 12 L9 18"),
    Back("M20 12 H4 M11 5 L4 12 L11 19"),
    External("M5 19 L19 5 M6 5 H19 V18"),
    Power("M12 2.3 V11.5 M6 5.8 A9 9 0 1 0 18 5.8"),
    Lock("M7 10 V7 A5 5 0 0 1 17 7 V10 M7 10 H17 Q20 10 20 13 V18 Q20 21 17 21 H7 Q4 21 4 18 V13 Q4 10 7 10 Z M12 14.3 V16.8"),
    Key("M10 9 A6 6 0 1 1 15 14 L12 17 H9 V20 H6 V22 H2 V17 Z M16.8 7.2 L16.9 7.3"),
    Refresh("M20.5 10 A8.7 8.7 0 0 0 5 6.7 L3.5 9 M3.5 4 V9 H8.5 M3.5 14 A8.7 8.7 0 0 0 19 17.3 L20.5 15 M20.5 20 V15 H15.5"),
    Check("M4.5 12 L10 17.5 L20 6.5"),
    Plus("M5 12 H19 M12 5 V19"),
    Trash("M3.5 6 H20.5 M9 6 V4 Q9 2.5 10.5 2.5 H13.5 Q15 2.5 15 4 V6 M5.5 6 L6.3 19 Q6.5 21.5 9 21.5 H15 Q17.5 21.5 17.7 19 L18.5 6 M10 10 V17 M14 10 V17"),
    Star("M12 2.4 L15 8.6 L21.8 9.5 L16.9 14.3 L18.1 21 L12 17.8 L5.9 21 L7.1 14.3 L2.2 9.5 L9 8.6 Z"),
    Down("M6 9 L12 15 L18 9"),
    Theme("M21.5 12 A9.5 9.5 0 1 1 2.5 12 A9.5 9.5 0 1 1 21.5 12 Z M12 2.5 V21.5 M12 7 H19.5 M12 12 H21 M12 17 H19.5"),
    Palette("M12 2.5 C6.5 2.5 2 6.7 2 12.2 A9.4 9.4 0 0 0 11.6 21.5 C14.5 21.5 13.9 19 13 17.8 Q11.6 15 15.2 15 H17 C20 15 22 13.6 22 10.7 C22 6.5 17.9 2.5 12 2.5 Z M6.5 12 V12.4 M9 7.8 V8.2 M13.5 6.8 V7.2 M17.5 9.1 V9.5"),
    License("M5 4 Q5 2 7 2 H14 L20 8 V20 Q20 22 18 22 H7 Q5 22 5 20 Z M14 2 V8 H20 M9 12 H16 M9 16 H14"),
    Info("M21.5 12 A9.5 9.5 0 1 1 2.5 12 A9.5 9.5 0 1 1 21.5 12 Z M12 11 V16.5 M12 7.5 V7.65"),
    Warning("M10 4 Q12 1 14 4 L22 18 Q23.5 21 20 21 H4 Q.5 21 2 18 Z M12 9 V13.5 M12 17 V17.1"),
    Tether("M5 19 A10 10 0 0 1 5 5 M19 5 A10 10 0 0 1 19 19 M8 16 A5.7 5.7 0 0 1 8 8 M16 8 A5.7 5.7 0 0 1 16 16 M13.5 12 A1.5 1.5 0 1 1 10.5 12 A1.5 1.5 0 1 1 13.5 12 Z"),
    Pulse("M2 12 H6 L10 3 L14 21 L18 12 H22"),
    Bell("M6 17 V11 A6 6 0 0 1 18 11 V17 L20 19 H4 Z M10 21.5 H14"),
    Tiles("M5 3.5 H9 Q10.5 3.5 10.5 5 V9 Q10.5 10.5 9 10.5 H5 Q3.5 10.5 3.5 9 V5 Q3.5 3.5 5 3.5 Z M15 3.5 H19 Q20.5 3.5 20.5 5 V9 Q20.5 10.5 19 10.5 H15 Q13.5 10.5 13.5 9 V5 Q13.5 3.5 15 3.5 Z M5 13.5 H9 Q10.5 13.5 10.5 15 V19 Q10.5 20.5 9 20.5 H5 Q3.5 20.5 3.5 19 V15 Q3.5 13.5 5 13.5 Z M17 13.5 V20.5 M13.5 17 H20.5");

    val path = PathParser().parsePathString(data).toPath()
}

private val outline = Stroke(width = 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)

@Composable
internal fun Symbol(glyph: Glyph, color: Color, size: Dp = 24.dp, filled: Boolean = false) {
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            if (filled) drawPath(glyph.path, color)
            drawPath(glyph.path, color, style = outline)
        }
    }
}
