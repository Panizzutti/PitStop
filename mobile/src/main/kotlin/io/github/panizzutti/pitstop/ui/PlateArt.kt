package io.github.panizzutti.pitstop.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import io.github.panizzutti.pitstop.R
import io.github.panizzutti.pitstop.adr.*
import kotlin.math.*
import kotlinx.coroutines.*

// Each cell represents the product group or its use. A picture is never used to identify a load.
internal val Good.illustration: Int
    get() =
        when (useKey) {
            "diesel" -> 1
            "petrol" -> 2
            "lpg",
            "lng",
            "cng",
            "hydrogen",
            "cartridge",
            "weld" -> 3
            "coldnitrogen",
            "coldair" -> 4
            "oxygen",
            "argon",
            "helium",
            "co2",
            "nitrogen",
            "compressed",
            "mono" -> if (hazards.any { it.startsWith("22") }) 4 else 5
            "jet" -> 6
            "hot",
            "bitumen" -> 7
            "env",
            "recycling",
            "water" -> 8
            "flam",
            "hydrocarbon",
            "distillates",
            "ester" -> 25
            "alcohol",
            "ethanol",
            "methanol",
            "isopropyl",
            "formaldehyde",
            "acid",
            "acetic",
            "peroxide",
            "formic",
            "hydrochloric",
            "sulfuric",
            "phosphor",
            "nitric" -> 9
            "pesticide",
            "fertiliser",
            "food" -> 10
            "crude",
            "ammonia",
            "aqueous",
            "hotOther" -> 11
            "sodium" -> 30
            "battery" -> 13
            "medical",
            "med",
            "medwaste",
            "safetykit" -> 14
            "carbide",
            "mineral",
            "vanadium",
            "oxide" -> 15
            "paint",
            "pigment",
            "adhesive",
            "adhesives",
            "printing",
            "textile" -> 16
            "filmstock",
            "celluloid" -> 17
            "chlorine",
            "bleach" -> if (un == "1017") 5 else 18
            "cold" -> 19
            "condensers",
            "electronics",
            "fuelcell" -> 20
            "solvent",
            "solvents",
            "caustic",
            "dyes",
            "catalyst" -> 21
            "vehicle",
            "engine" -> 22
            "ice" -> 23
            "stationary",
            "lithium",
            "metalbat" -> 24
            "waterreactive",
            "oxidiser",
            "orgperoxide",
            "polymer",
            "radioactive" -> 25
            "salts" -> 26
            "suppression" -> 27
            "air" -> 28
            "perfume",
            "aroma" -> 29
            "metals" -> 30
            "aerosol",
            "lighter" -> 31
            "blasting",
            "fireworks",
            "arms",
            "explosive",
            "signal",
            "safety",
            "special",
            "devices" -> 12
            "broad",
            "industry" ->
                when (adrClass) {
                    "2" -> 5
                    "3" -> 8
                    "4.1",
                    "4.2",
                    "4.3",
                    "5.1",
                    "5.2" -> 25
                    "6.1",
                    "8" -> if (un.toInt() % 2 == 0) 21 else 9
                    "6.2" -> 14
                    else -> 0
                }
            else -> 0
        }

private val LocalSprites = staticCompositionLocalOf<List<ImageBitmap>> { emptyList() }

@Composable
internal fun PlateIllustrations(content: @Composable () -> Unit) {
    val first = ImageBitmap.imageResource(R.drawable.un_collectibles)
    val second = ImageBitmap.imageResource(R.drawable.un_collectibles_b)
    val bitmaps = remember(first, second) { listOf(first, second) }
    CompositionLocalProvider(LocalSprites provides bitmaps, content = content)
}

@Composable
internal fun CargoArt(index: Int, tone: Color, modifier: Modifier = Modifier) {
    val images = LocalSprites.current
    val sprite = images.getOrNull(index / 16) ?: return
    val cell = index % 16
    Canvas(modifier) {
        val width = size.minDimension
        val glow =
            Brush.radialGradient(
                listOf(tone.copy(.21f), tone.copy(.07f), tone.copy(0f)),
                center,
                width * .73f,
            )
        drawCircle(glow, width * .73f)
        // Faint concentric arcs and a short crosshair evoke the instrument panel.
        drawCircle(tone.copy(.14f), width * .425f, center, style = Stroke(.8.dp.toPx()))
        drawCircle(tone.copy(.105f), width * .53f, center, style = Stroke(.65.dp.toPx()))
        val x = cell % 4
        val y = cell / 4
        val left = x * sprite.width / 4
        val top = y * sprite.height / 4
        val extent = IntSize((x + 1) * sprite.width / 4 - left, (y + 1) * sprite.height / 4 - top)
        val side = width.roundToInt()
        drawImage(
            sprite,
            IntOffset(left, top),
            extent,
            dstOffset =
                IntOffset(
                    ((size.width - side) / 2).roundToInt(),
                    ((size.height - side) / 2).roundToInt(),
                ),
            dstSize = IntSize(side, side),
            filterQuality = FilterQuality.Medium,
        )
    }
}

@Composable
internal fun CollectorSurface(
    rank: Rarity,
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val color = rank.tint
    val shape = if (hero) Radius else RoundedCornerShape(18.dp)
    val bg =
        when (rank) {
            Rarity.COMMON -> Color(0xFF103033)
            Rarity.UNCOMMON -> Color(0xFF132D49)
            Rarity.RARE -> Color(0xFF30234B)
            Rarity.EPIC -> Color(0xFF43223E)
            Rarity.LEGENDARY -> Color(0xFF49341E)
        }
    val border = Brush.linearGradient(listOf(color.copy(.64f), color.copy(.16f), color.copy(.39f)))
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(bg, lerp(Panel, bg, .5f), bg)))
            .drawWithCache {
                val x = size.width
                val h = if (hero) minOf(size.height, 172.dp.toPx()) else size.height
                val y = h * .42f
                val halo =
                    Brush.radialGradient(
                        listOf(color.copy(.185f), color.copy(.01f), color.copy(0f)),
                        Offset(x - h * .46f, y),
                        h * 1.35f,
                    )
                val lines = Path()
                val stripe = if (hero) 14.dp.toPx() else 9.dp.toPx()
                repeat(24) { i ->
                    val pos = x - (i - 8) * stripe
                    lines.moveTo(pos, 0f)
                    lines.lineTo(pos - h * .53f, h)
                }
                val strokes =
                    Brush.horizontalGradient(
                        listOf(color.copy(0f), color.copy(.09f)),
                        x - h * 1.12f,
                        x,
                    )
                onDrawBehind {
                    drawRect(halo)
                    drawPath(lines, strokes, style = Stroke(.75.dp.toPx()))
                    if (hero)
                        drawRect(
                            Brush.verticalGradient(
                                listOf(Panel.copy(0f), Panel.copy(.83f), Panel),
                                startY = h * .5f,
                                endY = h * 1.48f,
                            )
                        )
                }
            }
            .border(1.dp, border, shape)
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier
            ),
        content = content,
    )
}

@Composable
internal fun GradeGem(rank: Rarity, width: Int = 15) {
    val tone = rank.tint
    Canvas(Modifier.size(width.dp)) {
        val r = size.minDimension * .47f
        val x = center.x
        val y = center.y
        val points =
            when (rank) {
                Rarity.COMMON -> 6
                Rarity.UNCOMMON -> 4
                Rarity.RARE -> 8
                Rarity.EPIC -> 12
                Rarity.LEGENDARY -> 10
            }
        val outline = Path()
        val facets = Path()
        repeat(points) { i ->
            val phase = i * 2.0 * Math.PI / points
            val radius = if (i % 2 == 1 && rank >= Rarity.RARE) r * .59f else r
            val px = x + radius * sin(phase).toFloat()
            val py = y - radius * cos(phase).toFloat()
            if (i == 0) {
                outline.moveTo(px, py)
                facets.moveTo(px, py)
            } else {
                outline.lineTo(px, py)
                if (i <= points / 2) facets.lineTo(px, py)
            }
        }
        outline.close()
        facets.close()
        drawPath(
            outline,
            Brush.linearGradient(
                listOf(lerp(tone, Color.White, .62f), tone, lerp(tone, Color.Black, .42f))
            ),
        )
        drawPath(facets, Color.Black.copy(.19f))
        drawPath(outline, tone, style = Stroke(.68.dp.toPx()))
        drawCircle(Color.White.copy(.66f), r * .16f, Offset(x - r * .16f, y - r * .22f))
    }
}
