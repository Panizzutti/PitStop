package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.*

/** Use tabular digits and shrink a long measurement before sacrificing significant digits. */
@Composable
internal fun InstrumentText(
    text: String,
    size: Int,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.ExtraBold,
    align: TextAlign = TextAlign.Center,
    lines: Int = 1,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style =
            MaterialTheme.typography.bodyLarge.copy(
                color = color,
                fontWeight = weight,
                textAlign = align,
                lineHeight = TextUnit.Unspecified,
                fontFeatureSettings = "tnum",
                letterSpacing = (if (size >= 32) -.8 else -.15).sp,
            ),
        maxLines = lines,
        softWrap = lines > 1,
        autoSize =
            TextAutoSize.StepBased(
                minFontSize = min(min(10, size).toFloat(), 12f / LocalDensity.current.fontScale).sp,
                maxFontSize = size.sp,
                stepSize = 1.sp,
            ),
    )
}

/** Keep the spoken label intact and give it priority over its decorative symbol. */
@Composable
internal fun InstrumentLabel(text: String, symbol: ImageVector, tint: Color, size: Int = 12) {
    Layout(
        content = {
            Icon(symbol, contentDescription = null, modifier = Modifier.size(17.dp), tint = tint)
            InstrumentText(text, size, Muted, weight = FontWeight.Bold)
        }
    ) { (glyph, caption), limits ->
        val icon = glyph.measure(limits.copy(minWidth = 0))
        val inset = icon.width + 2.dp.roundToPx()
        val room = limits.maxWidth - inset
        // A symbol must fit alongside the smallest permitted text size.
        val show = room > 0 && caption.maxIntrinsicWidth(limits.maxHeight) * 10f / size <= room
        val label =
            caption.measure(
                limits.copy(minWidth = 0, maxWidth = if (show) room else limits.maxWidth)
            )
        val width = label.width + if (show) inset else 0
        val height = if (show) maxOf(label.height, icon.height) else label.height
        layout(limits.constrainWidth(width), limits.constrainHeight(height)) {
            if (show) icon.placeRelative(0, (height - icon.height) / 2)
            label.placeRelative(if (show) inset else 0, (height - label.height) / 2)
        }
    }
}

/** Switch the whole group to labelled rows when several columns would clip enlarged text. */
internal class InstrumentGroup(val row: RowScope?)

@Composable
internal fun InstrumentRow(
    modifier: Modifier = Modifier,
    minWidth: Dp = 246.dp,
    content: @Composable InstrumentGroup.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth < minWidth * LocalDensity.current.fontScale) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                remember { InstrumentGroup(null) }.content()
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                remember { InstrumentGroup(this) }.content()
            }
        }
    }
}

@Composable
internal fun InstrumentGroup.Readout(
    label: String,
    number: String,
    unit: String = "",
    color: Color = White,
    size: Int = 21,
    weight: Float = 1f,
    symbol: ImageVector? = null,
    tint: Color = Muted,
) {
    val spoken = Modifier.semantics(mergeDescendants = true) {}
    val caption =
        @Composable {
            if (symbol == null)
                InstrumentText(
                    label,
                    12,
                    Muted,
                    weight = FontWeight.Bold,
                    align = if (row == null) TextAlign.Start else TextAlign.Center,
                    lines = if (row == null) 2 else 1,
                )
            else InstrumentLabel(label, symbol, tint)
        }
    val digits = if (row == null) min(size, 19) else size
    val reading =
        @Composable {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.Center) {
                InstrumentText(
                    number,
                    digits,
                    if (number == "—") Muted else color,
                    Modifier.weight(1f, fill = false),
                )
                if (unit.isNotBlank())
                    InstrumentText(
                        unit,
                        11,
                        Muted,
                        Modifier.padding(start = 3.dp, bottom = (digits / 8).dp),
                        FontWeight.Bold,
                    )
            }
        }
    if (row == null) {
        Row(
            spoken.fillMaxWidth().padding(vertical = 1.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { caption() }
            reading()
        }
    } else {
        Column(
            with(row) { spoken.weight(weight).padding(horizontal = 2.dp) },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            caption()
            reading()
        }
    }
}

/** A calibrated sweep with a small dot at the current position. It is not a redline indicator. */
@Composable
internal fun RowScope.Dial(
    number: String,
    unit: String,
    fraction: Float?,
    accent: Color,
    rpm: Boolean,
    compact: Boolean,
) {
    BoxWithConstraints(
        Modifier.weight(if (rpm) .9f else 1f).semantics(mergeDescendants = true) {},
        contentAlignment = Alignment.Center,
    ) {
        val width = minOf(maxWidth, if (compact) (if (rpm) 144.dp else 160.dp) else 215.dp)
        val height = width * .81f
        Canvas(Modifier.width(width).height(height)) {
            val center = Offset(size.width / 2f, size.width * .492f)
            val r = size.width * .445f
            val start = 151f
            val extent = 238f
            val fill = fraction?.coerceIn(0f, 1f) ?: 0f
            val arc = Size(r * 2, r * 2)
            val left = center - Offset(r, r)
            val stroke = Stroke(width = r * .075f, cap = StrokeCap.Round)
            fun onArc(progress: Float, radius: Float): Offset {
                val angle = (start + progress * extent) * PI / 180.0
                return center + Offset(cos(angle).toFloat() * radius, sin(angle).toFloat() * radius)
            }
            drawArc(
                Brush.radialGradient(listOf(Color.Transparent, accent.copy(.085f)), center, r),
                start,
                extent,
                true,
                left,
                arc,
            )
            drawArc(Line, start, extent, false, left, arc, style = stroke)
            for (i in 0..40) {
                val pos = i / 40f
                val major = i % 5 == 0
                val c = if (pos <= fill && fraction != null) accent else Muted
                drawLine(
                    c.copy(if (major) .85f else .39f),
                    onArc(pos, r * if (major) .8f else .852f),
                    onArc(pos, r * .895f),
                    r * if (major) .026f else .011f,
                    StrokeCap.Round,
                )
            }
            if (fraction != null) {
                if (fill > 0)
                    drawArc(accent, start, extent * fill, false, left, arc, style = stroke)
                val head = onArc(fill, r)
                drawCircle(accent.copy(.22f), r * .115f, head)
                drawCircle(accent, r * .071f, head)
                drawCircle(White, r * .039f, head)
            }
        }
        Column(
            Modifier.width(width * .81f).padding(top = height * .21f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val digits = if (rpm) .25f else .35f
            InstrumentText(
                number,
                (width.value * digits).roundToInt().coerceIn(25, 68),
                if (fraction == null) Muted else White,
            )
            InstrumentText(unit, if (compact) 12 else 14, accent, weight = FontWeight.Bold)
        }
    }
}

@Composable
internal fun TankScale(fraction: Double?, modifier: Modifier = Modifier) {
    val progress = fraction?.toFloat()?.coerceIn(0f, 1f) ?: 0f
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val spaces = 2.dp.toPx()
        val segment = ((size.width - 23 * spaces) / 24).coerceAtLeast(.5f)
        for (i in 0..23) {
            val start = Offset(i * (segment + spaces), 0f)
            val radius = CornerRadius(1.6.dp.toPx())
            drawRoundRect(Line, start, Size(segment, size.height), radius)
            val portion = (progress * 24 - i).coerceIn(0f, 1f)
            if (portion > 0f)
                drawRoundRect(
                    if (progress < .15f) Coral else Mint,
                    start,
                    Size(segment * portion, size.height),
                    radius,
                )
        }
    }
}
