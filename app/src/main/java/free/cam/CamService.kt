package free.cam
import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.ContentValues
import android.provider.MediaStore
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.*
import android.util.Range
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import androidx.camera.effects.OverlayEffect
import android.view.Surface
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.LifecycleService
import androidx.preference.PreferenceManager
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

class CamService : LifecycleService() {
  inner class B : Binder() { val service get() = this@CamService }
  var armed = false; private set
  var listener: ((Boolean, String) -> Unit)? = null
  private val prefs by lazy { PreferenceManager.getDefaultSharedPreferences(this) }
  private fun pref(k: String, d: String) = prefs.getString(k, d)!!
  private val main by lazy { ContextCompat.getMainExecutor(this) }
  private val preview = Preview.Builder().build()
  private var video: VideoCapture<Recorder>? = null
  @Volatile private var rec: Recording? = null
  private var camera: Camera? = null
  private var sensor = 90
  var torch = false; private set
  fun light(v: Boolean): Boolean {
    val c = camera ?: return false
    if (!c.cameraInfo.hasFlashUnit()) return false
    torch = v; c.cameraControl.enableTorch(v); return true
  }
  private var last: ByteArray? = null
  private var analyzer: ImageAnalysis? = null
  private var lastFrame = 0L
  private var lastMotion = 0L
  private var readyAt = 0L
  private var used = 0L
  private var wake: PowerManager.WakeLock? = null
  /** Screen rotation used for preview, video, date and zone; frozen while armed. */
  var rot = Surface.ROTATION_0; private set
  fun rotate(r: Int) { if (!armed && r != rot) { rot = r; configure() } }

  override fun onBind(intent: Intent): IBinder { super.onBind(intent); return B() }
  fun attach(p: Preview.SurfaceProvider?) = preview.setSurfaceProvider(p)

  fun configure() {
    if (rec != null) return
    val f = ProcessCameraProvider.getInstance(this)
    f.addListener({
      if (rec != null) return@addListener
      val q = when (pref("quality", "720")) { "480" -> Quality.SD; "720" -> Quality.HD; "2160" -> Quality.UHD; else -> Quality.FHD }
      val fps = pref("fps", "30").toInt()
      val v = VideoCapture.Builder(Recorder.Builder()
        .setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(q))).build())
        .setTargetFrameRate(Range(fps, fps)).build()
      val analysis = ImageAnalysis.Builder().build()
      analyzer = analysis
      analysis.setAnalyzer(main) { frame(it) }
      try {
        f.get().unbindAll()
        preview.targetRotation = rot; v.targetRotation = rot; analysis.targetRotation = rot
        effect?.close()
        effect = if (pref("stamp", "1") == "1") stamp() else null
        val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(v).addUseCase(analysis)
        effect?.let { group.addEffect(it) }
        val c = f.get().bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, group.build())
        camera = c; sensor = c.cameraInfo.sensorRotationDegrees
        if (torch) c.cameraControl.enableTorch(true)
        last = null
        readyAt = maxOf(readyAt, SystemClock.elapsedRealtime() + 2000)
        video = v
      } catch (e: Exception) { say("Камера не поддерживает это качество") }
    }, main)
  }

  private fun frame(img: ImageProxy) {
    val now = SystemClock.elapsedRealtime()
    if (!armed || now - lastFrame < 250) { img.close(); return }
    lastFrame = now
    val p = img.planes[0]
    val w = img.width / 12
    val cur = ByteArray(w * (img.height / 12)) { p.buffer.get((it / w) * 12 * p.rowStride + (it % w) * 12 * p.pixelStride) }
    val turned = img.imageInfo.rotationDegrees
    img.close()
    // zone: 3x3 cells of the picture as the person sees it
    val zone = pref("zone", "111111111")
    val rows = cur.size / w
    val active = BooleanArray(cur.size) {
      val u = (it % w + 0.5f) / w; val t = (it / w + 0.5f) / rows
      val (x, y) = when (turned) { 90 -> 1 - t to u; 270 -> t to 1 - u; 180 -> 1 - u to 1 - t; else -> u to t }
      zone[(y * 3).toInt() * 3 + (x * 3).toInt()] == '1'
    }
    val old = last; last = cur
    if (now < readyAt || old == null || old.size != cur.size) return
    val changed = cur.indices.count { active[it] && abs((cur[it].toInt() and 255) - (old[it].toInt() and 255)) > 25 }
    if (always) { if (rec == null) record() }
    else if (changed > active.count { it } * pref("sens", "0.03").toFloat()) { lastMotion = now; if (rec == null) record() }
    else if (rec != null && now - lastMotion > pref("post", "10").toInt() * 1000L) rec?.stop()
    val battery = getSystemService(BatteryManager::class.java)
    if (battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) < 15 && !battery.isCharging) disarm("Низкий заряд")
  }

  private val always get() = pref("mode", "motion") == "always"
  private var limit = 0L
  private var effect: OverlayEffect? = null
  private val painter by lazy { HandlerThread("stamp").apply { start() } }

  private fun stamp() = OverlayEffect(CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE, 0, Handler(painter.looper)) {
    main.execute { say("Не удалось добавить дату на видео") } }.apply {
    val time = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(6f, 0f, 0f, Color.BLACK) }
    setOnDrawListener { f ->
      val c = f.overlayCanvas
      c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
      // the date belongs to the video only, so nothing is drawn while nothing is recorded
      if (rec != null) {
        val r = f.cropRect
        // computed from the locked rotation: the shared stream does not report it reliably
        val deg = (sensor - rot * 90 + 360) % 360
        val fullW = (if (deg % 180 == 0) r.width() else r.height()).toFloat()
        val fullH = (if (deg % 180 == 0) r.height() else r.width()).toFloat()
        val aspect = if (rot % 2 == 0) 9f / 16 else 16f / 9
        val w = minOf(fullW, fullH * aspect)
        val h = minOf(fullH, fullW / aspect)
        paint.textSize = minOf(w, h) / 30f
        c.save()
        c.translate(r.exactCenterX(), r.exactCenterY())
        c.rotate(-deg.toFloat())
        c.drawText(time.format(Date()), -w / 2 + paint.textSize, h / 2 - paint.textSize, paint)
        c.restore()
      }
      true
    }
  }

  /** Frees space down to target; false if nothing could be deleted. */
  private fun trim(target: Long, keep: String?): Boolean {
    var deleted = false
    val keepers = favorites()
    for (c in clips()) {
      if (c.name in keepers) continue
      if (used <= target) break
      if (keep != null && c.name.startsWith(keep)) continue
      if (delete(c)) { used -= c.size; deleted = true }
    }
    return deleted
  }

  @SuppressLint("MissingPermission")
  private fun record() {
    val v = video ?: return
    try {
      used = clips().sumOf { it.size }
      val deleting = pref("full", "delete") == "delete"
      val chosen = pref("limit", "5").toLong() * 1_000_000_000L
      // always leave 2 GB free for the phone itself
      val room = used + StatFs(Environment.getExternalStorageDirectory().path).availableBytes - 2_000_000_000L
      limit = if (chosen == 0L) room else minOf(chosen, room)
      if (limit <= 0) return disarm("Мало свободной памяти")
      if (deleting) trim(limit - 300_000_000L, null)
      if (used >= limit) return disarm("Память заполнена")
      val name = "FreeCam_" + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
      val folder = prefs.getString("folder", null)
      var pfd: ParcelFileDescriptor? = null
      var pending = if (folder == null) v.output.prepareRecording(this, MediaStoreOutputOptions
        .Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        .setContentValues(ContentValues().apply {
          put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.mp4")
          put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
          put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/FreeCam") }).build())
      else {
        val doc = DocumentFile.fromTreeUri(this, Uri.parse(folder))!!.createFile("video/mp4", name)!!
        pfd = contentResolver.openFileDescriptor(doc.uri, "rw")!!
        v.output.prepareRecording(this, FileDescriptorOutputOptions.Builder(pfd!!).build())
      }
      if (pref("sound", "1") == "1" && mic()) pending = pending.withAudioEnabled()
      rec = pending.start(main) { e ->
        if (e is VideoRecordEvent.Status) {
          val s = e.recordingStats
          say("● " + s.recordedDurationNanos / 1_000_000_000 + " с")
          if (s.recordedDurationNanos > 600_000_000_000L) rec?.stop()
          if (used + s.numBytesRecorded > limit) {
            if (!deleting) disarm("Память заполнена")
            else trim(limit - s.numBytesRecorded - 200_000_000L, name)
          }
        } else if (e is VideoRecordEvent.Finalize) {
          pfd?.close(); rec = null
          if (!armed) configure()
          if (e.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE) {
            if (!deleting || !trim(used - 500_000_000L, name)) disarm("Память телефона заполнена")
          } else if (armed) say(if (always) "" else "Жду движения")
        }
      }
    } catch (e: Exception) { disarm("Ошибка записи: проверьте папку") }
  }

  private fun mic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
  private fun say(t: String) { listener?.invoke(armed, t) }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    super.onStartCommand(intent, flags, startId)
    if (intent?.action == "STOP") disarm("Остановлено")
    if (intent?.action == "START" && !armed) {
      getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel("cam", "Работа камеры", NotificationManager.IMPORTANCE_LOW))
      val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
      val stop = PendingIntent.getService(this, 1, Intent(this, CamService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
      val n = Notification.Builder(this, "cam").setSmallIcon(R.drawable.fg).setContentTitle("FreeCam работает")
        .setContentIntent(open).setOngoing(true).setVisibility(Notification.VISIBILITY_PUBLIC)
        .addAction(Notification.Action.Builder(null, "Остановить", stop).build()).build()
      var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
      if (mic()) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
      startForeground(1, n, type)
      wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "freecam:rec").apply { acquire() }
      last = null; armed = true
      readyAt = SystemClock.elapsedRealtime() + maxOf(pref("delay", "0").toInt() * 1000L, 1500L)
      configure() // rebind so that video and date get the locked rotation
      say(if (always) "Запись начнётся после задержки" else "Жду движения (после задержки старта)")
    }
    return START_NOT_STICKY
  }

  fun disarm(why: String) {
    armed = false; rec?.stop()
    wake?.let { if (it.isHeld) it.release() }
    say(why)
    stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
  }
  override fun onDestroy() { rec?.stop(); effect?.close(); super.onDestroy() }
}
