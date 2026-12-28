// Copyright 2026 MuseBridge contributors
// SPDX-License-Identifier: Apache-2.0

package com.musebridge.android.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musebridge.android.ThemeMode

@Immutable
data class MuseBridgePalette(
    val isDark: Boolean,
    val bgCanvas: Color,
    val bgSurface: Color,
    val bgSubtle: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentSoft: Color,
    val statusOk: Color,
    val statusOkBg: Color,
    val statusWarn: Color,
    val statusWarnBg: Color,
    val statusDangerBg: Color,
    val statusDangerFg: Color,
)

val LightPalette = MuseBridgePalette(
    isDark = false,
    bgCanvas = Color(0xFFF8FAFC),
    bgSurface = Color(0xFFFFFFFF),
    bgSubtle = Color(0xFFF1F5F9),
    border = Color(0xFFE2E8F0),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF64748B),
    accent = Color(0xFF2563EB),
    accentSoft = Color(0xFFEFF6FF),
    statusOk = Color(0xFF16A34A),
    statusOkBg = Color(0xFFDCFCE7),
    statusWarn = Color(0xFFD97706),
    statusWarnBg = Color(0xFFFEF3C7),
    statusDangerBg = Color(0xFFFEF2F2),
    statusDangerFg = Color(0xFFDC2626),
)

val DarkPalette = MuseBridgePalette(
    isDark = true,
    bgCanvas = Color(0xFF0B0F17),
    bgSurface = Color(0xFF111827),
    bgSubtle = Color(0xFF161E2E),
    border = Color(0xFF1F2937),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    accent = Color(0xFF3B82F6),
    accentSoft = Color(0xFF172554),
    statusOk = Color(0xFF22C55E),
    statusOkBg = Color(0xFF052E16),
    statusWarn = Color(0xFFF59E0B),
    statusWarnBg = Color(0xFF2E1F05),
    statusDangerBg = Color(0xFF2A1215),
    statusDangerFg = Color(0xFFF87171),
)

val LocalMuseBridgePalette = staticCompositionLocalOf { LightPalette }

object MuseBridgeTheme {
    val colors: MuseBridgePalette
        @Composable get() = LocalMuseBridgePalette.current
}

@Composable
fun MuseBridgeTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = if (useDark) DarkPalette else LightPalette
    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.bgCanvas,
            onBackground = palette.textPrimary,
            surface = palette.bgSurface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgSubtle,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.statusDangerFg,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.bgCanvas,
            onBackground = palette.textPrimary,
            surface = palette.bgSurface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgSubtle,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.statusDangerFg,
        )
    }

    CompositionLocalProvider(LocalMuseBridgePalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    containerColor: Color = MuseBridgeTheme.colors.bgSurface,
    borderColor: Color = MuseBridgeTheme.colors.border,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun StatusPill(
    label: String,
    dotColor: Color,
    backgroundColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(backgroundColor)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}
