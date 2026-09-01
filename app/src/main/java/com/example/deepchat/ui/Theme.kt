package com.example.deepchat.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * DeepChat 深色主题（DSH 设计规格移植）：
 * 色板提取自 DeepSeek Harness 的 design tokens——
 *   背景 #151517（neutral-bluish-950）/ 表面 #1b1b1c / 气泡 #2c2c2e / 主色 #5686fe（deepseek-450）
 * 浅色主题保留原方案作后备；深色是主打。
 */

// ========== 深色配色（DSH token 对照）==========
private val DarkBackground = Color(0xFF151517)   // dsw-static-neutral-bluish-950
private val DarkSurface = Color(0xFF1B1B1C)      // dsw-static-neutral-bluish-900
private val DarkSurfaceVariant = Color(0xFF2C2C2E)  // dsw-static-neutral-bluish-850（气泡/输入卡）
private val DarkSurfaceHigh = Color(0xFF353638)  // dsw-static-neutral-bluish-800
private val DarkOnSurface = Color(0xFFF9FAFB)    // dsw-static-neutral-bluish-50
private val DarkOnSurfaceVariant = Color(0xFFCFD3D6)  // -300
private val DarkPrimary = Color(0xFF5686FE)      // dsw-static-deepseek-450
private val DarkPrimaryContainer = Color(0xFF283142)  // deepseek-900
private val DarkOnPrimary = Color(0xFFFFFFFF)
private val DarkSecondary = Color(0xFF679EFE)    // deepseek-400
private val DarkSecondaryContainer = Color(0xFF34415B)  // deepseek-800
private val DarkOutline = Color(0xFF353638)      // -800
private val DarkOutlineVariant = Color(0xFF43454A)  // -750
private val DarkError = Color(0xFFF25A5A)        // dsw-static-red-400
private val DarkErrorContainer = Color(0xFF570C0C)  // red-900
private val DarkOnErrorContainer = Color(0xFFFEE2E2)  // red-100
private val DarkTertiary = Color(0xFF4ED17E)     // dsw-static-green-400
private val DarkTertiaryContainer = Color(0xFF233C2C)  // green-900
private val DarkOnTertiaryContainer = Color(0xFFE6FAED)  // green-100

// ========== DSH 语义色（轨迹页/状态栏专用，不进 Material 槽位）==========
val DshThink = Color(0xFF5686FE)          // 思考记录：DeepSeek 蓝
val DshToolOk = Color(0xFF4ED17E)         // 工具成功：绿
val DshToolError = Color(0xFFF25A5A)      // 工具失败：红
val DshLabelTertiary = Color(0xFF81858C)  // 弱化文字（时间戳/统计栏）
val DshBorder = Color(0x1FFFFFFF)         // 白色 12% 描边（dsw-alias-border-l2 暗色值）
val DshAmber = Color(0xFFF7AD31)          // dsw-static-amber-400（权限盾牌/高亮 chip）

// 代码块深色背景
val CodeBlockBgDark = Color(0xFF0D0E13)
val CodeBlockBgLight = Color(0xFFF2F3F7)
val InlineCodeBgDark = Color(0xFF1E2030)
val InlineCodeBgLight = Color(0xFFE8EAF0)

// ========== 浅色配色 ==========
private val LightBackground = Color(0xFFF7F8FC)
private val LightSurface = Color(0xFFFFFFFF)
private val LightSurfaceVariant = Color(0xFFF0F1F6)
private val LightSurfaceHigh = Color(0xFFE6E8EF)
private val LightOnSurface = Color(0xFF1A1B20)
private val LightOnSurfaceVariant = Color(0xFF6B7080)
private val LightPrimary = Color(0xFF5B6AE8)
private val LightPrimaryContainer = Color(0xFFDDE2FF)
private val LightOnPrimary = Color(0xFFFFFFFF)
private val LightSecondary = Color(0xFF8B5CF6)
private val LightSecondaryContainer = Color(0xFFEDE7FF)
private val LightOutline = Color(0xFFDCDDE5)
private val LightOutlineVariant = Color(0xFFC8CAD3)
private val LightError = Color(0xFFE5484D)
private val LightErrorContainer = Color(0xFFFFE5E7)
private val LightOnErrorContainer = Color(0xFF8B1A1D)
private val LightTertiary = Color(0xFF2DB8A8)
private val LightTertiaryContainer = Color(0xFFD4F3EE)
private val LightOnTertiaryContainer = Color(0xFF0E4B43)

private val DeepChatDarkScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnSurface,
    secondary = DarkSecondary,
    onSecondary = DarkOnSurface,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSurface,
    tertiary = DarkTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceTint = DarkPrimary,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = DarkError,
    errorContainer = DarkErrorContainer,
    onError = Color.White,
    onErrorContainer = DarkOnErrorContainer,
)

private val DeepChatLightScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnSurface,
    secondary = LightSecondary,
    onSecondary = LightOnPrimary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSurface,
    tertiary = LightTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceTint = LightPrimary,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = LightError,
    errorContainer = LightErrorContainer,
    onError = Color.White,
    onErrorContainer = LightOnErrorContainer,
)

@Composable
fun DeepChatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DeepChatDarkScheme else DeepChatLightScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = MaterialTheme.typography,
        content = content,
    )
}
