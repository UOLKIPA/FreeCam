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
  private lateinit var button: Tile
  private lateinit var status: TextView
  private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(this) }
  private val read = if (Build.VERSION.SDK_INT >= 33) READ_MEDIA_VIDEO else READ_EXTERNAL_STORAGE
  private var asked = false
  private fun thumb() { thread {
    val t = try { clips().maxByOrNull { it.time }?.let { thumbnail(it.uri, 200) } } catch (e: Exception) { null }
    val used = try { clips().sumOf { it.size } } catch (e: Exception) { 0L }
    val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
    runOnUiThread { gallery.setImageBitmap(t)
      memory.text = "Занято %.1f ГБ\nСвободно %.1f ГБ".format(used / 1e9, free / 1e9) } } }
  private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
    if (granted(CAMERA)) { svc?.configure(); thumb()
    if (granted(CAMERA) && !prefs.getBoolean("batteryAsked", false)) {
      prefs.edit().putBoolean("batteryAsked", true).apply(); batteryDialog() }
    if (it.isNotEmpty()) status.text = "Нажмите кнопку для запуска" }
    else status.text = "Нужен доступ к камере" }
  private lateinit var gear: Tile
  private lateinit var sun: Tile
  private lateinit var lamp: Tile
  private lateinit var info: TextView
  private lateinit var note: TextView
  private lateinit var memory: TextView
  private val tick = object : Runnable { override fun run() { thumb(); memory.postDelayed(this, 10_000) } }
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
    fun put(v: View, size: Int, along: Int, x: Int, y: Int) {
      val m = dp(40 + (84 - size) / 2)
      v.layoutParams = FrameLayout.LayoutParams(dp(size), dp(size), edge or along).apply { setMargins(m, m, m, m) }
      v.translationX = dp(x).toFloat(); v.translationY = dp(y).toFloat()
    }
    val mid = if (side) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
    val right = if (side) mid else Gravity.RIGHT
    // 56 dp buttons with 16 dp between them: a column in portrait, a row in landscape
    val dir = if (r == Surface.ROTATION_270) 1 else -1
    listOf(gear, sun, lamp).forEachIndexed { i, v ->
      put(v, 56, right, if (side) dir * 72 * i else 0, if (side) -110 else -72 * i) }
    put(button, 84, mid, 0, 0)
    put(gallery, 56, if (side) mid else Gravity.LEFT, 0, if (side) 110 else 0)
    // memory text: level with the lamp, on the gallery's side
    val w = 130
    memory.layoutParams = FrameLayout.LayoutParams(dp(w), dp(56), edge or (if (side) mid else Gravity.LEFT))
      .apply { setMargins(dp(54), dp(54), dp(54), dp(54)) }
    // portrait: starts at the gallery's left edge; landscape: centred under or over the lamp
    memory.gravity = if (side) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.LEFT
    memory.translationX = dp(if (side) dir * (172 - w / 2) else 0).toFloat()
    memory.translationY = dp(if (side) 110 else -144).toFloat()
  }
  private fun flash(t: String) {
    note.text = t; note.animate().cancel(); note.alpha = 1f
    note.animate().alpha(0f).setStartDelay(1800).setDuration(600)
  }
  private fun keepOn() {
    val on = prefs.getString("awake", "0") == "1"
    val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
    if (on) window.addFlags(flag) else window.clearFlags(flag)
    sun.on = on
  }

  private val conn = object : ServiceConnection {
    override fun onServiceConnected(n: ComponentName?, b: IBinder?) {
      val s = (b as CamService.B).service; svc = s
      s.listener = { on, text -> paint(on); status.text = text }
      s.attach(view.surfaceProvider); paint(s.armed); lamp.on = s.torch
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
    fun text() = TextView(this).apply { setTextColor(Color.WHITE); setShadowLayer(6f, 0f, 0f, Color.BLACK); gravity = Gravity.CENTER }
    info = text().apply { textSize = 12f }; status = text(); note = text().apply { alpha = 0f }
    button = Tile(this, "play").apply { contentDescription = "Включить или выключить"; filterTouchesWhenObscured = true
      setOnClickListener { toggle() } }
    gear = Tile(this, "gear").apply { contentDescription = "Настройки"; setOnClickListener {
      if (svc?.armed == true) flash("Сначала остановите запись")
      else startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) } }
    sun = Tile(this, "sun").apply { contentDescription = "Экран всегда включён"; setOnClickListener {
      prefs.edit().putString("awake", if (on) "0" else "1").apply(); keepOn()
      flash(if (on) "Экран всегда включён: вкл" else "Экран всегда включён: выкл") } }
    lamp = Tile(this, "bulb").apply { contentDescription = "Подсветка"; setOnClickListener {
      val s = svc
      if (s != null && s.light(!on)) { on = !on; flash(if (on) "Подсветка: вкл" else "Подсветка: выкл") }
      else flash("Подсветка недоступна") } }
    fun frame() = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setStroke(dp(1), Color.WHITE) }
    gallery = ImageView(this).apply { contentDescription = "Ролики"; background = frame(); foreground = frame(); clipToOutline = true
      scaleType = ImageView.ScaleType.CENTER_CROP
      setOnClickListener { startActivity(Intent(this@MainActivity, GalleryActivity::class.java)) } }
    memory = text().apply { textSize = 12f }
    val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(info); addView(status); addView(note) }
    val controls = FrameLayout(this).apply {
      addView(texts, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(8) })
      addView(memory); addView(gear); addView(sun); addView(lamp); addView(gallery); addView(button)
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
  private fun paint(on: Boolean) {
    button.icon = if (on) "stop" else "play"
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
    keepOn()
    val q = prefs.getString("quality", "720")!!
    info.text = (if (q == "2160") "4K" else "${q}p") + " · " + prefs.getString("fps", "30") + " кадров/с · звук " +
      (if (prefs.getString("sound", "1") == "1") "вкл" else "выкл")
    getSystemService(DisplayManager::class.java).registerDisplayListener(displays, null)
    place()
    memory.post(tick)
    bindService(Intent(this, CamService::class.java), conn, BIND_AUTO_CREATE)
  }
  override fun onStop() { memory.removeCallbacks(tick); getSystemService(DisplayManager::class.java).unregisterDisplayListener(displays); svc?.attach(null); svc?.listener = null; unbindService(conn); svc = null; super.onStop() }
}
