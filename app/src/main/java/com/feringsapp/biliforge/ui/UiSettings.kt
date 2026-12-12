package com.feringsapp.biliforge.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.feringsapp.biliforge.data.settings.AppSettings

/** 主题色预设 */
object ThemePalette {
    data class Preset(val label: String, val color: Color)

    val presets = listOf(
        Preset("蓝", Color(0xFF3482FF)),
        Preset("青", Color(0xFF17B3A3)),
        Preset("绿", Color(0xFF2FB35C)),
        Preset("紫", Color(0xFF8A5CF6)),
        Preset("橙", Color(0xFFF1862E)),
        Preset("粉", Color(0xFFE0559B)),
    )

    fun colorOf(index: Int): Color = presets[index.coerceIn(0, presets.size - 1)].color
}

/** 全局 UI 状态（Compose 状态，设置页修改后主界面实时生效） */
object UiSettings {

    /** 液态玻璃底栏（关闭后底栏为纯色，且不再录制内容纹理 → 最省性能） */
    var glassEnabled by mutableStateOf(true)

    /** 全局字体缩放 */
    var fontScale by mutableStateOf(1.0f)

    /** 液态玻璃重特效 */
    var glassRefraction by mutableStateOf(false)
    var glassTiltLight by mutableStateOf(false)
    var glassInnerShadow by mutableStateOf(false)

    /** 主题色索引 */
    var themeColorIndex by mutableStateOf(0)

    /** 提取页显示真实封面 */
    var showCover by mutableStateOf(true)

    /** 硬件转码加速总开关 */
    var hwAccel by mutableStateOf(false)

    /** 加速方式："A" = ffmpeg 硬件编码器 / "B" = App 内零拷贝链路 */
    var hwMode by mutableStateOf("A")

    /** 合集模式（设置中开启后，合集视频从单集列表移除） */
    var seasonMode by mutableStateOf(false)

    /** 实验室功能总开关 */
    var labEnabled by mutableStateOf(false)

    /** 智能存储（依赖 labEnabled） */
    var smartStorage by mutableStateOf(false)

    val themePrimary: Color get() = ThemePalette.colorOf(themeColorIndex)

    /** 启动时从 SharedPreferences 载入 */
    fun load(context: Context) {
        glassEnabled = AppSettings.glassEnabled(context)
        fontScale = AppSettings.fontScale(context)
        glassRefraction = AppSettings.glassRefraction(context)
        glassTiltLight = AppSettings.glassTiltLight(context)
        glassInnerShadow = AppSettings.glassInnerShadow(context)
        themeColorIndex = AppSettings.themeColorIndex(context)
        showCover = AppSettings.showCover(context)
        hwAccel = AppSettings.hwAccel(context)
        hwMode = AppSettings.hwMode(context)
        seasonMode = AppSettings.seasonMode(context)
        labEnabled = AppSettings.labEnabled(context)
        smartStorage = AppSettings.smartStorage(context)
    }
}
