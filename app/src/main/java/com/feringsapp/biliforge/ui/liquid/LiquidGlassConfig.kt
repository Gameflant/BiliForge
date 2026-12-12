package com.feringsapp.biliforge.ui.liquid

import com.feringsapp.biliforge.ui.UiSettings

/**
 * 液态玻璃效果分级开关（跟随外观设置实时生效）。
 *
 *  折射（RuntimeShader 每帧采样，最重）
 *  陀螺仪倾斜光斑（传感器 50Hz 刷新）
 *  内阴影（额外图形层）
 */
object LiquidGlassConfig {
    val refractionEnabled: Boolean get() = UiSettings.glassRefraction
    val tiltLightEnabled: Boolean get() = UiSettings.glassTiltLight
    val innerShadowEnabled: Boolean get() = UiSettings.glassInnerShadow
}
