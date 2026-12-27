package free.cam
import android.Manifest.permission.*
import android.content.*
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.view.Surface
import android.view.View
import kotlin.concurrent.thread
import android.os.*
import android.view.Gravity
import android.widget.*
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.view.WindowCompat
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
  private val read = if (Build.VERSION.SDK_INT >= 33) READ_MEDIA_VIDEO else READ_EXTERNAL_STORAGE
  private var asked = false
  private fun thumb() { thread {
    val t = try { clips().maxByOrNull { it.time }?.let { thumbnail(it.uri, 200) } } catch (e: Exception) { null }
    runOnUiThread { gallery.setImageBitmap(t) } } }
  private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    if (granted(CAMERA)) { svc?.configure(); thumb(); if (it.isNotEmpty()) status.text = "Нажмите кнопку для запуска" }
    else status.text = "Нужен доступ к камере" }
  private lateinit var gear: TextView
  private lateinit var gallery: ImageView
  private val displays = object : DisplayManager.DisplayListener {
    override fun onDisplayAdded(id: Int) {}
    override fun onDisplayRemoved(id: Int) {}
    override fun onDisplayChanged(id: Int) { button.post { place(); svc?.rotate(display?.rotation ?: Surface.ROTATION_0) } }
  }
  /** The record button stays at the phone's physical bottom edge. */
  private fun place() {
    val r = display?.rotation ?: Surface.ROTATION_0
    val side = r == Surface.ROTATION_90 || r == Surface.ROTATION_270
    val edge = when (r) { Surface.ROTATION_90 -> Gravity.RIGHT; Surface.ROTATION_270 -> Gravity.LEFT
      Surface.ROTATION_180 -> Gravity.TOP; else -> Gravity.BOTTOM }
    fun put(v: View, size: Int, along: Int, shift: Int) {
      val m = dp(40 + (84 - size) / 2)
      v.layoutParams = FrameLayout.LayoutParams(dp(size), dp(size), edge or along).apply { setMargins(m, m, m, m) }
      v.translationY = dp(shift).toFloat()
    }
    val mid = if (side) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
    put(button, 84, mid, 0)
    put(gear, 56, if (side) mid else Gravity.RIGHT, if (side) -110 else 0)
    put(gallery, 56, if (side) mid else Gravity.LEFT, if (side) 110 else 0)
  }
  private val conn = object : ServiceConnection {
    override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
      val s = (b as CamService.B).service; svc = s
      s.listener = { on, text -> paint(on); status.text = text }
      s.attach(view.surfaceProvider); paint(s.armed)
      s.rotate(display?.rotation ?: Surface.ROTATION_0)
      if (granted(CAMERA)) s.configure()
      if (!asked && (!granted(CAMERA) || !granted(read))) { asked = true
        perms.launch(arrayOf(CAMERA, RECORD_AUDIO, POST_NOTIFICATIONS, read)) }
    }
    override fun onServiceDisconnected(n: ComponentName?) { svc = null }
  }
  private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

  override fun onCreate(b: Bundle?) {
    AppCompatDelegate.setDefaultNightMode(prefs.getString("theme", "-1")!!.toInt())
    super.onCreate(b)
    view = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.statusBarColor = Color.TRANSPARENT
    window.navigationBarColor = Color.TRANSPARENT
    window.isNavigationBarContrastEnforced = false
    window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    WindowCompat.getInsetsController(window, window.decorView).apply {
      isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
    button = Button(this).apply { contentDescription = "Включить или выключить"; setOnClickListener { toggle() } }
    status = TextView(this).apply { setTextColor(Color.WHITE); setShadowLayer(6f, 0f, 0f, Color.BLACK); gravity = Gravity.CENTER }
    fun square() = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0x99000000.toInt()); setStroke(dp(1), Color.WHITE) }
    gear = TextView(this).apply { text = "⚙"; textSize = 28f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
      contentDescription = "Настройки"; background = square()
      setOnClickListener {
        if (svc?.armed == true) Toast.makeText(this@MainActivity, "Сначала остановите запись", Toast.LENGTH_SHORT).show()
        else startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) } }
    gallery = ImageView(this).apply { contentDescription = "Ролики"; background = square(); clipToOutline = true
      scaleType = ImageView.ScaleType.CENTER_CROP
      setOnClickListener { startActivity(Intent(this@MainActivity, GalleryActivity::class.java)) } }
    button.filterTouchesWhenObscured = true
    val controls = FrameLayout(this).apply {
      addView(status, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(16) })
      addView(gear); addView(gallery); addView(button)
      setOnApplyWindowInsetsListener { v, i ->
        val e = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        v.setPadding(e.left, e.top, e.right, e.bottom); i }
      addOnLayoutChangeListener { v, l, t, r, btm, ol, ot, orr, ob ->
        if (r - l != orr - ol || btm - t != ob - ot) v.post { place() } }
    }
    setContentView(FrameLayout(this).apply { addView(view); addView(controls) })
    place()
    paint(false)
  }
  private fun paint(on: Boolean) { button.background = GradientDrawable().apply {
    shape = GradientDrawable.OVAL; setColor(Color.WHITE); if (on) setStroke(dp(6), Color.RED) }
    if (::gear.isInitialized) gear.alpha = if (on) 0.35f else 1f
    val s = svc
    if (on && s != null) requestedOrientation = when (s.rot) {
      Surface.ROTATION_90 -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
      Surface.ROTATION_270 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
      Surface.ROTATION_180 -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
      else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    else if (s != null) applyOrientation()
  }
  private fun toggle() {
    val s = svc ?: return
    when {
      s.armed -> s.disarm("Остановлено")
      !granted(CAMERA) -> perms.launch(arrayOf(CAMERA, RECORD_AUDIO))
      else -> warn()
    }
  }
  private fun warn() {
    val go = { svc?.rotate(display?.rotation ?: Surface.ROTATION_0); requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED; startForegroundService(Intent(this, CamService::class.java).setAction("START")); Unit }
    if (prefs.getBoolean("nowarn", false)) return go()
    val box = CheckBox(this).apply { text = "Больше не показывать" }
    AlertDialog.Builder(this).setTitle("Чтобы запись не прерывалась")
      .setMessage("Подключите зарядку, не закрывайте уведомление и отключите экономию батареи (⚙ → Батарея). Зелёный индикатор камеры — это нормально.")
      .setView(box).setPositiveButton("Начать") { _, _ -> prefs.edit().putBoolean("nowarn", box.isChecked).apply(); go() }
      .setNegativeButton("Отмена", null).show()
  }
  override fun onConfigurationChanged(c: android.content.res.Configuration) {
    super.onConfigurationChanged(c); button.post { place() } }
  override fun onStart() {
    super.onStart()
    applyOrientation()
    val on = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
    if (prefs.getString("awake", "0") == "1") window.addFlags(on) else window.clearFlags(on)
    getSystemService(DisplayManager::class.java).registerDisplayListener(displays, null)
    place()
    thumb()
    bindService(Intent(this, CamService::class.java), conn, BIND_AUTO_CREATE)
  }
  override fun onStop() { getSystemService(DisplayManager::class.java).unregisterDisplayListener(displays); svc?.attach(null); svc?.listener = null; unbindService(conn); svc = null; super.onStop() }
}
