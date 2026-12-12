package com.feringsapp.biliforge.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import com.feringsapp.biliforge.ui.UiSettings

/**
 * BiliForge 主题：MIUIX（HyperOS 设计语言）包装。
 * 深色/浅色跟随系统；主色与字体大小来自外观设置。
 */
@Composable
fun BiliForgeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val primary = UiSettings.themePrimary
    val density = LocalDensity.current

    CompositionLocalProvider(
        LocalDensity provides Density(
            density = density.density,
            fontScale = density.fontScale * UiSettings.fontScale,
        ),
    ) {
        MiuixTheme(
            colors = if (dark) {
                darkColorScheme(primary = primary, primaryVariant = primary)
            } else {
                lightColorScheme(primary = primary, primaryVariant = primary)
            },
            content = content,
        )
    }
}
