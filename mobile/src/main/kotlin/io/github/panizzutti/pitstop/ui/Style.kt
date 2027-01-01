package io.github.panizzutti.pitstop.ui

import android.app.DatePickerDialog
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.data.*
import io.github.panizzutti.pitstop.i18n.Language
import io.github.panizzutti.pitstop.obd.*
import io.github.panizzutti.pitstop.stops.*
import java.text.NumberFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*

val Ink = Color(0xFF07131F)
val Deep = Color(0xFF04101A)
val Panel = Color(0xFF102131)
val Raised = Color(0xFF182C3D)
val Line = Color(0xFF273C4C)
val White = Color(0xFFF3F8FC)
val Muted = Color(0xFF9FB2C4)
val Mint = Color(0xFF69F1C4)
val Coral = Color(0xFFFF9763)
val Blue = Color(0xFF82BEFF)
val Danger = Color(0xFFFF898D)
val Radius = RoundedCornerShape(22.dp)
val SmallRadius = RoundedCornerShape(15.dp)
val Capsule = RoundedCornerShape(50)

@OptIn(ExperimentalTextApi::class)
internal val Manrope =
    FontFamily(
        listOf(400, 500, 600, 700, 800).map { weight ->
            Font(
                R.font.manrope,
                FontWeight(weight),
                variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
            )
        }
    )
private val defaultStyle =
    TextStyle(
        fontFamily = Manrope,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 21.sp,
    )
private val palette =
    darkColorScheme(
        primary = Mint,
        onPrimary = Ink,
        secondary = Coral,
        onSecondary = Ink,
        surface = Panel,
        onSurface = White,
        background = Ink,
        onBackground = White,
        surfaceVariant = Raised,
        onSurfaceVariant = Muted,
        outline = Line,
        error = Danger,
        secondaryContainer = Raised,
        onSecondaryContainer = White,
        primaryContainer = Color(0xFF134839),
        onPrimaryContainer = Mint,
        surfaceContainerHigh = Raised,
        surfaceContainer = Panel,
    )

@Composable
fun PitStopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = palette,
        typography =
            Typography(
                bodyLarge = defaultStyle,
                bodyMedium = defaultStyle.copy(fontSize = 14.sp),
                bodySmall = defaultStyle.copy(fontSize = 12.sp, lineHeight = 17.sp),
                labelLarge = defaultStyle.copy(fontWeight = FontWeight.Bold),
                labelMedium = defaultStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                titleLarge = defaultStyle.copy(fontSize = 21.sp, fontWeight = FontWeight.ExtraBold),
                titleMedium = defaultStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
            ),
        content = content,
    )
}

@Immutable
class Lang(context: android.content.Context, val language: Language) {
    val locale = language.locale
    private val texts = language.resourcesIn(context)
    val decimalComma
        get() = language != Language.EN

    operator fun invoke(@androidx.annotation.StringRes id: Int) = texts.getString(id)

    operator fun invoke(@androidx.annotation.StringRes id: Int, vararg args: Any) =
        texts.getString(id, *args)

    fun count(@androidx.annotation.PluralsRes id: Int, n: Int) = texts.getQuantityString(id, n, n)

    fun num(n: Double?, digits: Int = 1, fixed: Boolean = false): String {
        if (n == null || !n.isFinite()) return "—"
        return NumberFormat.getNumberInstance(locale)
            .apply {
                maximumFractionDigits = digits
                minimumFractionDigits = if (fixed) digits else 0
            }
            .format(n)
    }

    fun plain(n: Double?, digits: Int = 3): String {
        if (n == null || !n.isFinite()) return ""
        return NumberFormat.getNumberInstance(locale)
            .apply {
                isGroupingUsed = false
                maximumFractionDigits = digits
            }
            .format(n)
    }

    // Only translate standard fuel names on display. Custom blends and station labels stay intact.
    fun fuel(text: String): String =
        when (text.trim().lowercase(java.util.Locale.ROOT)) {
            "diesel",
            "gasolio",
            "gazole" -> this(R.string.ps_diesel)
            "benzina",
            "petrol",
            "gasoline",
            "essence",
            "benzin" -> this(R.string.ps_petrol)
            "lpg",
            "gpl" -> this(R.string.ps_lpg)
            "metano",
            "gnc",
            "cng" -> this(R.string.ps_cng)
            "lng",
            "gnl" -> this(R.string.lng_label)
            else -> text
        }

    fun currency(code: String): String =
        when (code) {
            "EUR" -> "€"
            "USD" -> "$"
            "GBP" -> "£"
            else -> code
        }

    fun money(cents: Long?, code: String) =
        if (cents == null) "—" else num(cents / 100.0, 2, true) + " " + currency(code)

    fun date(s: String, year: Boolean = true): String =
        if (s.isBlank()) "—"
        else
            LocalDate.parse(s)
                .format(DateTimeFormatter.ofPattern(if (year) "d MMM yyyy" else "d MMM", locale))

    fun time(at: Long, date: Boolean = true): String =
        Instant.ofEpochMilli(at)
            .atZone(ZoneId.systemDefault())
            .format(
                DateTimeFormatter.ofPattern(if (date) "d MMM yyyy · HH:mm" else "HH:mm:ss", locale)
            )
}

val LocalLang = staticCompositionLocalOf<Lang> { error("Missing app language") }
val LocalUi = staticCompositionLocalOf<GarageUi> { error("Missing UI") }
val LocalSummary = compositionLocalOf { Summary(emptyList(), emptyList(), emptyList()) }
val LocalCar = compositionLocalOf { Vehicle(name = "") }

@Composable
fun Txt(
    s: String,
    size: Int = 15,
    color: Color = White,
    weight: FontWeight = FontWeight.Medium,
    modifier: Modifier = Modifier,
    lines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    tracking: Double = if (size >= 25) -.8 else -.15,
) {
    Text(
        s,
        modifier,
        color = color,
        fontSize = size.sp,
        fontWeight = weight,
        fontFamily = Manrope,
        overflow = TextOverflow.Ellipsis,
        maxLines = lines,
        textAlign = align,
        lineHeight = (size * 1.31).sp,
        letterSpacing = tracking.sp,
        style =
            TextStyle(
                fontFeatureSettings = "tnum",
                localeList =
                    androidx.compose.ui.text.intl.LocaleList(
                        LocalLang.current.locale.toLanguageTag()
                    ),
                hyphens = if (lines == 1) Hyphens.None else Hyphens.Auto,
            ),
    )
}

@Composable
fun Caption(s: String, color: Color = Muted, modifier: Modifier = Modifier) {
    Txt(s.uppercase(), 11, color, FontWeight.ExtraBold, modifier, tracking = 1.2)
}

@Composable
fun Head(s: String, modifier: Modifier = Modifier) =
    Txt(s, 25, White, FontWeight.ExtraBold, modifier)

@Composable
fun Hint(s: String, color: Color = Muted, modifier: Modifier = Modifier) =
    Txt(s, 13, color, modifier = modifier)

@Composable
fun Tile(
    modifier: Modifier = Modifier,
    tone: Color = Panel,
    padding: Int = 18,
    gap: Int = 10,
    click: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(Radius)
            .background(tone)
            .border(1.dp, Line.copy(alpha = .65f), Radius)
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
            .padding(padding.dp),
        verticalArrangement = Arrangement.spacedBy(gap.dp),
        content = content,
    )
}

@Composable
fun Screen(
    modifier: Modifier = Modifier,
    gap: Int = 16,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(gap.dp),
        content = content,
    )
}

@Composable
fun Primary(
    label: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: Color = Mint,
    onClick: () -> Unit,
) {
    Button(
        onClick,
        modifier.fillMaxWidth().heightIn(min = 54.dp),
        enabled = enabled,
        shape = SmallRadius,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = tone,
                contentColor = Ink,
                disabledContainerColor = Raised,
            ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(21.dp))
            Spacer(Modifier.width(9.dp))
        }
        Txt(label, 15, if (enabled) Ink else Muted, FontWeight.ExtraBold, align = TextAlign.Center)
    }
}

@Composable
fun Secondary(
    label: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    tint: Color = White,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick,
        modifier.heightIn(min = 49.dp),
        enabled = enabled,
        shape = SmallRadius,
        border = BorderStroke(1.dp, Line),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) tint else Muted)
            Spacer(Modifier.width(7.dp))
        }
        Txt(label, 14, if (enabled) tint else Muted, FontWeight.Bold, align = TextAlign.Center)
    }
}

@Composable
fun Disc(
    icon: ImageVector,
    tint: Color = Mint,
    size: Int = 42,
    label: String? = null,
    click: (() -> Unit)? = null,
) {
    Box(
        Modifier.size(size.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = .115f))
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size((size * .52).dp), tint = tint)
    }
}

@Composable
fun Tag(s: String, color: Color = Mint, icon: ImageVector? = null, click: (() -> Unit)? = null) {
    Row(
        Modifier.clip(Capsule)
            .background(color.copy(alpha = .11f))
            .then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(15.dp), tint = color)
        Txt(s, 12, color, FontWeight.Bold, lines = 1)
    }
}

@Composable
fun ActionRow(
    label: String,
    detail: String,
    icon: ImageVector,
    tint: Color = Mint,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else .5f)
            .clip(SmallRadius)
            .clickable(enabled = enabled, onClick = click)
            .padding(vertical = 9.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Disc(icon, tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(label, 15, White, FontWeight.Bold)
            if (detail.isNotEmpty()) Hint(detail)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = Muted)
    }
}

@Composable
fun Setting(
    label: String,
    detail: String = "",
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .clickable(enabled) { onChange(!checked) }
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Txt(label, 15, if (enabled) White else Muted, FontWeight.Bold)
            if (detail.isNotEmpty()) Hint(detail)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
fun Input(
    value: String,
    change: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    suffix: String = "",
    hint: String = "",
    lines: Int = 1,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value,
        change,
        modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label, maxLines = 1) },
        placeholder = if (hint.isEmpty()) null else ({ Text(hint, color = Muted) }),
        suffix =
            if (suffix.isEmpty()) null else ({ Text(suffix, color = Muted, fontSize = 13.sp) }),
        singleLine = lines == 1,
        minLines = lines,
        maxLines = if (lines == 1) 1 else 8,
        shape = SmallRadius,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text
            ),
        colors =
            OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = Line,
                unfocusedLabelColor = Muted,
                focusedBorderColor = Mint,
                focusedTextColor = White,
                unfocusedTextColor = White,
            ),
    )
}

@Composable
fun DayField(
    day: String,
    label: String,
    optional: Boolean = false,
    pastOnly: Boolean = false,
    change: (String) -> Unit,
) {
    val context = LocalContext.current
    val t = LocalLang.current
    var draft by
        androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val onChange by rememberUpdatedState(change)
    if (draft != null)
        DisposableEffect(context, t.language) {
            val d = LocalDate.parse(draft)
            val localized =
                android.view.ContextThemeWrapper(context, 0).apply {
                    applyOverrideConfiguration(t.language.configuration(context))
                }
            val dialog =
                DatePickerDialog(
                    localized,
                    { _, y, m, a -> onChange(LocalDate.of(y, m + 1, a).toString()) },
                    d.year,
                    d.monthValue - 1,
                    d.dayOfMonth,
                )
            if (pastOnly) dialog.datePicker.maxDate = System.currentTimeMillis()
            dialog.datePicker.setOnDateChangedListener { _, y, m, a ->
                draft = LocalDate.of(y, m + 1, a).toString()
            }
            dialog.setOnDismissListener { draft = null }
            dialog.show()
            onDispose {
                dialog.setOnDismissListener(null)
                dialog.dismiss()
            }
        }
    Row(
        Modifier.fillMaxWidth()
            .clip(SmallRadius)
            .border(1.dp, Line, SmallRadius)
            .clickable { draft = day.ifBlank { LocalDate.now().toString() } }
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.CalendarMonth, null, tint = Mint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Hint(label)
            Txt(
                if (day.isBlank()) t(R.string.ps_choose_a_date) else t.date(day),
                16,
                White,
                FontWeight.Bold,
            )
        }
        if (optional && day.isNotBlank())
            IconButton({ change("") }) {
                Icon(Icons.Rounded.Close, t(R.string.ps_remove_date), tint = Muted)
            }
        else Icon(Icons.Rounded.ExpandMore, null, tint = Muted)
    }
}

@Composable
fun Choose(items: List<String>, index: Int, onChoice: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEachIndexed { i, s ->
            val selected = i == index
            Row(
                Modifier.clip(Capsule)
                    .background(if (selected) Mint else Raised)
                    .selectable(selected, role = Role.RadioButton) { onChoice(i) }
                    .padding(vertical = 10.dp, horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(s, 13, if (selected) Ink else White, FontWeight.Bold)
            }
        }
    }
}

@Composable
fun Confirm(
    title: String,
    message: String,
    action: String,
    close: () -> Unit,
    destructive: Boolean = false,
    apply: () -> Unit,
) {
    val t = LocalLang.current
    AlertDialog(
        close,
        title = { Txt(title, 21, White, FontWeight.ExtraBold) },
        text = {
            Txt(message, 14, Muted, modifier = Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton({
                close()
                apply()
            }) {
                Txt(action, 15, if (destructive) Danger else Mint, FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(close) { Txt(t(R.string.ps_cancel)) } },
        containerColor = Panel,
    )
}

@Composable
fun Metric(
    label: String,
    value: String,
    unit: String = "",
    modifier: Modifier = Modifier,
    tint: Color = White,
    size: Int = 23,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Hint(label)
        Txt(value, size, tint, FontWeight.ExtraBold, lines = 1)
        if (unit.isNotEmpty()) Txt(unit, 12, Muted)
    }
}

@Composable
fun LineChart(
    points: List<Double>,
    modifier: Modifier = Modifier,
    tone: Color = Mint,
    selected: Int? = null,
) {
    Canvas(modifier.fillMaxWidth().height(116.dp)) {
        for (i in 0..3) {
            val yy = 7.dp.toPx() + (size.height - 14.dp.toPx()) * i / 3f
            drawLine(Line, Offset(0f, yy), Offset(size.width, yy), strokeWidth = 1.dp.toPx())
        }
        if (points.isEmpty()) return@Canvas
        val lo = points.min()
        val hi = points.max()
        val pad = 7.dp.toPx()
        val pts = points.mapIndexed { i, v ->
            val fraction = if (hi == lo) .5 else (v - lo) / (hi - lo)
            Offset(
                if (points.size == 1) size.width / 2
                else pad + (size.width - 2 * pad) * i / (points.size - 1),
                (size.height - pad) - (size.height - 2 * pad) * fraction.toFloat(),
            )
        }
        val path =
            Path().apply {
                moveTo(pts.first().x, pts.first().y)
                pts.drop(1).forEach { lineTo(it.x, it.y) }
            }
        val fill =
            Path().apply {
                addPath(path)
                lineTo(pts.last().x, size.height)
                lineTo(pts.first().x, size.height)
                close()
            }
        drawPath(fill, Brush.verticalGradient(listOf(tone.copy(.21f), Color.Transparent)))
        drawPath(
            path,
            tone,
            style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        if (pts.size < 20) pts.forEach { drawCircle(tone, 3.dp.toPx(), it) }
        val p = pts[(selected ?: pts.lastIndex).coerceIn(0, pts.lastIndex)]
        drawCircle(tone, 6.dp.toPx(), p)
        drawCircle(Panel, 3.dp.toPx(), p)
    }
}
