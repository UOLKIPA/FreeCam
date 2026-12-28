package free.cam
import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/** Rounded framed button. When [on] it turns solid and the icon is cut out of it. */
class Tile(c: Context, icon: String, private val ink: Int = Color.WHITE) : View(c) {
  var icon = icon; set(v) { field = v; invalidate() }
  var on = false; set(v) { field = v; invalidate() }
  private val p = Paint(Paint.ANTI_ALIAS_FLAG)

  override fun onDraw(c: Canvas) {
    c.scale(width / 56f, height / 56f)
    val box = RectF(1f, 1f, 55f, 55f)
    val layer = c.saveLayer(box, null)
    p.reset(); p.isAntiAlias = true
    p.color = if (on) ink else 0x66000000
    c.drawRoundRect(box, 12f, 12f, p)
    if (!on) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f; p.color = ink; c.drawRoundRect(box, 12f, 12f, p) }
    p.color = ink; p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
    if (on) p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    when (icon) {
      "sun" -> { c.drawCircle(28f, 28f, 7f, p)
        for (i in 0..7) { val a = i * Math.PI / 4; val x = cos(a).toFloat(); val y = sin(a).toFloat()
          c.drawLine(28 + x * 12, 28 + y * 12, 28 + x * 17, 28 + y * 17, p) } }
      "bulb" -> { c.drawCircle(28f, 23f, 10f, p); c.drawLine(24f, 37f, 32f, 37f, p); c.drawLine(25f, 43f, 31f, 43f, p) }
      "gear" -> { p.style = Paint.Style.FILL; p.textSize = 34f; p.textAlign = Paint.Align.CENTER; c.drawText("⚙", 28f, 40f, p) }
      "check" -> { c.drawLine(16f, 29f, 24f, 37f, p); c.drawLine(24f, 37f, 41f, 19f, p) }
      "trash" -> { c.drawLine(15f, 19f, 41f, 19f, p); c.drawLine(23f, 14f, 33f, 14f, p)
        c.drawLine(19f, 19f, 21f, 42f, p); c.drawLine(21f, 42f, 35f, 42f, p); c.drawLine(35f, 42f, 37f, 19f, p) }
      "share" -> { c.drawCircle(17f, 28f, 4f, p); c.drawCircle(38f, 16f, 4f, p); c.drawCircle(38f, 40f, 4f, p)
        c.drawLine(21f, 26f, 34f, 18f, p); c.drawLine(21f, 30f, 34f, 38f, p) }
      "stop" -> { p.style = Paint.Style.FILL; p.color = Color.RED; c.drawRoundRect(18f, 18f, 38f, 38f, 4f, 4f, p) }
      else -> {
        val path = Path()
        if (icon == "play") { path.moveTo(20f, 16f); path.lineTo(41f, 28f); path.lineTo(20f, 40f) }
        else for (i in 0..9) { val a = -Math.PI / 2 + i * Math.PI / 5; val r = if (i % 2 == 0) 16f else 7f
          val x = 28 + r * cos(a).toFloat(); val y = 29 + r * sin(a).toFloat()
          if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        path.close()
        p.style = Paint.Style.FILL; p.pathEffect = CornerPathEffect(3f); c.drawPath(path, p)
      }
    }
    c.restoreToCount(layer)
  }
}
