package free.cam
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import androidx.core.content.ContextCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.*
import com.google.common.collect.ImmutableList
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Burns date and time into finished clips, one at a time. The screen never shows them. */
class Stamper(private val context: Context, private val onIdle: () -> Unit) {
  private class Job(val uri: Uri, val start: Long, val textSize: Int)
  private val queue = ArrayDeque<Job>()
  private val main = ContextCompat.getMainExecutor(context)
  var busy = false; private set

  fun add(uri: Uri, start: Long, textSize: Int) { queue.add(Job(uri, start, textSize)); next() }

  private fun next() {
    if (busy) return
    val job = queue.removeFirstOrNull() ?: return onIdle()
    busy = true
    val out = File(context.cacheDir, "stamp.mp4").apply { delete() }
    try {
      val format = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US)
      val corner = OverlaySettings.Builder().setOverlayFrameAnchor(-1f, -1f).setBackgroundFrameAnchor(-0.95f, -0.95f).build()
      val text = object : TextOverlay() {
        override fun getText(presentationTimeUs: Long): SpannableString {
          val s = SpannableString(format.format(Date(job.start + presentationTimeUs / 1000)))
          for (span in listOf(AbsoluteSizeSpan(job.textSize), ForegroundColorSpan(Color.WHITE), BackgroundColorSpan(0x66000000)))
            s.setSpan(span, 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
          return s
        }
        override fun getOverlaySettings(presentationTimeUs: Long) = corner
      }
      val overlay = OverlayEffect(ImmutableList.of<TextureOverlay>(text))
      val item = EditedMediaItem.Builder(MediaItem.fromUri(job.uri))
        .setEffects(Effects(listOf(), listOf<Effect>(overlay))).build()
      Transformer.Builder(context).addListener(object : Transformer.Listener {
        override fun onCompleted(composition: Composition, exportResult: ExportResult) = replace(job.uri, out)
        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) = done(out)
      }).build().start(item, out.path)
    } catch (e: Exception) { done(out) }
  }
  private fun replace(uri: Uri, out: File) {
    thread {
      try { context.contentResolver.openOutputStream(uri, "wt")?.use { o -> out.inputStream().use { it.copyTo(o) } } }
      catch (e: Exception) {}
      main.execute { done(out) }
    }
  }
  private fun done(out: File) { out.delete(); busy = false; next() }
}
