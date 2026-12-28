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
/** A piece of a source video: taken from [fromMs], which was recorded at clock time [wall]. */
class Part(val uri: Uri, val fromMs: Long, val wall: Long)
class Job(val parts: List<Part>, val textSize: Int, val temps: List<File>, val dest: () -> Uri?)

class Stamper(private val context: Context, private val onIdle: () -> Unit) {
  private val queue = ArrayDeque<Job>()
  private val main = ContextCompat.getMainExecutor(context)
  var busy = false; private set

  fun add(job: Job) { queue.add(job); next() }

  private fun next() {
    if (busy) return
    val job = queue.removeFirstOrNull() ?: return onIdle()
    busy = true
    val out = File(context.cacheDir, "stamp.mp4").apply { delete() }
    // if processing fails, a buffered event is still saved as recorded
    fun fallback() { if (job.temps.isEmpty()) done(job, out) else replace(job, job.temps.last(), out) }
    if (job.textSize == 0 && job.parts.size == 1 && job.parts[0].fromMs == 0L) return fallback()
    try {
      val items = job.parts.map { part ->
        val media = MediaItem.Builder().setUri(part.uri).setClippingConfiguration(
          MediaItem.ClippingConfiguration.Builder().setStartPositionMs(part.fromMs).build()).build()
        val effects = if (job.textSize == 0) listOf<Effect>() else listOf<Effect>(dateOverlay(part.wall, job.textSize))
        EditedMediaItem.Builder(media).setEffects(Effects(listOf(), effects)).build()
      }
      Transformer.Builder(context).addListener(object : Transformer.Listener {
        override fun onCompleted(composition: Composition, exportResult: ExportResult) = replace(job, out, out)
        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) = fallback()
      }).build().start(Composition.Builder(EditedMediaItemSequence(items)).build(), out.path)
    } catch (e: Exception) { fallback() }
  }
  private fun dateOverlay(wall: Long, textSize: Int): OverlayEffect {
    val format = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US)
    val corner = OverlaySettings.Builder().setOverlayFrameAnchor(-1f, -1f).setBackgroundFrameAnchor(-0.95f, -0.95f).build()
    val text = object : TextOverlay() {
      private var first = -1L
      override fun getText(presentationTimeUs: Long): SpannableString {
        if (first < 0) first = presentationTimeUs
        val pad = "\u00A0\u00A0"
        val s = SpannableString(pad + format.format(Date(wall + (presentationTimeUs - first) / 1000)) + pad)
        for (span in listOf(AbsoluteSizeSpan(textSize), ForegroundColorSpan(Color.WHITE), BackgroundColorSpan(0x66000000)))
          s.setSpan(span, 0, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
      }
      override fun getOverlaySettings(presentationTimeUs: Long) = corner
    }
    return OverlayEffect(ImmutableList.of<TextureOverlay>(text))
  }
  private fun replace(job: Job, source: File, out: File) {
    thread {
      try {
        val uri = job.dest()
        if (uri != null) context.contentResolver.openOutputStream(uri, "wt")?.use { o -> source.inputStream().use { it.copyTo(o) } }
      } catch (e: Exception) {}
      main.execute { done(job, out) }
    }
  }
  private fun done(job: Job, out: File) { out.delete(); job.temps.forEach { it.delete() }; busy = false; next() }
}
