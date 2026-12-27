package free.cam
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import androidx.preference.PreferenceManager

class Clip(val uri: Uri, val name: String, val size: Long, val time: Long, val doc: DocumentFile?)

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
    contentResolver.query(base, arrayOf("_id", "_display_name", "_size", "date_added"),
      "_display_name LIKE 'FreeCam_%'", null, null)?.use {
      while (it.moveToNext()) list.add(Clip(ContentUris.withAppendedId(base, it.getLong(0)),
        it.getString(1), it.getLong(2), it.getLong(3) * 1000, null))
    }
  }
  return list.sortedBy { it.time }
}
fun Context.delete(c: Clip): Boolean =
  try { c.doc?.delete() ?: (contentResolver.delete(c.uri, null, null) > 0) } catch (e: Exception) { false }

fun Activity.applyOrientation() {
  requestedOrientation = when (PreferenceManager.getDefaultSharedPreferences(this).getString("orient", "sensor")) {
    "land" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    "port" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR }
}
