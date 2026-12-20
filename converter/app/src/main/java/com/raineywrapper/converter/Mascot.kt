package com.raineywrapper.converter

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import java.io.File
import java.io.FileOutputStream

/** Expresiones de Rainey: una por momento de la guia. */
enum class Mood { HAPPY, THINK, MUSIC, GAME }

/** Preferencias de la mascota: Rainey (la gota) o una foto propia, nombre y si ya se vio la guia. */
object MascotPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("mascota", Context.MODE_PRIVATE)

    fun file(c: Context) = File(c.filesDir, "mascota.png")
    fun hasPhoto(c: Context) = file(c).isFile
    fun useCustom(c: Context) = prefs(c).getBoolean("custom", false) && hasPhoto(c)
    fun setCustom(c: Context, on: Boolean) = prefs(c).edit().putBoolean("custom", on).apply()

    fun name(c: Context): String = prefs(c).getString("name", null)?.trim()?.takeIf { it.isNotEmpty() } ?: "Rainey"
    fun setName(c: Context, n: String) = prefs(c).edit().putString("name", n.trim().take(24)).apply()

    fun guideSeen(c: Context) = prefs(c).getBoolean("guide_seen", false)
    fun setGuideSeen(c: Context) = prefs(c).edit().putBoolean("guide_seen", true).apply()

    /** Lee una imagen reducida (maximo ~1600 px) para recortarla sin gastar memoria. */
    fun loadForCrop(path: String): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            null
        } else {
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 1600 && bounds.outHeight / (sample * 2) >= 1600) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (e: Throwable) {
        null
    }

    /** Guarda el recorte cuadrado (la mascota lo muestra dentro de un circulo) y pasa a usarlo. */
    fun savePhoto(c: Context, square: Bitmap): Boolean = try {
        FileOutputStream(file(c)).use { square.compress(Bitmap.CompressFormat.PNG, 100, it) }
        setCustom(c, true)
        true
    } catch (e: Throwable) {
        false
    }
}

/** Rainey dibujada con vectores (sin imagenes), o la foto elegida dentro de un circulo. Flota suavemente. */
class MascotView(context: Context, private val sizePx: Int) : View(context) {
    var mood: Mood = Mood.HAPPY
        set(v) { field = v; invalidate() }

    private val custom: Bitmap? = if (MascotPrefs.useCustom(context)) {
        runCatching { BitmapFactory.decodeFile(MascotPrefs.file(context).path) }.getOrNull()
    } else null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var bob = 0.5f
    private var anim: ValueAnimator? = null

    private val dark = Color.rgb(0x12, 0x24, 0x3a)
    private val white = Color.WHITE
    private val pink = Color.argb(180, 0xff, 0x9f, 0xb4)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(sizePx, sizePx)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { bob = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val s = sizePx.toFloat()
        val dy = (bob - 0.5f) * s * 0.06f
        val photo = custom
        if (photo != null) {
            val d = s * 0.92f
            val r = RectF((s - d) / 2f, (s - d) / 2f + dy, (s + d) / 2f, (s + d) / 2f + dy)
            val shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val mx = Matrix()
            mx.setScale(d / photo.width, d / photo.height)
            mx.postTranslate(r.left, r.top)
            shader.setLocalMatrix(mx)
            fill.shader = shader
            c.drawOval(r, fill)
            fill.shader = null
            line.color = Color.rgb(95, 211, 255)
            line.strokeWidth = s * 0.025f
            c.drawOval(r, line)
            return
        }
        val k = s / 215f
        c.save()
        c.translate((s - 200f * k) / 2f, dy)
        c.scale(k, k)
        drawDrop(c)
        c.restore()
    }

    private fun dot(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        fill.color = color
        c.drawCircle(x, y, r, fill)
    }

    private fun stroke(c: Canvas, p: Path, color: Int, w: Float) {
        line.color = color
        line.strokeWidth = w
        c.drawPath(p, line)
    }

    private fun curve(x1: Float, y1: Float, cx: Float, cy: Float, x2: Float, y2: Float) = Path().apply {
        moveTo(x1, y1)
        quadTo(cx, cy, x2, y2)
    }

    private fun drawDrop(c: Canvas) {
        val body = Path().apply {
            moveTo(100f, 20f)
            cubicTo(100f, 20f, 40f, 90f, 40f, 130f)
            arcTo(RectF(40f, 70f, 160f, 190f), 180f, -180f)
            cubicTo(160f, 90f, 100f, 20f, 100f, 20f)
            close()
        }
        fill.shader = LinearGradient(0f, 20f, 0f, 190f, Color.rgb(0x8f, 0xe0, 0xff), Color.rgb(0x2f, 0x8b, 0xea), Shader.TileMode.CLAMP)
        c.drawPath(body, fill)
        fill.shader = null
        stroke(c, body, Color.rgb(0x1f, 0x6f, 0xb8), 3f)

        fill.color = Color.argb(115, 255, 255, 255)
        c.save()
        c.rotate(20f, 72f, 112f)
        c.drawOval(RectF(63f, 96f, 81f, 128f), fill)
        c.restore()

        when (mood) {
            Mood.HAPPY -> {
                dot(c, 80f, 128f, 9f, dark); dot(c, 120f, 128f, 9f, dark)
                dot(c, 83f, 124f, 3.2f, white); dot(c, 123f, 124f, 3.2f, white)
                cheeks(c)
                stroke(c, curve(88f, 146f, 100f, 160f, 112f, 146f), dark, 3.5f)
            }
            Mood.THINK -> {
                dot(c, 84f, 124f, 9f, dark); dot(c, 124f, 124f, 9f, dark)
                dot(c, 87f, 120f, 3.2f, white); dot(c, 127f, 120f, 3.2f, white)
                stroke(c, Path().apply { moveTo(70f, 108f); lineTo(92f, 112f) }, dark, 3.5f)
                stroke(c, curve(110f, 106f, 122f, 100f, 134f, 108f), dark, 3.5f)
                fill.color = dark
                c.drawOval(RectF(97f, 148f, 107f, 156f), fill)
            }
            Mood.MUSIC -> {
                val band = Color.rgb(0x2b, 0x2f, 0x3a)
                val cup = Color.rgb(0xff, 0x5c, 0x7a)
                for (r in listOf(RectF(34f, 108f, 54f, 146f), RectF(146f, 108f, 166f, 146f))) {
                    fill.color = cup
                    c.drawRoundRect(r, 9f, 9f, fill)
                    line.color = band; line.strokeWidth = 3f
                    c.drawRoundRect(r, 9f, 9f, line)
                }
                stroke(c, Path().apply { moveTo(50f, 118f); cubicTo(50f, 70f, 70f, 52f, 100f, 52f) }, band, 7f)
                stroke(c, Path().apply { moveTo(150f, 118f); cubicTo(150f, 70f, 130f, 52f, 100f, 52f) }, band, 7f)
                dot(c, 80f, 128f, 9f, dark); dot(c, 120f, 128f, 9f, dark)
                dot(c, 83f, 124f, 3.2f, white); dot(c, 123f, 124f, 3.2f, white)
                stroke(c, curve(90f, 146f, 100f, 156f, 110f, 146f), dark, 3.5f)
            }
            Mood.GAME -> {
                stroke(c, curve(70f, 130f, 80f, 120f, 90f, 130f), dark, 4f)
                stroke(c, curve(110f, 130f, 120f, 120f, 130f, 130f), dark, 4f)
                cheeks(c)
                fill.color = dark
                c.drawPath(Path().apply { moveTo(90f, 142f); quadTo(100f, 158f, 110f, 142f); close() }, fill)
                val pad = RectF(55f, 162f, 145f, 200f)
                fill.color = Color.rgb(0x3a, 0x3f, 0x52)
                c.drawRoundRect(pad, 19f, 19f, fill)
                line.color = Color.rgb(0x1d, 0x20, 0x30); line.strokeWidth = 3f
                c.drawRoundRect(pad, 19f, 19f, line)
                fill.color = Color.rgb(0xcf, 0xd6, 0xe6)
                c.drawRoundRect(RectF(70f, 173f, 88f, 179f), 2f, 2f, fill)
                c.drawRoundRect(RectF(76f, 167f, 82f, 185f), 2f, 2f, fill)
                dot(c, 118f, 174f, 5f, Color.rgb(0xff, 0xd3, 0x4d))
                dot(c, 130f, 182f, 5f, Color.rgb(0xff, 0x5c, 0x7a))
            }
        }
    }

    private fun cheeks(c: Canvas) {
        fill.color = pink
        c.drawOval(RectF(54f, 140f, 70f, 150f), fill)
        c.drawOval(RectF(130f, 140f, 146f, 150f), fill)
    }
}

/**
 * Recorte circular: se arrastra con un dedo y se acerca con dos (o con los botones + y -).
 * [result] devuelve el cuadrado de 480 px que queda dentro del circulo.
 */
class CropView(context: Context, private val bmp: Bitmap) : View(context) {
    private val m = Matrix()
    private var scale = 1f
    private var minScale = 1f
    private val circle = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dim = Paint().apply { color = Color.argb(170, 0, 0, 0) }
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(95, 211, 255)
        strokeWidth = 4f * resources.displayMetrics.density
    }
    private var lastX = 0f
    private var lastY = 0f
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomBy(detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val d = minOf(w, h) * 0.9f
        circle.set((w - d) / 2f, (h - d) / 2f, (w + d) / 2f, (h + d) / 2f)
        minScale = d / minOf(bmp.width, bmp.height)
        scale = minScale
        m.reset()
        m.postScale(scale, scale)
        m.postTranslate(circle.centerX() - bmp.width * scale / 2f, circle.centerY() - bmp.height * scale / 2f)
    }

    fun zoomBy(f: Float, px: Float = circle.centerX(), py: Float = circle.centerY()) {
        val target = (scale * f).coerceIn(minScale, minScale * 6f)
        val k = target / scale
        m.postScale(k, k, px, py)
        scale = target
        clamp()
        invalidate()
    }

    /** Mantiene la imagen cubriendo todo el circulo. */
    private fun clamp() {
        val v = FloatArray(9)
        m.getValues(v)
        val l = v[Matrix.MTRANS_X]
        val t = v[Matrix.MTRANS_Y]
        val w = bmp.width * scale
        val h = bmp.height * scale
        var dx = 0f
        var dy = 0f
        if (l > circle.left) dx = circle.left - l
        if (l + w < circle.right) dx = circle.right - (l + w)
        if (t > circle.top) dy = circle.top - t
        if (t + h < circle.bottom) dy = circle.bottom - (t + h)
        m.postTranslate(dx, dy)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                lastX = e.x
                lastY = e.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount == 1 && !scaleDetector.isInProgress) {
                    m.postTranslate(e.x - lastX, e.y - lastY)
                    clamp()
                    invalidate()
                }
                lastX = e.x
                lastY = e.y
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawBitmap(bmp, m, paint)
        val save = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
        c.drawOval(circle, hole)
        c.restoreToCount(save)
        c.drawOval(circle, ring)
    }

    fun result(): Bitmap {
        val out = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
        val k = 480f / circle.width()
        val mm = Matrix(m)
        mm.postTranslate(-circle.left, -circle.top)
        mm.postScale(k, k)
        Canvas(out).drawBitmap(bmp, mm, paint)
        return out
    }
}
