package com.canteen.menu

import android.content.Context
import android.content.SharedPreferences
import java.io.BufferedReader
import java.io.InputStreamReader
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 菜单仓库：负责读取内置菜单数据、节假日配置，并提供工作日判断与菜单查询。
 *
 * 支持运行时覆盖：
 *  - 菜单数据优先读取内部存储的 menu_override.json（由「更新菜单」写入），
 *    其次读取 assets/menu.json 内置数据。
 *  - 节假日配置优先读取 SharedPreferences 中用户自定义的日期，
 *    其次读取 assets/holidays.json。
 */
class MenuRepository(private val context: Context) {

    companion object {
        const val PREFS = "menu_prefs"
        const val KEY_MENU_OVERRIDE = "menu_override_json"
        const val KEY_CLOUD_MENU = "cloud_menu_json"
        const val KEY_CLOUD_CURRENT_WEEK = "cloud_current_week"
        const val KEY_CLOUD_PUBLISHED_AT = "cloud_published_at"
        const val KEY_EXTRA_HOLIDAYS = "extra_holidays"
        const val KEY_EXTRA_WORKDAYS = "extra_workdays"
        const val KEY_NOTIFY_ENABLED = "notify_enabled"
        const val KEY_NOTIFY_HOUR = "notify_hour"
        const val KEY_NOTIFY_MINUTE = "notify_minute"
        const val KEY_LAST_SENT_DATE = "last_sent_date"

        val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

        /** 默认通知时间 11:00 */
        const val DEFAULT_HOUR = 11
        const val DEFAULT_MINUTE = 0
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- 菜单数据 ----

    /**
     * 读取全部菜单（日期 -> DayMenu）。
     * 优先级：云端已发布菜单（最近一次拉取并缓存的，与网页端一致） > 运行时覆盖 > 内置 menu.json。
     */
    fun loadMenu(): Map<String, DayMenu> {
        val cloudJson = prefs.getString(KEY_CLOUD_MENU, null)
        if (!cloudJson.isNullOrBlank()) {
            return MenuData.parse(cloudJson)
        }
        val overrideJson = prefs.getString(KEY_MENU_OVERRIDE, null)
        if (!overrideJson.isNullOrBlank()) {
            return MenuData.parse(overrideJson)
        }
        return loadAsset("menu.json")?.let { MenuData.parse(it) } ?: emptyMap()
    }

    /**
     * 从云端拉取最新已发布菜单，合并「本周 + 下周」后写入缓存，并返回合并结果。
     * 拉取失败时保留旧缓存（若有）并抛异常，由调用方决定是否回退。
     */
    suspend fun refreshFromCloud(): Map<String, DayMenu> {
        val cloud = MenuCloudClient.fetch()
        val merged = LinkedHashMap<String, DayMenu>()
        cloud.current.forEach { (k, v) -> merged[k] = v }
        cloud.next.forEach { (k, v) -> merged[k] = v }
        val json = MenuData.toJson(merged)
        prefs.edit()
            .putString(KEY_CLOUD_MENU, json)
            .putString(KEY_CLOUD_CURRENT_WEEK, cloud.currentWeek)
            .putString(KEY_CLOUD_PUBLISHED_AT, cloud.publishedAt)
            .apply()
        return merged
    }

    /** 云端权威"本周"锚点（周一 yyyy-MM-dd）。员工网页端展示的正是这一周；
        App 渲染必须以它为准，而非手机自然周，否则跨周/管理端发布非自然周时两端不一致。 */
    fun cloudCurrentWeek(): String? = prefs.getString(KEY_CLOUD_CURRENT_WEEK, null)

    /** 云端数据版本（publishedAt），用于判断缓存是否最新 */
    fun cloudPublishedAt(): String? = prefs.getString(KEY_CLOUD_PUBLISHED_AT, null)

    /** 是否有云端缓存（用于判断是否曾成功拉取过云端菜单） */
    fun hasCloudCache(): Boolean = !prefs.getString(KEY_CLOUD_MENU, null).isNullOrBlank()

    /** 查询某天菜单 */
    fun menuFor(date: LocalDate): DayMenu? {
        return loadMenu()[date.format(DATE_FMT)]
    }

    /** 写入运行时菜单覆盖（JSON 全文） */
    fun saveMenuOverride(jsonText: String) {
        prefs.edit().putString(KEY_MENU_OVERRIDE, jsonText).apply()
    }

    /** 清除运行时菜单覆盖，回退到内置数据 */
    fun clearMenuOverride() {
        prefs.edit().remove(KEY_MENU_OVERRIDE).apply()
    }

    // ---- 节假日配置 ----

    private fun builtinHolidayConfig(): HolidayConfig {
        return loadAsset("holidays.json")?.let { HolidayConfig.parse(it) }
            ?: HolidayConfig()
    }

    /** 合并内置 + 用户自定义的节假日/补班日期 */
    fun holidayConfig(): HolidayConfig {
        val builtin = builtinHolidayConfig()
        val extraHolidays = readStringSet(KEY_EXTRA_HOLIDAYS)
        val extraWorkdays = readStringSet(KEY_EXTRA_WORKDAYS)
        return HolidayConfig(
            holidays = builtin.holidays + extraHolidays,
            makeupWorkdays = builtin.makeupWorkdays + extraWorkdays
        )
    }

    fun addHoliday(date: String) {
        val set = readStringSet(KEY_EXTRA_HOLIDAYS).toMutableSet()
        set.add(date)
        prefs.edit().putStringSet(KEY_EXTRA_HOLIDAYS, set).apply()
    }

    fun removeHoliday(date: String) {
        val set = readStringSet(KEY_EXTRA_HOLIDAYS).toMutableSet()
        set.remove(date)
        prefs.edit().putStringSet(KEY_EXTRA_HOLIDAYS, set).apply()
    }

    /** 整体覆盖用户自定义节假日集合（文本框编辑保存用） */
    fun setUserHolidays(dates: Set<String>) {
        prefs.edit().putStringSet(KEY_EXTRA_HOLIDAYS, dates).apply()
    }

    /** 仅用户自定义的节假日集合（不含内置） */
    fun userHolidays(): Set<String> = readStringSet(KEY_EXTRA_HOLIDAYS)

    fun addWorkday(date: String) {
        val set = readStringSet(KEY_EXTRA_WORKDAYS).toMutableSet()
        set.add(date)
        prefs.edit().putStringSet(KEY_EXTRA_WORKDAYS, set).apply()
    }

    fun removeWorkday(date: String) {
        val set = readStringSet(KEY_EXTRA_WORKDAYS).toMutableSet()
        set.remove(date)
        prefs.edit().putStringSet(KEY_EXTRA_WORKDAYS, set).apply()
    }

    // ---- 工作日判断（核心：周一~周五，排除节假日，纳入调休补班） ----

    fun isNotifyWorkday(date: LocalDate): Boolean {
        val cfg = holidayConfig()
        val d = date.format(DATE_FMT)
        // 调休补班日：优先视为需要推送
        if (d in cfg.makeupWorkdays) return true
        // 节假日：不推送
        if (d in cfg.holidays) return false
        // 常规：周一~周五推送
        val dow = date.dayOfWeek
        return dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY
    }

    // ---- 通知开关与时间 ----

    fun isNotifyEnabled(): Boolean = prefs.getBoolean(KEY_NOTIFY_ENABLED, true)
    fun setNotifyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFY_ENABLED, enabled).apply()
    }

    fun notifyHour(): Int = prefs.getInt(KEY_NOTIFY_HOUR, DEFAULT_HOUR)
    fun notifyMinute(): Int = prefs.getInt(KEY_NOTIFY_MINUTE, DEFAULT_MINUTE)
    fun setNotifyTime(hour: Int, minute: Int) {
        prefs.edit().putInt(KEY_NOTIFY_HOUR, hour).putInt(KEY_NOTIFY_MINUTE, minute).apply()
    }

    // ---- 当天已发送去重标记 ----

    fun hasSentToday(date: LocalDate): Boolean {
        return prefs.getString(KEY_LAST_SENT_DATE, null) == date.format(DATE_FMT)
    }

    fun markSent(date: LocalDate) {
        prefs.edit().putString(KEY_LAST_SENT_DATE, date.format(DATE_FMT)).apply()
    }

    // ---- 工具 ----

    private fun readStringSet(key: String): Set<String> =
        prefs.getStringSet(key, emptySet()) ?: emptySet()

    private fun loadAsset(name: String): String? {
        return try {
            val stream = context.assets.open(name)
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } catch (e: Exception) {
            null
        }
    }
}
