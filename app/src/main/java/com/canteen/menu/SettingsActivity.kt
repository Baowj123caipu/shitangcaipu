package com.canteen.menu

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.canteen.menu.databinding.ActivitySettingsBinding

/**
 * 设置页：通知开关、通知时间、节假日例外日期。
 * 修改后即时生效，并重新调度定时任务。
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var repo: MenuRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "设置"

        repo = MenuRepository(this)
        loadSettings()
        setupViews()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun loadSettings() {
        binding.swNotify.isChecked = repo.isNotifyEnabled()
        binding.etHour.setText(repo.notifyHour().toString())
        binding.etMinute.setText(repo.notifyMinute().toString())

        // 展示合并后的全部节假日（内置 + 用户自定义），便于用户整体查看与编辑
        val holidays = repo.holidayConfig().holidays.sorted()
        binding.etHolidays.setText(holidays.joinToString("\n"))
    }

    private fun setupViews() {
        binding.swNotify.setOnCheckedChangeListener { _, checked ->
            repo.setNotifyEnabled(checked)
            if (checked) {
                runCatching { MenuScheduler.rescheduleDailyNotification(this) }
                Toast.makeText(this, "通知已开启", Toast.LENGTH_SHORT).show()
            } else {
                runCatching { MenuScheduler.cancel(this) }
                Toast.makeText(this, "通知已关闭", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnSaveTime.setOnClickListener {
            val hour = binding.etHour.text.toString().toIntOrNull()
            val minute = binding.etMinute.text.toString().toIntOrNull()
            if (hour == null || minute == null || hour !in 0..23 || minute !in 0..59) {
                Toast.makeText(this, "请输入有效时间（时 0-23，分 0-59）", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            repo.setNotifyTime(hour, minute)
            // 按新时间重新调度，确保准确触发（异常兜底，不会崩溃）
            runCatching { MenuScheduler.rescheduleDailyNotification(this) }
            Toast.makeText(this, "通知时间已保存为 %02d:%02d，将按时推送".format(hour, minute), Toast.LENGTH_SHORT).show()
        }

        binding.btnSaveHolidays.setOnClickListener {
            val text = binding.etHolidays.text.toString()
            val dates = text.lines()
                .map { it.trim() }
                .filter { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
                .toSet()

            // 用户在文本框里看到的「完整节假日列表」需要区分哪些是内置、哪些是新增。
            // 策略：把内置节假日从用户集合中分离——文本框里所有日期都视为用户期望的最终节假日，
            // 其中属于内置的由内置配置保留，其余作为用户自定义集合保存。
            val builtin = builtinHolidaySet()
            val userSet = dates.filter { it !in builtin }.toSet()
            repo.setUserHolidays(userSet)
            Toast.makeText(this, "已保存节假日配置（自定义 ${userSet.size} 个）", Toast.LENGTH_SHORT).show()
        }
    }

    /** 读取 assets/holidays.json 中的内置节假日集合（不含用户自定义） */
    private fun builtinHolidaySet(): Set<String> {
        val json = try {
            assets.open("holidays.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            "{}"
        }
        return HolidayConfig.parse(json).holidays
    }
}
