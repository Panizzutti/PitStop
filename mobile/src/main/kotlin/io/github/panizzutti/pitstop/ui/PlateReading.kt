package io.github.panizzutti.pitstop.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.net.toUri
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.adr.*
import kotlinx.coroutines.*

/**
 * The offline reader and the catalogue never need an external viewer. Links open only on demand.
 */
@Composable
internal fun rememberViewer(): (String) -> Unit {
    val context = LocalContext.current
    val error = LocalLang.current(R.string.un_open_browser)
    return remember(context, error) {
        { url: String ->
            try {
                val site = url.toUri()
                require(site.scheme == "https" && !site.host.isNullOrBlank())
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, site).addCategory(Intent.CATEGORY_BROWSABLE)
                )
            } catch (_: RuntimeException) {
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
internal fun PlateReading(reading: Reading) {
    val t = LocalLang.current
    val browse = rememberViewer()
    val pages = remember(reading, t.language) { reading.articles(t.language) }
    var open by rememberSaveable(reading.topic.en, t.language.code) { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxWidth().clip(Radius).background(Panel).border(1.dp, Line, Radius)) {
        reading.photo?.let { sample -> PhotoPanel(sample, browse) }
        pages.forEachIndexed { i, page ->
            if (i != 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Line)
            Row(
                Modifier.fillMaxWidth()
                    .clickable(onClickLabel = t(R.string.un_lead), role = Role.Button) { open = i }
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Disc(Icons.AutoMirrored.Rounded.MenuBook, Blue, 40)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val foreign =
                        if (page.language != t.language) "  ·  " + page.language.nativeName else ""
                    Txt(t(R.string.un_wiki) + foreign, 12, Blue, FontWeight.Bold)
                    Txt(page.title, 16, White, FontWeight.ExtraBold)
                    if (page.related) Txt(t(R.string.un_family), 12, Muted)
                    Txt(t(R.string.un_lead), 13, Mint, FontWeight.Bold)
                }
                Icon(
                    Icons.Rounded.ChevronRight,
                    null,
                    tint = Muted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
    pages.getOrNull(open)?.let { page -> IntroductionSheet(page, browse) { open = -1 } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IntroductionSheet(page: Article, browse: (String) -> Unit, close: () -> Unit) {
    val t = LocalLang.current
    val state =
        rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val assets = LocalContext.current.assets
    val content by
        produceState<Result<Introduction?>?>(null, page) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching {
                        assets.open(page.snapshotPath).bufferedReader().use(page::introduction)
                    }
                }
        }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = state,
        containerColor = Ink,
        contentColor = White,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Disc(Icons.AutoMirrored.Rounded.MenuBook, Blue, 38)
            Column(Modifier.weight(1f)) {
                Txt(
                    t(R.string.un_wiki) + "  ·  " + page.language.nativeName,
                    14,
                    White,
                    FontWeight.Bold,
                )
                Txt(
                    t(if (page.related) R.string.un_family else R.string.un_local),
                    12,
                    Mint,
                    FontWeight.Bold,
                )
            }
            IconButton(onClick = close) { Icon(Icons.Rounded.Close, t(R.string.ps_close)) }
        }
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Head(page.title)
            val intro = content?.getOrNull()
            when {
                content == null ->
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth(),
                        color = Mint,
                        trackColor = Line,
                    )
                intro == null -> {
                    Hint(t(R.string.un_no_lead))
                    Secondary(
                        t(R.string.un_link),
                        Icons.AutoMirrored.Rounded.OpenInNew,
                        Modifier.fillMaxWidth(),
                    ) {
                        browse(page.url)
                    }
                }
                else -> {
                    Text(
                        intro.body,
                        style =
                            TextStyle(
                                color = White,
                                fontFamily = Manrope,
                                fontSize = 16.sp,
                                lineHeight = 25.sp,
                                localeList =
                                    androidx.compose.ui.text.intl.LocaleList(
                                        page.language.locale.toLanguageTag()
                                    ),
                                hyphens = Hyphens.Auto,
                            ),
                    )
                    HorizontalDivider(color = Line)
                    Txt(t(R.string.un_by) + "  ·  CC BY-SA 4.0", 13, Blue, FontWeight.Bold)
                    Hint(t(R.string.un_credit_text))
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Secondary(t(R.string.un_article), modifier = Modifier.weight(1f)) {
                            browse(intro.source)
                        }
                        Secondary(t(R.string.un_more_licence), modifier = Modifier.weight(1f)) {
                            browse(Introduction.LICENSE)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoPanel(photo: Photograph, browse: (String) -> Unit) {
    val t = LocalLang.current
    val assets = LocalContext.current.assets
    var full by rememberSaveable(photo.key) { mutableStateOf(false) }
    val image by
        produceState<ImageBitmap?>(null, photo.key) {
            value =
                withContext(Dispatchers.IO) {
                    try {
                        assets.open(photo.path).use {
                            BitmapFactory.decodeStream(it)?.asImageBitmap()
                        }
                    } catch (_: java.io.IOException) {
                        null
                    }
                }
        }
    val bitmap = image
    val label = t(R.string.un_credit)
    val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: 1.86f
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = label) { full = !full }
    ) {
        Box(
            Modifier.fillMaxWidth()
                .background(Deep)
                .then(if (full) Modifier.aspectRatio(ratio) else Modifier.height(170.dp))
        ) {
            if (bitmap != null) {
                Image(
                    bitmap,
                    t(R.string.un_illustrative),
                    Modifier.matchParentSize(),
                    contentScale = if (full) ContentScale.Fit else ContentScale.Crop,
                )
            }
            if (!full)
                Box(
                    Modifier.fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .height(68.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(.83f))
                            )
                        )
                )
            Row(
                Modifier.align(if (full) Alignment.TopStart else Alignment.BottomStart)
                    .padding(12.dp)
                    .clip(Capsule)
                    .background(Ink.copy(.82f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    if (full) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                    null,
                    tint = White,
                    modifier = Modifier.size(14.dp),
                )
                Txt(t(R.string.un_illustrative), 12, White, FontWeight.Bold)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Txt(photo.author + "  ·  " + photo.license, 12, White, FontWeight.Bold)
                Txt("Wikimedia Commons", 12, Muted)
            }
            Icon(
                if (full) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                label,
                Modifier.size(22.dp),
                tint = Muted,
            )
        }
    }
    if (full) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Txt(photo.title, 14, White, FontWeight.Bold)
            Hint(t(R.string.un_example_note))
            Hint(t(R.string.un_format))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Secondary(t(R.string.un_source), modifier = Modifier.weight(1f)) {
                    browse(photo.originalUrl)
                }
                Secondary(t(R.string.un_licence), modifier = Modifier.weight(1f)) {
                    browse(photo.legalUrl)
                }
            }
        }
    }
    HorizontalDivider(color = Line)
}
