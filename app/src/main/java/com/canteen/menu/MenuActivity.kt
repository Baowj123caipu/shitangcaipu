package com.canteen.menu

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.canteen.menu.databinding.ActivityMenuBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 菜单详情页：由通知点击打开，直达指定日期的菜单。
 * 支持通过 EXTRA_DATE 传入日期（默认当天）。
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
        supportActionBar?.title = "菜单详情"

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
        val fmt = DateTimeFormatter.ofPattern("yyyy年MM月dd日")
        binding.tvMenuDate.text = buildString {
            append(date.format(fmt))
            append(" ")
            append(weekdayCn(date))
        }

        val menu = MenuRepository(this).menuFor(date)
        if (menu == null || menu.isEmpty) {
            binding.tvMenuEmpty.visibility = android.view.View.VISIBLE
            binding.tvMenuDishes.text = ""
            binding.tvMenuSoup.text = ""
            binding.tvMenuStaple.text = ""
        } else {
            binding.tvMenuEmpty.visibility = android.view.View.GONE
            binding.tvMenuDishes.text = menu.dishes.joinToString("\n") { "· $it" }
            binding.tvMenuSoup.text = if (menu.soup.isNotBlank()) "汤：${menu.soup}" else ""
            binding.tvMenuStaple.text = if (menu.staple.isNotBlank()) "主食：${menu.staple}" else ""
        }
    }

    private fun weekdayCn(date: LocalDate): String = when (date.dayOfWeek.value) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        else -> "周日"
    }
}
