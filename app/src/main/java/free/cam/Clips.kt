package free.cam
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.media.MediaMetadataRetriever
import android.util.Size
import androidx.appcompat.app.AppCompatActivity
import androidx.core.text.HtmlCompat
import androidx.core.view.WindowCompat
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import androidx.preference.PreferenceManager

class Clip(val uri: Uri, val name: String, val size: Long, val time: Long, val doc: DocumentFile?, val owned: Boolean = true)

fun Context.clips(): List<Clip> {
  val folder = PreferenceManager.getDefaultSharedPreferences(this).getString("folder", null)
  val list = mutableListOf<Clip>()
  if (folder != null) {
    DocumentFile.fromTreeUri(this, Uri.parse(folder))?.listFiles()?.forEach {
      val n = it.name ?: ""
      if (n.startsWith("FreeCam_")) list.add(Clip(it.uri, n, it.length(), it.lastModified(), it))
    }
  } else {
    val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    contentResolver.query(base, arrayOf("_id", "_display_name", "_size", "date_added", "owner_package_name"),
      "_display_name LIKE 'FreeCam_%'", null, null)?.use {
      while (it.moveToNext()) list.add(Clip(ContentUris.withAppendedId(base, it.getLong(0)),
        it.getString(1), it.getLong(2), it.getLong(3) * 1000, null, it.getString(4) == packageName))
    }
  }
  return list.sortedBy { it.time }
}
fun Context.delete(c: Clip): Boolean =
  try { c.doc?.delete() ?: (contentResolver.delete(c.uri, null, null) > 0) } catch (e: Exception) { false }

fun Activity.applyOrientation() {
  requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
}

fun Activity.themedBars() {
  val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
  val color = if (night) 0xFF121212.toInt() else -1
  window.statusBarColor = color
  window.navigationBarColor = color
  window.decorView.setBackgroundColor(color)
  (this as? AppCompatActivity)?.supportActionBar?.setBackgroundDrawable(ColorDrawable(color))
  (this as? AppCompatActivity)?.supportActionBar?.setTitle(HtmlCompat.fromHtml(
    "<font color='${if (night) "#FFFFFF" else "#000000"}'>${title}</font>", HtmlCompat.FROM_HTML_MODE_LEGACY))
  WindowCompat.getInsetsController(window, window.decorView).apply {
    isAppearanceLightStatusBars = !night; isAppearanceLightNavigationBars = !night }
}
fun Context.thumbnail(uri: Uri, size: Int): Bitmap? =
  try { contentResolver.loadThumbnail(uri, Size(size, size), null) } catch (e: Exception) {
    try { val m = MediaMetadataRetriever(); m.setDataSource(this, uri)
      val b = m.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size * 16 / 9, size * 16 / 9)
      m.release(); b } catch (e2: Exception) { null } }
fun Context.favorites(): Set<String> =
  PreferenceManager.getDefaultSharedPreferences(this).getStringSet("fav", emptySet())!!.toSet()
fun Context.toggleFavorite(name: String) {
  val now = favorites()
  PreferenceManager.getDefaultSharedPreferences(this).edit()
    .putStringSet("fav", if (name in now) now - name else now + name).apply()
}

fun Context.newClip(name: String): Uri? {
  val folder = PreferenceManager.getDefaultSharedPreferences(this).getString("folder", null)
  if (folder != null) return DocumentFile.fromTreeUri(this, Uri.parse(folder))?.createFile("video/mp4", name)?.uri
  return contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
    put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.mp4")
    put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
    put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/FreeCam") })
}
fun Activity.batteryDialog() {
  val text = when (android.os.Build.MANUFACTURER.lowercase()) {
    "xiaomi", "redmi", "poco" -> "1. Нажмите «Открыть настройки».\n2. Контроль активности (Экономия заряда) → Нет ограничений.\n3. Включите «Автозапуск»."
    "samsung" -> "Открыть настройки → Батарея → Без ограничений."
    "huawei", "honor" -> "Батарея → Запуск приложений → FreeCam → вручную, включить всё."
    else -> "Открыть настройки → Батарея → Без ограничений." }
  androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Убрать экономию батареи").setMessage(text)
    .setPositiveButton("Открыть настройки") { _, _ -> startActivity(android.content.Intent(
      android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:free.cam"))) }
    .setNegativeButton("Позже", null).show()
}
