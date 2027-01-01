package io.github.panizzutti.pitstop.ui

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Small automotive pictograms. They identify a measurement, never indicate a fault by themselves.
 */
internal object InstrumentSymbols {
    // All paths use the same 24-unit grid and round caps, including at the smallest size.
    private fun symbol(name: String, outline: String, solid: String? = null): ImageVector {
        val ink = SolidColor(Color.Black)
        return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .apply {
                addPath(
                    pathData = PathParser().parsePathString(outline).toNodes(),
                    stroke = ink,
                    strokeLineWidth = 2.2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
                if (solid != null)
                    addPath(pathData = PathParser().parsePathString(solid).toNodes(), fill = ink)
            }
            .build()
    }

    val Connector =
        symbol(
            "Diagnostic socket",
            "M4 5H20Q23 5 22 9L20 17Q19.5 19 17 19H7Q4.5 19 4 17L2 9Q1 5 4 5Z " +
                "M7 10h.2M12 10h.2M17 10h.2M8 14h.2M12 14h.2M16 14h.2",
        )
    val Flow =
        symbol(
            "Fuel flow",
            "M14 2C12 6 7 11 7 15A7 7 0 0 0 21 15C21 11 16 6 14 2Z " +
                "M11 15Q11 18 14 18M2 7H6M1.5 12H3",
        )
    val Road =
        symbol(
            "Road",
            "M8 3L2 21M16 3L22 21M12 3V5M12 10V12M12 17V21",
        )
    val Coolant =
        symbol(
            "Coolant thermometer",
            "M10 2V11M10 3H15M10 7H14M6 14A4 4 0 0 1 14 14 " +
                "M2 16Q4 14 7 16T12 16T17 16T22 16M2 21Q4 19 7 21T12 21T17 21T22 21",
        )
    val Oil =
        symbol(
            "Oil can",
            "M3 8H12L14 10L21 7L22 9L14 17H5L2 11Q1 8 3 8ZM8 8V5M5 5H11M5 8V14",
            "M21 13Q17 18 19 20Q21 22 23 20Q25 18 21 13Z",
        )
    val Battery =
        symbol(
            "Battery",
            "M3 7H21Q22 7 22 8V19Q22 20 21 20H3Q2 20 2 19V8Q2 7 3 7Z " +
                "M5 4H9M15 4H19M5.5 13.5H9.5M14.5 13.5H18.5M16.5 11.5V15.5",
        )
    val Filter =
        symbol(
            "Particulate filter",
            "M5 6H19V18H5ZM1 10H5M1 14H5M19 10H23M19 14H23 " +
                "M9 10h.2M15 10h.2M12 13h.2M9 15h.2M15 15h.2",
        )
}
