package com.travelaieditor.nativeapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// v23.0 Obsidian Cinema Pro Palette (Neutral OLED Carbon — Zero Blue Cast for True Color Grading)
val BgDeep = Color(0xFF08080A)
val BgElev = Color(0xFF101014)
val CardTop = Color(0xFF16161C)
val CardBottom = Color(0xFF111116)
val CardBg = Color(0xFF121217)
val ElevBg = Color(0xFF1C1C23)
val BorderCol = Color(0xFF24242E)
val BorderStrong = Color(0xFF3A3A4A)
val TealAccent = Color(0xFF2EE6C8)
val SkyAccent = Color(0xFF38BDF8)
val BlueAccent = Color(0xFF5B9BFF)
val AmberAccent = Color(0xFFF6AD3C)
val DangerRed = Color(0xFFEF4444)
val TextPrimary = Color(0xFFF6F6F9)
val MutedText = Color(0xFF9194A1)

val TealGradient = Brush.horizontalGradient(listOf(Color(0xFF2EE6C8), Color(0xFF14B8A6), Color(0xFF0EA5E9)))
val BlueGradient = Brush.horizontalGradient(listOf(Color(0xFF6366F1), Color(0xFF5B9BFF), Color(0xFF38BDF8)))
val CardGradient = Brush.verticalGradient(listOf(CardTop, CardBottom))
val CardBorderBrush = Brush.verticalGradient(listOf(Color(0x26FFFFFF), Color(0x0AFFFFFF)))

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardGradient)
            .border(0.6.dp, CardBorderBrush, RoundedCornerShape(18.dp))
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
fun StudioPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = BlueAccent
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) accentColor.copy(alpha = 0.22f) else ElevBg)
            .border(
                width = 1.dp,
                color = if (selected) accentColor else Color(0x20FFFFFF),
                shape = RoundedCornerShape(999.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) accentColor else MutedText,
            maxLines = 1
        )
    }
}

@Composable
fun StudioGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isTeal: Boolean = true
) {
    val brush = if (isTeal) TealGradient else BlueGradient
    val textColor = if (isTeal) Color(0xFF041318) else Color.White
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(if (enabled) brush else Brush.horizontalGradient(listOf(ElevBg, ElevBg)))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (enabled) textColor else MutedText,
            maxLines = 1
        )
    }
}

@Composable
fun StudioSegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BgElev)
            .border(1.dp, BorderCol, RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        tabs.forEachIndexed { idx, title ->
            val active = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (active) ElevBg else Color.Transparent)
                    .border(
                        width = if (active) 1.dp else 0.dp,
                        color = if (active) BorderStrong else Color.Transparent,
                        shape = RoundedCornerShape(9.dp)
                    )
                    .clickable { onSelect(idx) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) TealAccent else MutedText,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun StudioBadge(
    text: String,
    color: Color = TealAccent,
    bgColor: Color = ElevBg
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .border(1.dp, BorderCol, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text = text, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

/**
 * Real-time ColorMatrix approximation for all 20 LUTs so Compose Image thumbnails
 * and live style preview show accurate color grading with 0% GPU overhead!
 */
fun lutPreviewColorFilter(
    lutId: String,
    intensity: Float = 1f,
    exposure: Float = 0f,
    contrast: Float = 0f,
    warmth: Float = 0f
): ColorFilter? {
    val a = intensity.coerceIn(0f, 1f)
    val hasAdj = kotlin.math.abs(exposure) > 0.01f || kotlin.math.abs(contrast) > 0.01f || kotlin.math.abs(warmth) > 0.01f
    if (a <= 0.02f && !hasAdj) return null

    // (rScale, gScale, bScale, rOff, gOff, bOff, sat)
    val params = when (lutId) {
        "japanese_airy" -> floatArrayOf(0.97f, 0.99f, 1.03f, 10f, 11f, 14f, 0.90f)
        "kyoto_cyan_film" -> floatArrayOf(0.94f, 1.01f, 1.05f, 4f, 5f, 8f, 0.80f)
        "hokkaido_snow" -> floatArrayOf(0.95f, 0.99f, 1.07f, 8f, 9f, 12f, 0.86f)
        "tokyo_street" -> floatArrayOf(1.12f, 1.12f, 1.16f, -12f, -12f, -8f, 0.92f)
        "island_aqua" -> floatArrayOf(1.02f, 1.06f, 1.09f, 0f, 3f, 5f, 1.20f)
        "kodak_portra_gold" -> floatArrayOf(1.07f, 1.02f, 0.91f, 6f, 4f, 2f, 1.06f)
        "fuji_classic_chrome" -> floatArrayOf(1.04f, 1.04f, 1.01f, -4f, -3f, -2f, 0.76f)
        "retro_90s_brown" -> floatArrayOf(1.05f, 0.97f, 0.84f, 11f, 8f, 9f, 0.82f)
        "old_town_amber" -> floatArrayOf(1.10f, 1.00f, 0.83f, 6f, 2f, 0f, 1.08f)
        "bw_documentary" -> floatArrayOf(1.18f, 1.18f, 1.18f, -16f, -16f, -16f, 0.0f)
        "cinematic_teal_orange" -> floatArrayOf(1.06f, 1.02f, 1.04f, 4f, 0f, 6f, 1.10f)
        "nordic_wilderness" -> floatArrayOf(0.91f, 0.99f, 1.08f, -2f, 0f, 5f, 0.70f)
        "morocco_warm_sand" -> floatArrayOf(1.09f, 1.01f, 0.85f, 5f, 2f, 0f, 0.94f)
        "cyber_neon_night" -> floatArrayOf(1.14f, 0.96f, 1.18f, -6f, -4f, 10f, 1.28f)
        "epic_moody_dark" -> floatArrayOf(0.88f, 0.90f, 0.95f, -8f, -8f, -4f, 0.68f)
        "cafe_warm_roast" -> floatArrayOf(1.08f, 1.01f, 0.87f, 6f, 3f, 2f, 1.06f)
        "dessert_cream_soft" -> floatArrayOf(1.03f, 1.01f, 0.99f, 11f, 10f, 11f, 0.94f)
        "night_market_vivid" -> floatArrayOf(1.09f, 1.03f, 0.99f, 4f, 2f, 2f, 1.24f)
        "clean_bright_white" -> floatArrayOf(1.04f, 1.04f, 1.04f, 7f, 7f, 7f, 1.02f)
        else -> floatArrayOf(1.02f, 1.02f, 1.02f, 0f, 0f, 0f, 1.03f)
    }

    val expGain = Math.pow(2.0, exposure.toDouble()).toFloat()
    val cGain = 1f + contrast
    val cOff = (1f - cGain) * 127.5f

    val rS = (1f + (params[0] - 1f) * a) * expGain * cGain
    val gS = (1f + (params[1] - 1f) * a) * expGain * cGain
    val bS = (1f + (params[2] - 1f) * a) * expGain * cGain
    val rO = params[3] * a + cOff + warmth * 34f
    val gO = params[4] * a + cOff
    val bO = params[5] * a + cOff - warmth * 34f
    val sat = 1f + (params[6] - 1f) * a

    val satMatrix = ColorMatrix().apply { setToSaturation(sat) }
    val scaleMatrix = ColorMatrix(
        floatArrayOf(
            rS, 0f, 0f, 0f, rO,
            0f, gS, 0f, 0f, gO,
            0f, 0f, bS, 0f, bO,
            0f, 0f, 0f, 1f, 0f
        )
    )
    satMatrix.timesAssign(scaleMatrix)
    return ColorFilter.colorMatrix(satMatrix)
}
