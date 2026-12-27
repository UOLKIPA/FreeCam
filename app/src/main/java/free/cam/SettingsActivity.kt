package free.cam
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.*
import androidx.preference.PreferenceManager

class SettingsActivity : AppCompatActivity() {
  private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(this) }
  private val rows = mutableMapOf<String, Pair<View, Spinner>>()
  private lateinit var list: LinearLayout
  private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) saveFolder(this, it) }
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
  private fun label(t: String) = TextView(this).apply { text = t; textSize = 16f; gravity = Gravity.CENTER_VERTICAL; minHeight = dp(52) }

  private fun choice(key: String, title: String, def: String, options: String) {
    val items = options.split("|").map { it.split(":") }
    val spinner = Spinner(this, Spinner.MODE_DROPDOWN)
    spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items.map { it[0] })
      .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
    spinner.setSelection(items.indexOfFirst { it[1] == prefs.getString(key, def) }.coerceAtLeast(0))
    spinner.post { spinner.dropDownWidth = spinner.width; spinner.dropDownVerticalOffset = spinner.height }
    spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
      override fun onItemSelected(p: AdapterView<*>?, v: View?, i: Int, id: Long) {
        prefs.edit().putString(key, items[i][1]).apply()
        if (key == "theme") AppCompatDelegate.setDefaultNightMode(items[i][1].toInt())
        if (key == "full") except?.visibility = if (i == 0) View.VISIBLE else View.GONE
        if (key == "mode") enable()
      }
      override fun onNothingSelected(p: AdapterView<*>?) {}
    }
    val row = LinearLayout(this).apply {
      gravity = Gravity.CENTER_VERTICAL
      addView(label(title), LinearLayout.LayoutParams(0, -2, 1f))
      addView(spinner, LinearLayout.LayoutParams(dp(180), dp(48)))
    }
    rows[key] = row to spinner
    list.addView(row)
  }
  private fun enable() {
    val motion = prefs.getString("mode", "motion") == "motion"
    for (k in listOf("sens", "post")) rows[k]?.let { it.first.alpha = if (motion) 1f else 0.35f; it.second.isEnabled = motion }
    zone?.let { (it.parent as View).alpha = if (motion) 1f else 0.35f; it.isEnabled = motion }
  }
  private fun action(title: String, run: () -> Unit) = list.addView(label(title).apply { setOnClickListener { run() } })

  private var zone: View? = null
  private var except: TextView? = null
  private fun zoneRow() {
    // a real spinner, so it looks exactly like its neighbours; a tap opens the grid dialog instead of a list
    val pickZone = object : Spinner(this@SettingsActivity, Spinner.MODE_DROPDOWN) {
      override fun performClick(): Boolean { zoneDialog(); return true }
    }
    pickZone.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, listOf("Выбрать"))
    zone = pickZone
    val row = LinearLayout(this).apply {
      gravity = Gravity.CENTER_VERTICAL
      addView(label("Зона движения"), LinearLayout.LayoutParams(0, -2, 1f))
      addView(pickZone, LinearLayout.LayoutParams(dp(180), dp(48)))
    }
    list.addView(row)
  }
  private fun zoneDialog() {
      val names = arrayOf("Верх слева", "Верх по центру", "Верх справа", "Середина слева", "Центр", "Середина справа", "Низ слева", "Низ по центру", "Низ справа")
      val saved = prefs.getString("zone", "111111111")!!
      val on = BooleanArray(9) { saved[it] == '1' }
      AlertDialog.Builder(this@SettingsActivity).setTitle("Где следить за движением")
        .setMultiChoiceItems(names, on) { _, i, v -> on[i] = v }
        .setPositiveButton("Готово") { _, _ -> if (on.any { it })
          prefs.edit().putString("zone", on.joinToString("") { if (it) "1" else "0" }).apply() }
        .setNegativeButton("Отмена", null).show()
  }

  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    applyOrientation()
    themedBars()
    list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(16), dp(16)) }
    setContentView(ScrollView(this).apply { addView(list) })
    choice("quality", "Качество видео", "720", "480p:480|720p:720|1080p:1080|4K:2160")
    choice("fps", "Кадров в секунду", "30", "30:30|60:60")
    choice("sound", "Звук", "1", "Включён:1|Выключен:0")
    choice("delay", "Задержка старта", "0", "Нет:0|10 с:10|30 с:30")
    choice("split", "Длина ролика", "10", "5 мин:5|10 мин:10|15 мин:15")
    choice("mode", "Режим записи", "motion", "По движению:motion|Постоянно:always")
    choice("sens", "Чувствительность", "0.03", "Низкая:0.08|Средняя:0.03|Высокая:0.01")
    choice("post", "После движения", "10", "10 с:10|30 с:30")
    zoneRow()
    choice("limit", "Лимит памяти", "5", "Без ограничений:0|1 ГБ:1|5 ГБ:5|10 ГБ:10|20 ГБ:20|50 ГБ:50")
    choice("full", "Лимит заполнен", "delete", "Удалять старые:delete|Остановить:stop")
    except = TextView(this).apply { text = "кроме избранного"; textSize = 12f; alpha = 0.55f; gravity = Gravity.END
      setPadding(0, 0, dp(12), dp(4)) }
    list.addView(except)
    choice("stamp", "Дата и время на видео", "1", "Выключено:0|Включено:1")
    choice("theme", "Тема", "-1", "Системная:-1|Светлая:1|Тёмная:2")
    enable()
    action("Выбрать другую папку") { pick.launch(null) }
    action("Папка по умолчанию (Movies/FreeCam)") { prefs.edit().remove("folder").apply()
      Toast.makeText(this, "Movies/FreeCam", Toast.LENGTH_SHORT).show() }
    action("Батарея и инструкция") {
      AlertDialog.Builder(this).setTitle("Убрать экономию батареи")
        .setMessage(when (android.os.Build.MANUFACTURER.lowercase()) {
          "xiaomi", "redmi", "poco" -> "1. Нажмите «Открыть настройки».\n2. Контроль активности (Экономия заряда) → Нет ограничений.\n3. Включите «Автозапуск»."
          "samsung" -> "Открыть настройки → Батарея → Без ограничений."
          "huawei", "honor" -> "Батарея → Запуск приложений → FreeCam → вручную, включить всё."
          else -> "Открыть настройки → Батарея → Без ограничений." })
        .setPositiveButton("Открыть настройки") { _, _ ->
          startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:free.cam"))) }.show()
    }
  }
}
fun saveFolder(c: android.content.Context, u: Uri) {
  c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
  PreferenceManager.getDefaultSharedPreferences(c).edit().putString("folder", u.toString()).apply()
}
