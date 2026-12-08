package com.canteen.menu

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 云菜单客户端：从 WorkBuddy 云数据库实时拉取「已发布」的菜单，
 * 与网页端员工查看页（menu_h5.html）读取同一张表 menu_publish 的 doc_key='latest' 记录，
 * 从而保证 App 端与网页端展示的菜单一致。
 *
 * 数据来源与网页端完全一致：
 *  - 表：menu_publish（public-read，匿名可读）
 *  - 记录：doc_key = 'latest' 的 payload
 *  - payload.current = 本周菜单，payload.next = 下周菜单
 */
object MenuCloudClient {

    /** 云服务 endpoint（与 menu_h5.html 一致） */
    private const val ENDPOINT = "https://canteen-menu-91275.app.workbuddy.host"

    /** 发布密钥（publishableKey，公开可读，与网页端一致） */
    private const val PUBLISHABLE_KEY =
        "wbpk_Q4Zt7ZIEntzNO7RMlHL07j_FuFeARS6WB41IM6PPAWP72BrvYXhm7KE"

    /** SDK 使用的访问密钥请求头（见 cloud-service SDK 源码 PUBLISHABLE_KEY_HEADER） */
    private const val HEADER_ACCESS_KEY = "x-wb-webapp-access-key"

    /** 拉取结果：本周 + 下周的日期->菜单映射，以及云端权威锚点 */
    data class CloudMenu(
        val current: Map<String, DayMenu>,
        val next: Map<String, DayMenu>,
        /** 云端发布的当前周（周一 YYYY-MM-DD）。员工网页端展示的正是这一周，
            App 必须以它为锚点，否则当管理端发布的周≠自然周时会出现"网页/App 不一致" */
        val currentWeek: String,
        /** 云端发布时间戳，用于判断数据是否变化（避免无谓重绘） */
        val publishedAt: String
    )

    /**
     * 从云端拉取已发布菜单。失败时抛出异常，由调用方决定是否回退到内置数据。
     * 拉取的是「最新已发布」记录，与网页端员工查看页读到的是同一份数据。
     */
    suspend fun fetch(): CloudMenu = withContext(Dispatchers.IO) {
        val jsonText = fetchText(
            "$ENDPOINT/.cloud/database/rest/menu_publish" +
                "?doc_key=eq.latest&select=payload"
        )
        val root = JSONArray(jsonText)
        if (root.length() == 0) {
            throw IllegalStateException("云端尚未发布菜单")
        }
        val payload = root.getJSONObject(0).optJSONObject("payload")
            ?: throw IllegalStateException("云端菜单数据为空")

        // 本周星期一（云端权威字段，如 "2026-12-07"）；下周星期一本周一 +7 天
        val currentWeekStr = payload.optString("currentWeek", "")
        val currentMonday = if (currentWeekStr.isNotBlank()) {
            try {
                java.time.LocalDate.parse(currentWeekStr, MenuRepository.DATE_FMT)
            } catch (e: Exception) { null }
        } else null

        val current = parseWeek(payload.optJSONObject("current"), currentMonday)
        val nextMonday = currentMonday?.plusDays(7)
        val next = parseWeek(payload.optJSONObject("next"), nextMonday)
        // publishedAt 可能是 payload 内字段（ISO-8601）或为空，均作为数据版本标识
        val publishedAt = payload.optString("publishedAt", "")
        CloudMenu(
            current = current,
            next = next,
            currentWeek = currentWeekStr,
            publishedAt = publishedAt
        )
    }

    /**
     * 解析云端某一天为「完整日期 YYYY-MM-DD」，与网页端展示规则一致。
     *
     * 关键修复：网页端直接用云端 day.d（MM/dd）显示日期，并按 days 数组顺序与 w（星期）对应；
     * 旧版 App 用「数组索引 i → monday+i 天」推算日期，一旦某周 days 顺序/天数与星期不严格对应，
     * 或跨年（12月末→次年1月），日期键就会错位，导致某天（如周三）显示成别的菜。
     *
     * 新规则：
     *  1) 优先用 day.d 的 MM/dd + 该周星期一推算出的年份，生成完整日期；
     *     跨年时若推算日期落在 [monday-3, monday+9] 之外，自动 ±1 年校正。
     *  2) 无 d 字段或解析失败时，退化为 monday + 数组索引 i 天。
     */
    private fun resolveDate(day: JSONObject, index: Int, monday: java.time.LocalDate?): String {
        if (monday == null) return day.optString("d", "")
        val d = day.optString("d", "")
        val parts = d.split("/")
        if (parts.size == 2) {
            val mm = parts[0].toIntOrNull()
            val dd = parts[1].toIntOrNull()
            if (mm != null && dd != null && mm in 1..12 && dd in 1..31) {
                try {
                    var candidate = java.time.LocalDate.of(monday.year, mm, dd)
                    // 跨年校正：candidate 明显早于本周（相差 > 180 天）→ 次年；明显晚于本周 → 上年
                    val diffDays = java.time.temporal.ChronoUnit.DAYS.between(monday, candidate)
                    if (diffDays < -180) candidate = candidate.plusYears(1)
                    else if (diffDays > 180) candidate = candidate.minusYears(1)
                    return candidate.format(MenuRepository.DATE_FMT)
                } catch (e: Exception) { /* 无效日期（如 2/30）走兜底 */ }
            }
        }
        return monday.plusDays(index.toLong()).format(MenuRepository.DATE_FMT)
    }

    /**
     * 解析一周的发布数据为「完整日期 -> DayMenu」。
     * 云端结构：days[].{ w, d, main:{name,kcal}, sides:[{name,kcal}], soup:{name,kcal}|"", staple, pending }
     * 其中 day.d 形如 "12/07"（MM/dd）。完整日期由 resolveDate() 依据 day.d 与该周星期一推算，
     * 与网页端按 day.d 展示的规则一致。
     *
     * 映射规则（与网页端展示一致）：
     *  - dishes = 主菜 + 辅菜（保持「主菜在前、辅菜在后」的顺序）
     *  - soup  = 汤名（空串表示无汤）
     *  - staple = 主食名（空串表示无主食）
     *  - pending（未填菜）→ 记为空的 DayMenu，展示时按「待定/暂无」处理
     */
    private fun parseWeek(week: JSONObject?, monday: java.time.LocalDate?): Map<String, DayMenu> {
        if (week == null) return emptyMap()
        val map = HashMap<String, DayMenu>()
        val days = week.optJSONArray("days") ?: return emptyMap()
        for (i in 0 until days.length()) {
            val day = days.optJSONObject(i) ?: continue
            // 用 day.d 精确对齐日期（与网页端一致），而非数组索引
            val fullDate = resolveDate(day, i, monday)
            val pending = day.optBoolean("pending", false)
            if (pending) {
                map[fullDate] = DayMenu(date = fullDate, dishes = emptyList(), soup = "", staple = "")
                continue
            }
            val dishes = ArrayList<String>()
            val main = day.optJSONObject("main")
            if (main != null) {
                val name = main.optString("name", "")
                if (name.isNotBlank()) dishes.add(name)
            }
            val sides = day.optJSONArray("sides")
            if (sides != null) {
                for (j in 0 until sides.length()) {
                    val name = sides.optJSONObject(j)?.optString("name", "")
                    if (!name.isNullOrBlank()) dishes.add(name)
                }
            }
            val soupObj = day.opt("soup")
            val soupName = when (soupObj) {
                is JSONObject -> soupObj.optString("name", "")
                is String -> soupObj
                else -> ""
            }
            val staple = day.optString("staple", "")
            map[fullDate] = DayMenu(
                date = fullDate,
                dishes = dishes,
                soup = soupName,
                staple = staple
            )
        }
        return map
    }

    private fun fetchText(urlStr: String): String {
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "CanteenMenuApp")
        conn.setRequestProperty(HEADER_ACCESS_KEY, PUBLISHABLE_KEY)
        conn.setRequestProperty("Accept", "application/json")
        val code = conn.responseCode
        if (code != 200) {
            throw IllegalStateException("云端返回 HTTP $code")
        }
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
