package com.feringsapp.biliforge.data.settings

import android.content.Context
import android.content.SharedPreferences

/** 应用设置（SharedPreferences 轻量存储） */
object AppSettings {

    private const val PREFS = "biliforge_settings"

    // ---- 输出 ----
    private const val KEY_OUTPUT_DIR = "output_dir"
    private const val KEY_OUTPUT_TREE = "output_tree_uri"
    private const val KEY_SMART_STORAGE = "smart_storage"

    // ---- 实验室 ----
    private const val KEY_LAB_ENABLED = "lab_enabled"

    // ---- 合集 ----
    private const val KEY_SEASON_MODE = "season_mode"

    // ---- 转码加速 ----
    private const val KEY_HW_ACCEL = "hw_accel"
    private const val KEY_HW_MODE = "hw_mode"

    // ---- 外观 ----
    private const val KEY_GLASS = "liquid_glass_enabled"
    private const val KEY_FONT_SCALE = "font_scale"
    private const val KEY_GLASS_REFRACTION = "glass_refraction"
    private const val KEY_GLASS_TILT = "glass_tilt_light"
    private const val KEY_GLASS_SHADOW = "glass_inner_shadow"
    private const val KEY_THEME_COLOR = "theme_color_index"
    private const val KEY_SHOW_COVER = "show_cover"

    /** 预设输出目录（shell 可直接写入） */
    val PRESET_DIRS = listOf(
        "/sdcard/Movies/BiliForge",
        "/sdcard/Download/BiliForge",
        "/sdcard/DCIM/BiliForge",
    )

    private fun p(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---------------- 输出 ----------------

    fun outputDir(context: Context): String =
        p(context).getString(KEY_OUTPUT_DIR, null)
            ?.takeIf { it.isNotBlank() }
            ?: PRESET_DIRS[0]

    fun setOutputDir(context: Context, dir: String) {
        p(context).edit().putString(KEY_OUTPUT_DIR, dir.trim()).apply()
    }

    /** 用户通过系统文件选择器选定的目录（SAF tree URI） */
    fun outputTreeUri(context: Context): String? =
        p(context).getString(KEY_OUTPUT_TREE, null)?.takeIf { it.isNotBlank() }

    fun setOutputTreeUri(context: Context, uri: String?) {
        p(context).edit().apply {
            if (uri.isNullOrBlank()) remove(KEY_OUTPUT_TREE) else putString(KEY_OUTPUT_TREE, uri)
        }.apply()
    }

    /** 智能存储：产物直接进系统媒体库，不写自定义目录 */
    fun smartStorage(context: Context): Boolean =
        p(context).getBoolean(KEY_SMART_STORAGE, false)

    fun setSmartStorage(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_SMART_STORAGE, enabled).apply()
    }

    // ---------------- 实验室 ----------------

    fun labEnabled(context: Context): Boolean =
        p(context).getBoolean(KEY_LAB_ENABLED, false)

    fun setLabEnabled(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_LAB_ENABLED, enabled).apply()
    }

    // ---------------- 合集 ----------------

    /** 合集模式：联网反查合集，合集视频不再出现在单集列表 */
    fun seasonMode(context: Context): Boolean =
        p(context).getBoolean(KEY_SEASON_MODE, false)

    fun setSeasonMode(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_SEASON_MODE, enabled).apply()
    }

    // ---------------- 转码加速 ----------------

    fun hwAccel(context: Context): Boolean = p(context).getBoolean(KEY_HW_ACCEL, false)

    fun setHwAccel(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_HW_ACCEL, enabled).apply()
    }

    /** "A" = ffmpeg 硬件编码器；"B" = App 内零拷贝链路 */
    fun hwMode(context: Context): String = p(context).getString(KEY_HW_MODE, "A") ?: "A"

    fun setHwMode(context: Context, mode: String) {
        p(context).edit().putString(KEY_HW_MODE, mode).apply()
    }

    // ---------------- 外观 ----------------

    fun glassEnabled(context: Context): Boolean =
        p(context).getBoolean(KEY_GLASS, true)

    fun setGlassEnabled(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_GLASS, enabled).apply()
    }

    fun fontScale(context: Context): Float =
        p(context).getFloat(KEY_FONT_SCALE, 1.0f)

    fun setFontScale(context: Context, scale: Float) {
        p(context).edit().putFloat(KEY_FONT_SCALE, scale).apply()
    }

    fun glassRefraction(context: Context): Boolean =
        p(context).getBoolean(KEY_GLASS_REFRACTION, false)

    fun setGlassRefraction(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_GLASS_REFRACTION, enabled).apply()
    }

    fun glassTiltLight(context: Context): Boolean =
        p(context).getBoolean(KEY_GLASS_TILT, false)

    fun setGlassTiltLight(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_GLASS_TILT, enabled).apply()
    }

    fun glassInnerShadow(context: Context): Boolean =
        p(context).getBoolean(KEY_GLASS_SHADOW, false)

    fun setGlassInnerShadow(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_GLASS_SHADOW, enabled).apply()
    }

    fun themeColorIndex(context: Context): Int =
        p(context).getInt(KEY_THEME_COLOR, 0)

    fun setThemeColorIndex(context: Context, index: Int) {
        p(context).edit().putInt(KEY_THEME_COLOR, index).apply()
    }

    /** 提取页视频卡片是否显示真实封面 */
    fun showCover(context: Context): Boolean =
        p(context).getBoolean(KEY_SHOW_COVER, true)

    fun setShowCover(context: Context, enabled: Boolean) {
        p(context).edit().putBoolean(KEY_SHOW_COVER, enabled).apply()
    }
}
