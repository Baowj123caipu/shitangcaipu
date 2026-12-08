package com.canteen.menu

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/**
 * 本周菜单渲染器：按某日期所在周，生成周一至周日七天的菜单卡片。
 * 高亮今天（主题色边框 + 淡红背景 + 「今天」标签）。
 */
object WeekMenuRenderer {

    fun weekdayCn(date: LocalDate): String = when (date.dayOfWeek.value) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        else -> "周日"
    }

    /**
     * 计算展示锚点：优先用云端发布的 currentWeek（与员工网页端展示的周完全一致），
     * 云端无数据时才回退到手机今天。这样管理端发布哪一周，员工端（网页/App）就展示哪一周。
     */
    fun resolveAnchor(context: Context, fallback: LocalDate = LocalDate.now()): LocalDate {
        val cw = MenuRepository(context).cloudCurrentWeek()
        if (!cw.isNullOrBlank()) {
            try {
                return LocalDate.parse(cw, MenuRepository.DATE_FMT)
            } catch (e: Exception) { /* 云端锚点异常时回退 */ }
        }
        return fallback
    }

    /** 向容器填充本周（以 anchor 所在周为准）七天的菜单卡片 */
    fun renderWeek(context: Context, container: LinearLayout, anchor: LocalDate) {
        val monday = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val repo = MenuRepository(context)
        val allMenu = repo.loadMenu()
        val today = LocalDate.now()

        container.removeAllViews()
        for (i in 0..6) {
            val d = monday.plusDays(i.toLong())
            val dayMenu = allMenu[d.format(MenuRepository.DATE_FMT)]
            container.addView(buildDayCard(context, d, dayMenu, d == today))
        }
    }

    /** 以云端权威锚点渲染（推荐入口）：保证与管理端/员工网页端展示同一周 */
    fun renderCurrentWeek(context: Context, container: LinearLayout) {
        renderWeek(context, container, resolveAnchor(context))
    }

    /**
     * 异步刷新：从云端拉取最新菜单，成功后重绘本周。
     * 先展示当前缓存（可能为内置/上次云端），云端拉取成功后再更新为最新发布内容。
     * 调用方需在协程作用域内调用，并传入 Main 调度器保证 UI 更新在线程内。
     */
    suspend fun refreshWeekFromCloud(
        context: Context,
        container: LinearLayout,
        anchor: LocalDate,
        onError: (String) -> Unit = {}
    ) {
        val repo = MenuRepository(context)
        try {
            repo.refreshFromCloud()
        } catch (e: Exception) {
            onError(e.message ?: "网络错误")
            return
        }
        // 拉取成功后用云端权威锚点重绘；无云端锚点时回退到调用方给的 anchor
        renderWeek(context, container, resolveAnchor(context, anchor))
    }

    /** 构建单日菜单卡片；isToday 为 true 时高亮 */
    fun buildDayCard(context: Context, date: LocalDate, menu: DayMenu?, isToday: Boolean): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(context, 12)
            }
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            background = ContextCompat.getDrawable(
                context,
                if (isToday) R.drawable.day_card_bg_today else R.drawable.day_card_bg
            )
        }

        // 头部：星期 + 日期 + 「今天」标签
        val head = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val titleColor = if (isToday) R.color.primary else R.color.text_primary
        val dayName = TextView(context).apply {
            text = weekdayCn(date)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, titleColor))
        }
        val dateText = TextView(context).apply {
            text = "  ${date.format(DateTimeFormatter.ofPattern("MM/dd"))}"
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
        head.addView(dayName)
        head.addView(dateText)

        if (isToday) {
            val todayTag = TextView(context).apply {
                text = "今天"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setBackgroundColor(ContextCompat.getColor(context, R.color.primary))
                setPadding(dp(context, 8), dp(context, 2), dp(context, 8), dp(context, 2))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(context, 10)
                }
            }
            head.addView(todayTag)
        }
        card.addView(head)

        // 内容：菜名列表 / 汤 / 主食；无数据时显示占位
        val isWeekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
        if (menu == null || menu.isEmpty) {
            card.addView(buildText(
                context,
                if (isWeekend) "休息日 · 暂无菜单" else "暂无菜单数据",
                15f,
                R.color.text_secondary,
                topMarginDp = 10
            ))
        } else {
            card.addView(buildText(
                context,
                menu.dishes.joinToString("\n") { "· $it" },
                16f,
                R.color.text_primary,
                topMarginDp = 10,
                lineSpacingExtra = 6
            ))
            if (menu.soup.isNotBlank()) {
                card.addView(buildText(context, "汤：${menu.soup}", 15f, R.color.soup_green, topMarginDp = 8))
            }
            if (menu.staple.isNotBlank()) {
                card.addView(buildText(context, "主食：${menu.staple}", 15f, R.color.text_secondary, topMarginDp = 4))
            }
        }

        return card
    }

    private fun buildText(
        context: Context,
        text: String,
        sizeSp: Float,
        colorRes: Int,
        topMarginDp: Int,
        lineSpacingExtra: Int = 0
    ): TextView {
        return TextView(context).apply {
            this.text = text
            textSize = sizeSp
            if (lineSpacingExtra > 0) setLineSpacing(dp(context, lineSpacingExtra).toFloat(), 1f)
            setTextColor(ContextCompat.getColor(context, colorRes))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(context, topMarginDp)
            }
        }
    }

    private fun dp(context: Context, v: Int): Int =
        (v * context.resources.displayMetrics.density).toInt()
}
