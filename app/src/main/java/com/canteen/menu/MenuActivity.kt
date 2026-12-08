package com.canteen.menu

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.canteen.menu.databinding.ActivityMenuBinding
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 菜单详情页：由通知点击打开，按指定日期（默认当天）所在周，
 * 展示周一至周日全部菜单，并高亮今天。
 */
class MenuActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DATE = "extra_date"
    }

    private lateinit var binding: ActivityMenuBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMenuBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "本周菜单"

        val dateStr = intent.getStringExtra(EXTRA_DATE)
        val date = if (dateStr.isNullOrBlank()) {
            LocalDate.now()
        } else {
            try {
                LocalDate.parse(dateStr, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            } catch (e: Exception) {
                LocalDate.now()
            }
        }

        render(date)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun render(date: LocalDate) {
        val monday = date.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val sunday = monday.plusDays(6)

        val fmt = DateTimeFormatter.ofPattern("yyyy年MM月dd日")
        binding.tvMenuDate.text = "${monday.format(fmt)} — ${sunday.format(fmt)}"

        // 先按缓存渲染，再异步从云端拉取最新菜单重绘（与网页端一致）
        WeekMenuRenderer.renderWeek(this, binding.weekContainer, date)
        lifecycleScope.launch {
            WeekMenuRenderer.refreshWeekFromCloud(
                this@MenuActivity,
                binding.weekContainer,
                date
            ) { /* 拉取失败保留缓存展示 */ }
        }
    }
}
