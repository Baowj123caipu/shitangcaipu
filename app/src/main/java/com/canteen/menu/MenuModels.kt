package com.canteen.menu

import org.json.JSONArray
import org.json.JSONObject

/**
 * 菜单数据模型
 *
 * menu.json 结构：
 * {
 *   "version": "...",
 *   "weeks": [ { "monday": "YYYY-MM-DD", "days": [ { "date", "dishes": [], "soup", "staple" } ] } ]
 * }
 */

data class DayMenu(
    val date: String,          // YYYY-MM-DD
    val dishes: List<String>,  // 菜名列表
    val soup: String,          // 汤
    val staple: String         // 主食
) {
    val isEmpty: Boolean get() = dishes.isEmpty() && soup.isBlank() && staple.isBlank()
}

object MenuData {

    /** 从 JSON 字符串解析出「日期 -> 当日菜单」的映射 */
    fun parse(jsonText: String): Map<String, DayMenu> {
        val map = HashMap<String, DayMenu>()
        val root = JSONObject(jsonText)
        val weeks = root.optJSONArray("weeks") ?: return map
        for (i in 0 until weeks.length()) {
            val week = weeks.optJSONObject(i) ?: continue
            val days = week.optJSONArray("days") ?: continue
            for (j in 0 until days.length()) {
                val d = days.optJSONObject(j) ?: continue
                val date = d.optString("date")
                if (date.isBlank()) continue
                val dishesArr = d.optJSONArray("dishes")
                val dishes = ArrayList<String>()
                if (dishesArr != null) {
                    for (k in 0 until dishesArr.length()) {
                        dishes.add(dishesArr.optString(k))
                    }
                }
                map[date] = DayMenu(
                    date = date,
                    dishes = dishes,
                    soup = d.optString("soup", ""),
                    staple = d.optString("staple", "")
                )
            }
        }
        return map
    }

    /** 将「日期 -> 当日菜单」映射序列化为与 menu.json 相同结构的 JSON（用于缓存） */
    fun toJson(map: Map<String, DayMenu>): String {
        val root = JSONObject()
        val weeks = JSONArray()
        // 按日期排序，保证稳定输出
        val sortedDates = map.keys.sorted()
        val weekObj = JSONObject()
        weekObj.put("monday", sortedDates.firstOrNull() ?: "")
        val days = JSONArray()
        for (date in sortedDates) {
            val dm = map[date] ?: continue
            val d = JSONObject()
            d.put("date", date)
            val dishesArr = JSONArray()
            dm.dishes.forEach { dishesArr.put(it) }
            d.put("dishes", dishesArr)
            d.put("soup", dm.soup)
            d.put("staple", dm.staple)
            days.put(d)
        }
        weekObj.put("days", days)
        weeks.put(weekObj)
        root.put("weeks", weeks)
        return root.toString()
    }
}

/** 节假日配置：holidays 为不推送的日期，makeupWorkdays 为调休补班需推送的日期 */
data class HolidayConfig(
    val holidays: Set<String> = emptySet(),
    val makeupWorkdays: Set<String> = emptySet()
) {
    companion object {
        fun parse(jsonText: String): HolidayConfig {
            val root = JSONObject(jsonText)
            fun readSet(key: String): Set<String> {
                val arr: JSONArray = root.optJSONArray(key) ?: return emptySet()
                val set = HashSet<String>()
                for (i in 0 until arr.length()) set.add(arr.optString(i))
                return set
            }
            return HolidayConfig(
                holidays = readSet("holidays"),
                makeupWorkdays = readSet("makeupWorkdays")
            )
        }
    }
}
