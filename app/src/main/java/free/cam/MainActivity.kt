package free.cam
import android.Manifest.permission.*
import android.content.*
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.*
import androidx.camera.view.PreviewView
import androidx.preference.PreferenceManager

class MainActivity : AppCompatActivity() {
  private var svc: CamService? = null
  private lateinit var view: PreviewView
  private lateinit var button: Button
  private lateinit var status: TextView
  private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(this) }
  private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    if (granted(CAMERA)) { svc?.configure(); if (it.isNotEmpty()) status.text = "Нажмите кнопку для запуска" }
    else status.text = "Нужен доступ к камере" }
  private val folder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
    if (it != null) { saveFolder(this, it); warn() } }
  private val conn = object : ServiceConnection {
    override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
      val s = (b as CamService.B).service; svc = s
      s.listener = { on, text -> paint(on); status.text = text }
      s.attach(view.surfaceProvider); paint(s.armed)
      if (granted(CAMERA)) s.configure() else perms.launch(arrayOf(CAMERA, RECORD_AUDIO, POST_NOTIFICATIONS))
    }
    override fun onServiceDisconnected(n: ComponentName?) { svc = null }
  }
  private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

  override fun onCreate(b: Bundle?) {
    AppCompatDelegate.setDefaultNightMode(prefs.getString("theme", "-1")!!.toInt())
    super.onCreate(b)
    view = PreviewView(this)
    button = Button(this).apply { contentDescription = "Включить или выключить"; setOnClickListener { toggle() } }
    status = TextView(this).apply { setTextColor(Color.WHITE); setShadowLayer(6f, 0f, 0f, Color.BLACK); gravity = Gravity.CENTER }
    val gear = Button(this).apply { text = "⚙"; textSize = 24f
      setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) } }
    setContentView(FrameLayout(this).apply {
      addView(view)
      addView(status, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(90) })
      addView(gear, FrameLayout.LayoutParams(dp(64), dp(56), Gravity.TOP or Gravity.END).apply { topMargin = dp(24) })
      addView(button, FrameLayout.LayoutParams(dp(84), dp(84), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(40) })
    })
    paint(false)
  }
  private fun paint(on: Boolean) { button.background = GradientDrawable().apply {
    shape = GradientDrawable.OVAL; setColor(Color.WHITE); if (on) setStroke(dp(6), Color.RED) } }
  private fun toggle() {
    val s = svc ?: return
    when {
      s.armed -> s.disarm("Остановлено")
      !granted(CAMERA) -> perms.launch(arrayOf(CAMERA, RECORD_AUDIO))
      prefs.getString("folder", null) == null -> { Toast.makeText(this, "Выберите папку для видео", Toast.LENGTH_LONG).show(); folder.launch(null) }
      else -> warn()
    }
  }
  private fun warn() {
    val go = { startForegroundService(Intent(this, CamService::class.java).setAction("START")); Unit }
    if (prefs.getBoolean("nowarn", false)) return go()
    val box = CheckBox(this).apply { text = "Больше не показывать" }
    AlertDialog.Builder(this).setTitle("Чтобы запись не прерывалась")
      .setMessage("Подключите зарядку, не закрывайте уведомление и отключите экономию батареи (⚙ → Батарея). Зелёный индикатор камеры — это нормально.")
      .setView(box).setPositiveButton("Начать") { _, _ -> prefs.edit().putBoolean("nowarn", box.isChecked).apply(); go() }
      .setNegativeButton("Отмена", null).show()
  }
  override fun onStart() {
    super.onStart()
    requestedOrientation = when (prefs.getString("orient", "sensor")) {
      "land" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
      "port" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
      else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR }
    bindService(Intent(this, CamService::class.java), conn, BIND_AUTO_CREATE)
  }
  override fun onStop() { svc?.attach(null); svc?.listener = null; unbindService(conn); svc = null; super.onStop() }
}
