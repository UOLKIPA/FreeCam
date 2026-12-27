package free.cam
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.*
import androidx.preference.*

class SettingsActivity : AppCompatActivity() {
  override fun onCreate(b: Bundle?) {
    super.onCreate(b)
    if (b == null) supportFragmentManager.beginTransaction().replace(android.R.id.content, Prefs()).commit()
  }
  class Prefs : PreferenceFragmentCompat() {
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) saveFolder(requireContext(), it) }
    override fun onCreatePreferences(b: Bundle?, root: String?) {
      setPreferencesFromResource(R.xml.prefs, root)
      findPreference<Preference>("folder")!!.setOnPreferenceClickListener { pick.launch(null); true }
      findPreference<Preference>("theme")!!.setOnPreferenceChangeListener { _, v ->
        AppCompatDelegate.setDefaultNightMode((v as String).toInt()); true }
      findPreference<Preference>("battery")!!.setOnPreferenceClickListener {
        AlertDialog.Builder(requireContext()).setTitle("Убрать экономию батареи")
          .setMessage("Samsung: Батарея → Без ограничений\n\nXiaomi: Контроль активности → Нет ограничений, включить Автозапуск\n\nHuawei: Батарея → Запуск приложений → FreeCam → вручную\n\nДругие: Батарея → Без ограничений\n\nНазвания пунктов зависят от прошивки.")
          .setPositiveButton("Открыть настройки") { _, _ ->
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:free.cam"))) }.show()
        true }
    }
  }
}
fun saveFolder(c: android.content.Context, u: Uri) {
  c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
  PreferenceManager.getDefaultSharedPreferences(c).edit().putString("folder", u.toString()).apply()
}
