package free.cam
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.provider.MediaStore
import android.text.format.DateUtils
import android.util.Size
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.*
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

class GalleryActivity : AppCompatActivity() {
  private val io = Executors.newSingleThreadExecutor()
  override fun onCreate(b: Bundle?) { super.onCreate(b); applyOrientation(); themedBars() }
  override fun onStart() { super.onStart(); show() }
  override fun onDestroy() { io.shutdownNow(); super.onDestroy() }

  private var onlyFavorites = false
  private fun show() {
    val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    setContentView(ScrollView(this).apply { addView(page) })
    val night = resources.configuration.uiMode and 0x30 == 0x20
    val ink = if (night) -1 else 0xFF222222.toInt()
    val size = (28 * resources.displayMetrics.density).toInt()
    val filter = Tile(this, "star", ink).apply { contentDescription = "Только избранное"; on = onlyFavorites
      setOnClickListener { onlyFavorites = !onlyFavorites; show() } }
    // the filter sits on the same line as the title
    supportActionBar?.setDisplayShowCustomEnabled(true)
    supportActionBar?.setCustomView(filter, ActionBar.LayoutParams(size, size, Gravity.END or Gravity.CENTER_VERTICAL))
    val fav = favorites()
    val all = try { clips().reversed().filter { !onlyFavorites || it.name in fav }.take(200) } catch (e: Exception) { emptyList() }
    if (all.isEmpty()) page.addView(TextView(this).apply { text = if (onlyFavorites) "В избранном пока пусто" else "Роликов пока нет"; gravity = Gravity.CENTER; setPadding(0, 80, 0, 0) })
    val width = resources.displayMetrics.widthPixels
    val columns = (width / (110 * resources.displayMetrics.density)).toInt().coerceAtLeast(3)
    val cell = width / columns
    val day = DateFormat.getDateInstance(DateFormat.LONG)
    all.groupBy { day.format(Date(it.time)) }.forEach { (date, items) ->
      page.addView(TextView(this).apply { text = date; textSize = 18f; setPadding(24, 32, 24, 16) })
      val grid = GridLayout(this).apply { columnCount = columns }
      page.addView(grid)
      for (c in items) {
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF555555.toInt()) }
        val length = TextView(this).apply { setTextColor(-1); setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt()); setPadding(8, 0, 8, 4) }
        val box = FrameLayout(this).apply {
          contentDescription = c.name; setPadding(2, 2, 2, 2)
          addView(image)
          addView(length, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END))
          addView(TextView(this@GalleryActivity).apply { textSize = 26f; setTextColor(-1); setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt())
            text = if (c.name in fav) "★" else "☆"; contentDescription = "Избранное"; setPadding(12, 0, 24, 12)
            setOnClickListener { toggleFavorite(c.name); show() } }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
          setOnClickListener { send(Intent(Intent.ACTION_VIEW).setDataAndType(c.uri, "video/mp4")) }
          setOnLongClickListener { menu(c); true }
        }
        grid.addView(box, GridLayout.LayoutParams().apply { this.width = cell; height = cell })
        io.execute {
          try {
            val t = thumbnail(c.uri, cell)
            runOnUiThread { image.setImageBitmap(t) }
          } catch (e: Exception) {}
          try {
            val m = MediaMetadataRetriever()
            m.setDataSource(this, c.uri)
            val ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
            m.release()
            runOnUiThread { length.text = DateUtils.formatElapsedTime(ms / 1000) }
          } catch (e: Exception) {}
        }
      }
    }
  }
  override fun onActivityResult(q: Int, r: Int, d: Intent?) { super.onActivityResult(q, r, d); show() }
  private fun send(i: Intent) {
    try { startActivity(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    catch (e: Exception) { Toast.makeText(this, "Нет подходящего приложения", Toast.LENGTH_SHORT).show() }
  }
  private fun menu(c: Clip) {
    AlertDialog.Builder(this).setTitle(c.name).setItems(arrayOf("Поделиться", "Удалить")) { _, i ->
      if (i == 0) send(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, c.uri), null))
      else AlertDialog.Builder(this).setMessage("Удалить ролик?").setNegativeButton("Отмена", null)
        .setPositiveButton("Удалить") { _, _ ->
          // files left from an earlier install need the system's confirmation
          if (!delete(c) && c.doc == null) startIntentSenderForResult(
            MediaStore.createDeleteRequest(contentResolver, listOf(c.uri)).intentSender, 1, null, 0, 0, 0)
          else show() }.show()
    }.show()
  }
}
