package free.cam
import android.content.ClipData
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.*
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

class GalleryActivity : AppCompatActivity() {
  private val io = Executors.newSingleThreadExecutor()
  private var onlyFavorites = false
  private val selected = mutableSetOf<String>()
  private var shown = emptyList<Clip>()
  private val marks = mutableMapOf<String, View>()
  private lateinit var share: Tile
  private lateinit var trash: Tile
  private lateinit var all: Tile
  private val back = object : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() { selected.clear(); refresh() }
  }

  private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

  override fun onCreate(b: Bundle?) {
    super.onCreate(b); applyOrientation(); themedBars()
    b?.getStringArrayList("selected")?.let { selected.addAll(it) }
    onlyFavorites = b?.getBoolean("favorites") ?: false
    onBackPressedDispatcher.addCallback(this, back)
    buildBar()
  }
  override fun onSaveInstanceState(b: Bundle) {
    super.onSaveInstanceState(b)
    b.putStringArrayList("selected", ArrayList(selected)); b.putBoolean("favorites", onlyFavorites)
  }
  override fun onStart() { super.onStart(); show() }
  override fun onDestroy() { io.shutdownNow(); super.onDestroy() }

  /** Share, delete, select all and favorites, on the same line as the title. */
  private fun buildBar() {
    val ink = if (resources.configuration.uiMode and 0x30 == 0x20) -1 else 0xFF222222.toInt()
    val bar = LinearLayout(this)
    fun tile(icon: String, name: String, run: () -> Unit) = Tile(this, icon, ink).apply {
      contentDescription = name; setOnClickListener { run() }
      bar.addView(this, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(14) })
    }
    share = tile("share", "Поделиться") { shareSelected() }
    trash = tile("trash", "Удалить") { deleteSelected() }
    all = tile("check", "Выделить все") {
      val names = shown.map { it.name }
      if (selected.containsAll(names)) selected.clear() else selected.addAll(names)
      refresh()
    }
    val star = tile("star", "Только избранное") {}
    star.on = onlyFavorites
    star.setOnClickListener { onlyFavorites = !onlyFavorites; star.on = onlyFavorites; selected.clear(); show() }
    supportActionBar?.setDisplayShowCustomEnabled(true)
    supportActionBar?.setCustomView(bar, ActionBar.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
  }

  private fun refresh() {
    marks.forEach { (name, mark) -> mark.visibility = if (name in selected) View.VISIBLE else View.GONE }
    share.on = selected.isNotEmpty()
    trash.on = selected.isNotEmpty()
    all.on = shown.isNotEmpty() && selected.size == shown.size
    back.isEnabled = selected.isNotEmpty()
  }
  private fun toggle(name: String) { if (!selected.remove(name)) selected.add(name); refresh() }

  private fun show() {
    val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    setContentView(ScrollView(this).apply { addView(page) })
    marks.clear()
    val fav = favorites()
    shown = try { clips().reversed().filter { !onlyFavorites || it.name in fav }.take(200) } catch (e: Exception) { emptyList() }
    selected.retainAll(shown.map { it.name }.toSet())
    if (shown.isEmpty()) page.addView(TextView(this).apply {
      text = if (onlyFavorites) "В избранном пока пусто" else "Роликов пока нет"; gravity = Gravity.CENTER; setPadding(0, 80, 0, 0) })
    val width = resources.displayMetrics.widthPixels
    val columns = (width / dp(110)).coerceAtLeast(3)
    val cell = width / columns
    val day = DateFormat.getDateInstance(DateFormat.LONG)
    shown.groupBy { day.format(Date(it.time)) }.forEach { (date, items) ->
      page.addView(TextView(this).apply { text = date; textSize = 18f; setPadding(24, 32, 24, 16) })
      val grid = GridLayout(this).apply { columnCount = columns }
      page.addView(grid)
      for (c in items) grid.addView(box(c, cell, c.name in fav), GridLayout.LayoutParams().apply { this.width = cell; height = cell })
    }
    refresh()
  }

  private fun box(c: Clip, cell: Int, favorite: Boolean): View {
    val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF555555.toInt()) }
    val length = TextView(this).apply { setTextColor(-1); setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt()); setPadding(8, 0, 8, 4) }
    val mark = TextView(this).apply { text = "✓"; textSize = 36f; setTextColor(-1); gravity = Gravity.CENTER; setBackgroundColor(0x992196F3.toInt()) }
    marks[c.name] = mark
    val star = TextView(this).apply {
      textSize = 26f; setTextColor(-1); setShadowLayer(6f, 0f, 0f, 0xFF000000.toInt()); setPadding(12, 0, 24, 12)
      text = if (favorite) "★" else "☆"; contentDescription = "Избранное"
      setOnClickListener { toggleFavorite(c.name); show() }
    }
    val view = FrameLayout(this).apply {
      contentDescription = c.name; setPadding(2, 2, 2, 2)
      addView(image); addView(mark, FrameLayout.LayoutParams(-1, -1))
      addView(length, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END))
      addView(star, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
      setOnClickListener {
        if (selected.isNotEmpty()) toggle(c.name)
        else send(Intent(Intent.ACTION_VIEW).setDataAndType(c.uri, "video/mp4"))
      }
      setOnLongClickListener { toggle(c.name); true }
    }
    io.execute {
      try { val t = thumbnail(c.uri, cell); runOnUiThread { image.setImageBitmap(t) } } catch (e: Exception) {}
      try {
        val m = MediaMetadataRetriever()
        m.setDataSource(this, c.uri)
        val ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
        m.release()
        runOnUiThread { length.text = DateUtils.formatElapsedTime(ms / 1000) }
      } catch (e: Exception) {}
    }
    return view
  }

  private fun send(i: Intent) {
    try { startActivity(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    catch (e: Exception) { Toast.makeText(this, "Нет подходящего приложения", Toast.LENGTH_SHORT).show() }
  }
  private fun shareSelected() {
    val uris = ArrayList<Uri>(shown.filter { it.name in selected }.map { it.uri })
    if (uris.isEmpty()) return
    val data = ClipData.newRawUri(null, uris[0])
    uris.drop(1).forEach { data.addItem(ClipData.Item(it)) }
    val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("video/mp4").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    i.clipData = data
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send(Intent.createChooser(i, null))
  }
  /** Exactly one confirmation: the system's when it is required, otherwise ours. */
  private fun deleteSelected() {
    val targets = shown.filter { it.name in selected }
    if (targets.isEmpty()) return
    if (targets.any { !it.owned }) {
      val request = MediaStore.createDeleteRequest(contentResolver, targets.map { it.uri })
      startIntentSenderForResult(request.intentSender, 1, null, 0, 0, 0)
      return
    }
    AlertDialog.Builder(this).setMessage("Удалить выбранные ролики (${targets.size})?")
      .setNegativeButton("Отмена", null)
      .setPositiveButton("Удалить") { _, _ -> targets.forEach { delete(it) }; selected.clear(); show() }.show()
  }
  override fun onActivityResult(q: Int, r: Int, d: Intent?) {
    super.onActivityResult(q, r, d)
    if (q == 1 && r == RESULT_OK) selected.clear()
    show()
  }
}
