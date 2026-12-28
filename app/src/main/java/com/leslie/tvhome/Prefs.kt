package com.leslie.tvhome

import android.content.Context
import android.content.SharedPreferences

/**
 * What the TV can afford. Low-end TVs (little memory, or Android 9/10, which ship on older chips)
 * get the cheaper look by default; every such default can be changed in 主屏幕设置.
 */
object Device {
    @Volatile private var lowEnd: Boolean? = null

    fun isLowEnd(ctx: Context): Boolean = lowEnd ?: run {
        val am = ctx.getSystemService(android.app.ActivityManager::class.java)
        val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        (am.isLowRamDevice || mem.totalMem < 2_500L * 1024 * 1024 || android.os.Build.VERSION.SDK_INT < 30 ||
            Runtime.getRuntime().availableProcessors() < 4).also { lowEnd = it }
    }
}

/** All user settings in one place. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("tvhome", Context.MODE_PRIVATE)

    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(listener)
    fun unobserve(listener: SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(listener)
    fun wallpaperVideoChanged() = sp.edit().putLong("wallpaper_video_revision", System.nanoTime()).apply()

    /** Show the default profile portrait beside the home-screen clock and controls. */
    var showAvatar: Boolean
        get() = sp.getBoolean("show_avatar", true)
        set(v) = sp.edit().putBoolean("show_avatar", v).apply()

    /** tvOS-inspired Dynamic Text within Tigris (not a global Android text override). */
    var textScale: Float
        get() = sp.getFloat("tigris_text_scale", 1f).coerceIn(0.9f, 1.3f)
        set(v) = sp.edit().putFloat("tigris_text_scale", v.coerceIn(0.9f, 1.3f)).apply()

    fun nextTextScale() {
        val options = listOf(0.9f, 1f, 1.15f, 1.3f)
        val index = options.indexOfFirst { kotlin.math.abs(textScale - it) < 0.01f }
        textScale = options[(index + 1) % options.size]
    }

    /** Single shared desktop layout, retaining original pre-profile preference keys. */
    var order: List<String>
        get() = sp.getString("order", "")!!.split(',').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("order", v.joinToString(",")).apply()

    /** tvOS first-row Dock count (5 by default, 6 only after an explicit choice). */
    var dockColumns: Int
        get() = DockLayout.normalized(sp.getInt("dock_columns", DockLayout.DEFAULT_COLUMNS))
        set(value) = sp.edit().putInt("dock_columns", DockLayout.normalized(value)).apply()

    /** New installs and upgrades start in fixed manual order; the user can opt in. */
    var recentFirst: Boolean
        get() = sp.getBoolean("recent_first", false)
        set(v) = sp.edit().putBoolean("recent_first", v).apply()

    var hidden: Set<String>
        get() = sp.getStringSet("hidden", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("hidden", v).apply()

    /** Packages that memory cleanup never stops (casting receivers etc.). */
    var keep: Set<String>
        get() {
            val saved = sp.getStringSet("keep", null)?.toSet() ?: return DEFAULT_KEEP
            // Defaults added in a later version join a list the user already saved, once.
            val seen = sp.getStringSet("keep_defaults", null) ?: KEEP_UNTRACKED
            val added = DEFAULT_KEEP - seen
            if (added.isEmpty()) return saved
            val merged = saved + added
            sp.edit().putStringSet("keep", merged).putStringSet("keep_defaults", DEFAULT_KEEP).apply()
            return merged
        }
        set(v) = sp.edit().putStringSet("keep", v).putStringSet("keep_defaults", DEFAULT_KEEP).apply()

    var cleanOnStandby: Boolean
        get() = sp.getBoolean("clean_on_standby", false)
        set(v) = sp.edit().putBoolean("clean_on_standby", v).apply()

    /** Hours between automatic cleanups; 0 = off. */
    var cleanIntervalHours: Int
        get() = sp.getInt("clean_interval", 0)
        set(v) = sp.edit().putInt("clean_interval", v).apply()

    var shutdownOnPowerKey: Boolean
        get() = sp.getBoolean("shutdown_on_power", false)
        set(v) = sp.edit().putBoolean("shutdown_on_power", v).apply()

    /** One of [Backgrounds.THEMES] keys, or a rotating photo source: "daily" (Bing) or "anime" (Wallhaven). */
    var background: String
        get() = sp.getString("background", "daily")!!
        set(v) = sp.edit().putString("background", v).apply()

    var wallhavenQuery: String
        get() = sp.getString("wallhaven_query", "landscape")!!
        set(v) = sp.edit().putString("wallhaven_query", v).apply()
    var wallhavenCategories: String
        get() = sp.getString("wallhaven_categories", "100")!!
        set(v) = sp.edit().putString("wallhaven_categories", v).apply()
    var wallhavenSorting: String
        get() = sp.getString("wallhaven_sorting", "toplist")!!
        set(v) = sp.edit().putString("wallhaven_sorting", v).apply()
    var wallhavenResolution: String
        get() = sp.getString("wallhaven_resolution", "3840x2160")!!
        set(v) = sp.edit().putString("wallhaven_resolution", v).apply()

    /** Minutes between background photo changes. */
    var wallMinutes: Int
        get() = sp.getInt("wall_minutes", 30)
        set(v) = sp.edit().putInt("wall_minutes", v).apply()

    /** Image processing resolution: auto (safe), 1080p, or force UHD on capable TVs. */
    var wallQuality: String
        get() = sp.getString("wall_quality", MediaQuality.AUTO)!!
        set(v) = sp.edit().putString("wall_quality", v).apply()

    /** Aerial stream preference; never bypass the hardware decoder capability check. */
    var aerialQuality: String
        get() = sp.getString("aerial_quality", MediaQuality.AUTO)!!
        set(v) = sp.edit().putString("aerial_quality", v).apply()

    /** Seconds each photo stays up in the photo frame. */
    var frameSeconds: Int
        get() = sp.getInt("frame_seconds", 30)
        set(v) = sp.edit().putInt("frame_seconds", v).apply()

    /**
     * Minutes the home screen must sit idle before the photo frame.
     * After verified takeover, the optional unified mode also controls the system dream timer.
     */
    var frameIdleMinutes: Int
        get() = FrameIdlePolicy.minutes(sp.getInt("frame_idle_minutes", FrameIdlePolicy.DEFAULT_MINUTES))
        set(v) = sp.edit().putInt("frame_idle_minutes", FrameIdlePolicy.minutes(v)).apply()

    var unifiedIdle: Boolean
        get() = sp.getBoolean("unified_idle", true)
        set(v) = sp.edit().putBoolean("unified_idle", v).apply()

    /** The photo frame is the system screensaver (instead of Sony's). */
    var frameScreensaver: Boolean
        get() = sp.getBoolean("frame_screensaver", false)
        set(v) = sp.edit().putBoolean("frame_screensaver", v).apply()

    val frameScreensaverConfigured: Boolean get() = sp.contains("frame_screensaver")

    /** Preinstalled apps removed for this user from the long-press menu; restorable in settings. */
    var removed: Set<String>
        get() = sp.getStringSet("removed", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("removed", v).apply()

    var adbAuthorized: Boolean
        get() = sp.getBoolean("adb_ok", false)
        set(v) = sp.edit().putBoolean("adb_ok", v).apply()

    var lastClean: String
        get() = sp.getString("last_clean", "")!!
        set(v) = sp.edit().putString("last_clean", v).apply()

    /** The screensaver before the photo frame took over, put back when it is turned off. */
    var prevScreensaver: String
        get() = sp.getString("prev_screensaver", "")!!
        set(v) = sp.edit().putString("prev_screensaver", v).apply()

    /** What the photo frame / screensaver shows: [SAVER_PHOTOS], [SAVER_AERIAL] or [SAVER_CLOCK]. */
    var saverMode: String
        get() = sp.getString("saver_mode", SAVER_PHOTOS)!!
        set(v) = sp.edit().putString("saver_mode", v).apply()

    /** The clock screensaver's look, one of [CLOCK_SAVER_STYLES]. */
    var clockSaverStyle: String
        get() = sp.getString("clock_saver_style", CLOCK_SAVER_NEON)!!.takeIf { it in CLOCK_SAVER_STYLES } ?: CLOCK_SAVER_NEON
        set(v) = sp.edit().putString("clock_saver_style", v).apply()

    /** When this app's picked icon last changed ([TileIcons]); part of its tile's cache key. 0: none ever. */
    fun tileIconStamp(pkg: String): Long = sp.getLong("tile_icon_$pkg", 0L)

    /** The most recent tile picture change anywhere, so Home redraws its tiles on return. */
    val tileIconRevision: Long get() = sp.getLong("tile_icon_rev", 0L)

    fun noteTileIcon(pkg: String) {
        val now = System.currentTimeMillis()
        sp.edit().putLong("tile_icon_$pkg", now).putLong("tile_icon_rev", now).commit()
    }

    /** Each clock style keeps its own colour, an index into [ClockThemes]. */
    fun clockColor(style: String): Int = sp.getInt("clock_color_$style", 0)
    fun setClockColor(style: String, index: Int) = sp.edit().putInt("clock_color_$style", index).apply()

    /** Seconds on the clock; without them the colon blinks. */
    var clockSeconds: Boolean
        get() = sp.getBoolean("clock_seconds", false)
        set(v) = sp.edit().putBoolean("clock_seconds", v).apply()

    /** A tick every second while seconds are shown. */
    var clockTick: Boolean
        get() = sp.getBoolean("clock_tick", true)
        set(v) = sp.edit().putBoolean("clock_tick", v).apply()

    /** The buzz of the neon tubes striking up. */
    var neonBuzz: Boolean
        get() = sp.getBoolean("neon_buzz", true)
        set(v) = sp.edit().putBoolean("neon_buzz", v).apply()

    /** Snow or stars around the clock, one of [CLOCK_EFFECTS]. */
    var clockEffect: String
        get() = sp.getString("clock_effect", CLOCK_EFFECT_NONE)!!.takeIf { it in CLOCK_EFFECTS } ?: CLOCK_EFFECT_NONE
        set(v) = sp.edit().putString("clock_effect", v).apply()

    /** Keep the home screen in front on firmwares that pin Home to their own launcher (Guard.kt). */
    var guard: Boolean
        get() = sp.getBoolean("guard", false)
        set(v) = sp.edit().putBoolean("guard", v).apply()

    /** Switch ADB debugging back on whenever the firmware turns it off (Xiaomi does on wake). */
    var keepAdb: Boolean
        get() = sp.getBoolean("keep_adb", false)
        set(v) = sp.edit().putBoolean("keep_adb", v).apply()

    /**
     * Android 12+: keep filtering every key, not only while the stock launcher is open.
     * Off by default. Ignored on Xiaomi, which answers Home when this app pauses.
     */
    var persistentHomeFilter: Boolean
        get() = sp.getBoolean("persistent_home_filter", false)
        set(v) = sp.edit().putBoolean("persistent_home_filter", v).apply()

    /** Times the process was revived after a force-stop, comma-separated epoch millis. */
    var revivals: String
        get() = sp.getString("revivals", "")!!
        set(v) = sp.edit().putString("revivals", v).apply()

    /** Kept on disk while the home screen is in front, so a new process can tell how the last one ended. */
    var homeInFront: Boolean
        get() = sp.getBoolean("home_in_front", false)
        set(v) = sp.edit().putBoolean("home_in_front", v).apply()

    /** Picture links for the "custom" background, one per line (an image, or an API that returns one). */
    var customWallUrls: String
        get() = sp.getString("custom_urls", "")!!
        set(v) = sp.edit().putString("custom_urls", v).apply()

    /** JSON URL for the custom Top Shelf. Empty leaves built-in shelves unchanged. */
    var shelfCustomUrl: String
        get() = sp.getString("shelf_custom_url", "")!!
        set(v) = sp.edit().putString("shelf_custom_url", v).apply()

    /** Dock package the custom Top Shelf is shown for. */
    var shelfCustomPkg: String
        get() = sp.getString("shelf_custom_pkg", "")!!
        set(v) = sp.edit().putString("shelf_custom_pkg", v).apply()

    /** TV inputs pinned to the home grid, as [InputTile.key] strings. */
    var pinnedInputs: Set<String>
        get() = sp.getStringSet("pinned_inputs", emptySet())!!.toSet()
        set(v) = sp.edit().putStringSet("pinned_inputs", v).apply()

    /** Explicit opt-in. Never request weather or geolocation while false. */
    var weatherEnabled: Boolean
        get() = sp.getBoolean("weather_enabled", com.leslie.tvhome.features.Features.weather.defaultEnabled)
        set(v) = sp.edit().putBoolean("weather_enabled", v).apply()

    var weatherFahrenheit: Boolean
        get() = sp.getBoolean("weather_fahrenheit", false)
        set(v) = sp.edit().putBoolean("weather_fahrenheit", v).apply()

    /** Chosen by the user via Open-Meteo geocoding, never inferred from IP. */
    var weatherCity: String
        get() = sp.getString("weather_city", "")!!
        set(v) = sp.edit().putString("weather_city", v).apply()

    var weatherLatitude: Double
        get() = sp.getString("weather_latitude", "0")!!.toDoubleOrNull() ?: 0.0
        set(v) = sp.edit().putString("weather_latitude", v.toString()).apply()

    var weatherLongitude: Double
        get() = sp.getString("weather_longitude", "0")!!.toDoubleOrNull() ?: 0.0
        set(v) = sp.edit().putString("weather_longitude", v.toString()).apply()

    /** 0 = instant conditions only; 1..7 = forecast day columns on the card. */
    var weatherForecastDays: Int
        get() = sp.getInt("weather_forecast_days", 5).coerceIn(0, 7)
        set(v) = sp.edit().putInt("weather_forecast_days", v.coerceIn(0, 7)).apply()

    /** Wind speed unit on the card: [Weather.WIND_KMH], [WIND_MS], [WIND_MPH] or [WIND_KN]. */
    var weatherWindUnit: String
        get() = sp.getString("weather_wind_unit", Weather.WIND_KMH)!!
        set(v) = sp.edit().putString("weather_wind_unit",
            if (Weather.WIND_UNITS.contains(v)) v else Weather.WIND_KMH).apply()

    /** Atmospheric pressure unit: [Weather.PRESSURE_HPA], [PRESSURE_MMHG] or [PRESSURE_INHG]. */
    var weatherPressureUnit: String
        get() = sp.getString("weather_pressure_unit", Weather.PRESSURE_HPA)!!
        set(v) = sp.edit().putString("weather_pressure_unit",
            if (Weather.PRESSURE_UNITS.contains(v)) v else Weather.PRESSURE_HPA).apply()

    /** 24-hour clock ("14:05") instead of "2:05 PM". */
    var clock24: Boolean
        get() = sp.getBoolean("clock_24", false)
        set(v) = sp.edit().putBoolean("clock_24", v).apply()

    /** [CLOCK_CORNER] (small, top right), [CLOCK_LARGE] (date and a large clock top left, as before v1.9) or [CLOCK_OFF]. */
    var clockStyle: String
        get() = sp.getString("clock_style", CLOCK_CORNER)!!
        set(v) = sp.edit().putString("clock_style", v).apply()

    /** [AUTO], [CC_GLASS] or [CC_PANEL]; see [ccGlass]. */
    var ccStyle: String
        get() = sp.getString("cc_style", AUTO)!!
        set(v) = sp.edit().putString("cc_style", v).apply()

    /** The Control Center uses floating glass controls rather than one plain panel. */
    fun ccGlass(ctx: Context) = when (ccStyle) {
        CC_GLASS -> true
        CC_PANEL -> false
        // Extreme glass has no meaning on the plain panel, so auto follows it.
        else -> extremeGlass || !Device.isLowEnd(ctx)
    }

    /**
     * Screen-space refraction, three-channel dispersion and the heavier rim
     * model. Off by default; intended for a TV whose GPU can sustain it.
     */
    var extremeGlass: Boolean
        get() = sp.getBoolean("extreme_glass", false)
        set(v) = sp.edit().putBoolean("extreme_glass", v).apply()

    var glassLightTint: Float
        get() = sp.getFloat("glass_light_tint", 1f).coerceIn(0f, 1.5f)
        set(v) = sp.edit().putFloat("glass_light_tint", v.coerceIn(0f, 1.5f)).apply()

    var glassDarkTint: Float
        get() = sp.getFloat("glass_dark_tint", 1f).coerceIn(0f, 1.5f)
        set(v) = sp.edit().putFloat("glass_dark_tint", v.coerceIn(0f, 1.5f)).apply()

    var reduceGlassTransparency: Boolean
        get() = sp.getBoolean("reduce_glass_transparency", false)
        set(v) = sp.edit().putBoolean("reduce_glass_transparency", v).apply()

    fun glassTint(darkTheme: Boolean) = if (darkTheme) glassDarkTint else glassLightTint

    fun rememberedGlassInk(surface: String): Boolean? =
        if (sp.contains("glass_ink_$surface")) sp.getBoolean("glass_ink_$surface", false) else null

    fun rememberGlassInk(surface: String, light: Boolean) {
        if (rememberedGlassInk(surface) != light) sp.edit().putBoolean("glass_ink_$surface", light).apply()
    }

    fun solidGlass(ctx: Context) = reduceGlassTransparency ||
        android.provider.Settings.Secure.getInt(ctx.contentResolver, "high_text_contrast_enabled", 0) == 1

    /**
     * Preview-only art direction. BRAND selects native TV banners, validated adaptive
     * layers, then normal native icons; CLASSIC is the unchanged v2.0.26 frost tile.
     * A per-package override may choose the simpler ICON or BANNER path.
     */
    var appTileStyle: String
        get() = sp.getString("app_tile_style", TILE_BRAND) ?: TILE_BRAND
        set(v) = sp.edit().putString("app_tile_style", if (v == TILE_CLASSIC) TILE_CLASSIC else TILE_BRAND).apply()

    /** Keep all layout geometry in sync when experimenting with tvOS 5:3 vs TV 16:9. */
    var appTileAspect: String
        get() = sp.getString("app_tile_aspect", TILE_WIDE) ?: TILE_WIDE
        set(v) = sp.edit().putString("app_tile_aspect", if (v == TILE_TVOS) TILE_TVOS else TILE_WIDE).apply()

    /** Per-app artwork source override; stored by package, no hand-maintained allowlist. */
    fun appTileSource(pkg: String): String = sp.getString("tile_source_" + pkg, TILE_AUTO) ?: TILE_AUTO

    fun setAppTileSource(pkg: String, mode: String) {
        val allowed = setOf(TILE_AUTO, TILE_BANNER, TILE_ICON, TILE_CLASSIC)
        sp.edit().putString("tile_source_" + pkg, if (mode in allowed) mode else TILE_AUTO).apply()
    }

    /** [AUTO], [FOCUS_TVOS] (tilt and a gliding highlight) or [FOCUS_SIMPLE] (scale and shadow only). */
    var focusStyle: String
        get() = sp.getString("focus_style", AUTO)!!
        set(v) = sp.edit().putString("focus_style", v).apply()

    fun focusTvos(ctx: Context) = when (focusStyle) { FOCUS_TVOS -> true; FOCUS_SIMPLE -> false; else -> !Device.isLowEnd(ctx) }

    /** When the boot animation plays: [INTRO_OFF], [INTRO_BOOT] (after a cold boot) or [INTRO_WAKE] (also on wake from standby). */
    var intro: String
        get() = sp.getString("intro", INTRO_BOOT)!!
        set(v) = sp.edit().putString("intro", v).apply()

    /** What plays: uploaded or bundled video ([INTRO_VIDEO]), or the Tigris wordmark ([INTRO_WORDMARK]). */
    var introSource: String
        get() = sp.getString("intro_source", INTRO_VIDEO)!!
        set(v) = sp.edit().putString("intro_source", v).apply()

    /** The settings icon: the user's own picture when there is one (true), or the built-in gear. */
    var ownIcon: Boolean
        get() = sp.getBoolean("own_icon", true)
        set(v) = sp.edit().putBoolean("own_icon", v).apply()

    /** The settings page on its uploaded picture ([SettingsActivity.backdropFile]) rather than plain dark. */
    var settingsBg: Boolean
        get() = sp.getBoolean("settings_bg", true)
        set(v) = sp.edit().putBoolean("settings_bg", v).apply()

    /**
     * How long the screen stays black on wake before the intro starts. Many panels (OLED especially)
     * light up seconds after Android reports the screen on, and nothing tells the app when.
     */
    var wakeDelay: Int
        get() = sp.getInt("wake_delay", 5000)
        set(v) = sp.edit().putInt("wake_delay", v.coerceIn(0, 15_000)).apply()

    var introSound: Boolean
        get() = sp.getBoolean("intro_sound", true)
        set(v) = sp.edit().putBoolean("intro_sound", v).apply()

    /** When the boot animation last played after a boot ([Intro.bootStamp]), so it plays once per boot. */
    var introBoot: Long
        get() = sp.getLong("intro_boot", 0L)
        set(v) = sp.edit().putLong("intro_boot", v).apply()

    /** Only Continue completes first use; previews do not change this preference. */
    var welcomeCompleted: Boolean
        get() = sp.getBoolean("welcome_completed", false)
        set(v) = sp.edit().putBoolean("welcome_completed", v).apply()

    companion object {
        const val SAVER_PHOTOS = "photos"
        const val SAVER_AERIAL = "aerial"
        const val SAVER_CLOCK = "clock"
        val SAVER_MODES = listOf(SAVER_PHOTOS, SAVER_AERIAL, SAVER_CLOCK)
        const val CLOCK_SAVER_NEON = "neon"
        const val CLOCK_SAVER_FLIP = "flip"
        const val CLOCK_SAVER_MINIMAL = "minimal"
        const val CLOCK_SAVER_LCD = "lcd"
        val CLOCK_SAVER_STYLES = listOf(CLOCK_SAVER_NEON, CLOCK_SAVER_FLIP, CLOCK_SAVER_LCD, CLOCK_SAVER_MINIMAL)
        const val CLOCK_EFFECT_NONE = "none"
        const val CLOCK_EFFECT_SNOW = "snow"
        const val CLOCK_EFFECT_STARS = "stars"
        val CLOCK_EFFECTS = listOf(CLOCK_EFFECT_NONE, CLOCK_EFFECT_SNOW, CLOCK_EFFECT_STARS)

        const val AUTO = "auto"
        const val CLOCK_CORNER = "corner"
        const val CLOCK_LARGE = "large"
        const val CLOCK_OFF = "off"
        const val CC_GLASS = "glass"
        const val CC_PANEL = "panel"
        const val FOCUS_TVOS = "tvos"
        const val FOCUS_SIMPLE = "simple"
        const val TILE_BRAND = "brand"
        const val TILE_CLASSIC = "classic"
        const val TILE_WIDE = "wide"
        const val TILE_TVOS = "tvos"
        const val TILE_AUTO = "auto"
        const val TILE_BANNER = "banner"
        const val TILE_ICON = "icon"
        const val INTRO_OFF = "off"
        const val INTRO_BOOT = "boot"
        const val INTRO_WAKE = "wake"
        const val INTRO_VIDEO = "video"
        const val INTRO_WORDMARK = "wordmark"

        val DEFAULT_KEEP = setOf(
            "com.dangbei.screencast",
            "top.jast.miracastreceiver",
            "com.weekd.miracastreceiver",
            "com.xiaodianshi.tv.yst",
            "dev.vodik7.atvtoolsserver",
        )

        /** The defaults from before new ones were tracked; a list saved then has already seen these. */
        private val KEEP_UNTRACKED = setOf("com.dangbei.screencast", "com.xiaodianshi.tv.yst", "dev.vodik7.atvtoolsserver")

        /** Initial grid order on first run; everything else follows alphabetically. */
        val DEFAULT_ORDER = listOf(
            "com.xiaodianshi.tv.yst",
            "com.ktcp.video",
            "com.starcor.mango",
            "com.liskovsoft.smarttubetv.beta",
            "com.douyu.xl.douyutv",
            "com.huya.nftv",
            "com.fongmi.android.tv",
            "com.github.tvbox.osc.tk",
            "org.xbmc.kodi",
            "com.quark.yun.tv",
            "com.dangbei.screencast",
            "tv.twitch.android.app",
            "com.limelight",
            "com.limelight.qiin",
            "com.android.tv.settings",
        )
    }
}
