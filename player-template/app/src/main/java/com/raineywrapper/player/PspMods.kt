package com.raineywrapper.player

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Mods de texturas para PSP: packs que se activan y apagan, extraer las texturas del juego, galeria,
 * reemplazar una imagen por una foto, cambiar un texto y un editor de colores (pelo, ropa...).
 * Todo se guarda como packs en PSP/RAINEY_PACKS/<ID> y se copia a PSP/TEXTURES/<ID>, que es lo que lee el nucleo.
 */
class PspMods(
    private val ctx: Context,
    private val savesDir: File,
    private val key: String,
    private val pickImage: ((Uri) -> Unit) -> Unit,
    private val onChanged: () -> Unit,
) {
    private val texDir = File(savesDir, "PSP/TEXTURES/$key")
    private val newDir = File(texDir, "new")
    private val packsRoot = File(savesDir, "PSP/RAINEY_PACKS/$key")
    private val capRoot = File(packsRoot, "_capturas")
    private val ui = Handler(Looper.getMainLooper())
    private val dens = ctx.resources.displayMetrics.density
    private val prefs = ctx.getSharedPreferences("psp_mods_$key", 0)
    private val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    private val RED = 0xFFBE2D3C.toInt()
    private val DARK = 0xFF3E1C22.toInt()
    private val SOFT = 0x99FFFFFF.toInt()

    init {
        showMain()
    }

    fun view(): View = root

    // ---------------------------------------------------------------- utilidades de interfaz

    private fun px(v: Int): Int = (v * dens).toInt()

    private fun toast(msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
    }

    private fun tv(text: String, size: Float, color: Int = Color.WHITE): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextColor(color)
        t.textSize = size
        return t
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(ctx)
        c.orientation = LinearLayout.VERTICAL
        val g = GradientDrawable()
        g.cornerRadius = px(16).toFloat()
        g.setColor(0x1AFFFFFF)
        g.setStroke(px(1), 0x29FFFFFF)
        c.background = g
        return c
    }

    private fun button(text: String, primary: Boolean, onClick: () -> Unit): TextView {
        val b = tv(text, 14f)
        b.gravity = Gravity.CENTER
        b.setTypeface(b.typeface, Typeface.BOLD)
        b.setPadding(px(16), px(12), px(16), px(12))
        val g = GradientDrawable()
        g.cornerRadius = px(14).toFloat()
        g.setColor(if (primary) RED else DARK)
        b.background = g
        b.isClickable = true
        b.isFocusable = true
        b.setOnClickListener { onClick() }
        return b
    }

    private fun lp(): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(-1, -2)
        p.topMargin = px(10)
        return p
    }

    private fun line(title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(px(18), px(14), px(18), px(14))
        l.isClickable = true
        l.isFocusable = true
        l.addView(tv(title, 15f))
        if (sub.isNotEmpty()) l.addView(tv(sub, 12f, SOFT))
        l.setOnClickListener { onClick() }
        return l
    }

    private fun setScreen(title: String, back: (() -> Unit)?, body: List<View>) {
        root.removeAllViews()
        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        if (back != null) {
            val b = tv("‹  Volver", 14f, 0xFFFF8A94.toInt())
            b.setPadding(0, px(4), px(14), px(4))
            b.isClickable = true
            b.setOnClickListener { back() }
            head.addView(b)
        }
        val t = tv(title, 18f)
        t.setTypeface(t.typeface, Typeface.BOLD)
        head.addView(t)
        root.addView(head, LinearLayout.LayoutParams(-1, -2))
        for (v in body) {
            val own = v.layoutParams as? LinearLayout.LayoutParams
            if (own != null) {
                own.topMargin = px(10)
                root.addView(v, own)
            } else {
                root.addView(v, lp())
            }
        }
    }

    private fun ask(title: String, hint: String, initial: String, ok: (String) -> Unit) {
        val e = EditText(ctx)
        e.hint = hint
        e.setText(initial)
        e.setSingleLine(true)
        AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(e)
            .setPositiveButton("Aceptar") { _, _ ->
                val s = e.text.toString().trim()
                if (s.isNotEmpty()) ok(s)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun background(block: () -> Unit, done: () -> Unit) {
        Thread {
            try {
                block()
            } catch (e: Throwable) {
                ui.post { toast("Error: " + e.message) }
            }
            ui.post { done() }
        }.start()
    }

    // ---------------------------------------------------------------- imagenes

    private fun bounds(f: File): IntArray {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(f.absolutePath, o)
        return intArrayOf(o.outWidth, o.outHeight)
    }

    private fun decodeFile(f: File, maxSide: Int): Bitmap? {
        val b = bounds(f)
        if (b[0] <= 0) return null
        var s = 1
        while (max(b[0], b[1]) / (s * 2) >= maxSide) s *= 2
        val o = BitmapFactory.Options()
        o.inSampleSize = s
        return BitmapFactory.decodeFile(f.absolutePath, o)
    }

    private fun decodeUri(uri: Uri, maxSide: Int): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = s
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
    }

    private fun savePng(bmp: Bitmap, f: File) {
        f.parentFile?.mkdirs()
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun cropTo(src: Bitmap, w: Int, h: Int): Bitmap {
        val ratio = w.toFloat() / h.toFloat()
        var cw = src.width
        var ch = (cw / ratio).toInt()
        if (ch > src.height) {
            ch = src.height
            cw = (ch * ratio).toInt()
        }
        val x = (src.width - cw) / 2
        val y = (src.height - ch) / 2
        val part = Bitmap.createBitmap(src, x, y, max(cw, 1), max(ch, 1))
        return Bitmap.createScaledBitmap(part, w, h, true)
    }

    private fun newImageView(): ImageView {
        val iv = ImageView(ctx)
        iv.setBackgroundColor(0xFF2A2A2E.toInt())
        iv.scaleType = ImageView.ScaleType.FIT_XY
        return iv
    }

    // ---------------------------------------------------------------- packs

    private fun packs(): List<File> =
        packsRoot.listFiles { f -> f.isDirectory && !f.name.startsWith("_") }?.sortedBy { it.name } ?: emptyList()

    private fun pngs(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".png", true) }?.toList() ?: emptyList()

    /** Copia los packs activos a la carpeta que lee el nucleo y quita los de los packs apagados. */
    private fun applyPacks() {
        texDir.mkdirs()
        val all = packs()
        val keep = HashSet<String>()
        for (p in all) if (!File(p, ".off").exists()) for (f in pngs(p)) keep.add(f.name)
        for (p in all) {
            val on = !File(p, ".off").exists()
            for (f in pngs(p)) {
                val t = File(texDir, f.name)
                if (on) f.copyTo(t, true) else if (!keep.contains(f.name)) t.delete()
            }
        }
    }

    private fun changed() {
        background({ applyPacks() }, { onChanged() })
    }

    private fun iniFile() = File(savesDir, "PSP/SYSTEM/ppsspp.ini")

    /** Intenta activar "guardar texturas nuevas" del nucleo escribiendo su archivo de configuracion. */
    private fun setDump(on: Boolean) {
        prefs.edit().putBoolean("dump", on).commit()
        texDir.mkdirs()
        val f = iniFile()
        f.parentFile?.mkdirs()
        val lines = if (f.exists()) f.readLines().toMutableList() else mutableListOf()
        val value = if (on) "True" else "False"
        var section = -1
        var done = false
        for (i in lines.indices) {
            val l = lines[i].trim()
            if (l.startsWith("[")) section = if (l.equals("[Graphics]", true)) i else -2
            if (section >= 0 && l.startsWith("SaveNewTextures")) {
                lines[i] = "SaveNewTextures = $value"
                done = true
            }
        }
        if (!done) {
            val idx = lines.indexOfFirst { it.trim().equals("[Graphics]", true) }
            if (idx >= 0) lines.add(idx + 1, "SaveNewTextures = $value")
            else {
                lines.add("[Graphics]")
                lines.add("SaveNewTextures = $value")
            }
        }
        f.writeText(lines.joinToString("\n") + "\n")
    }

    // ---------------------------------------------------------------- pantalla principal

    private fun showMain() {
        val body = ArrayList<View>()
        body.add(tv("Cambia imagenes, textos y colores del juego sin tocar el juego original.", 12f, SOFT))

        val dump = prefs.getBoolean("dump", false)
        val c1 = card()
        c1.addView(line(
            "Extraer texturas: " + (if (dump) "si" else "no"),
            "Guarda las imagenes del juego mientras juegas (experimental). Reinicia el juego al cambiarlo.",
        ) {
            setDump(!prefs.getBoolean("dump", false))
            toast(if (prefs.getBoolean("dump", false)) "Extraer texturas activado. Reiniciando..." else "Extraer texturas apagado.")
            onChanged()
            showMain()
        })
        body.add(c1)

        val n = pngs(newDir).size
        val c2 = card()
        c2.addView(line("Galeria de texturas extraidas", "$n imagenes. Reemplaza una por una foto o cambia su texto.") { showGallery(0) })
        c2.addView(View(ctx).apply { setBackgroundColor(0x1FFFFFFF) }, LinearLayout.LayoutParams(-1, 1))
        c2.addView(line("Editor de skins (pelo, ropa, colores)", "Captura a un personaje y cambia sus colores.") { showCaptures() })
        c2.addView(View(ctx).apply { setBackgroundColor(0x1FFFFFFF) }, LinearLayout.LayoutParams(-1, 1))
        c2.addView(line("Limpiar texturas extraidas", "Borra la carpeta de extraidas para empezar de cero.") {
            AlertDialog.Builder(ctx)
                .setTitle("Limpiar extraidas")
                .setMessage("Se borran las imagenes extraidas. Tus packs no se tocan.")
                .setPositiveButton("Borrar") { _, _ ->
                    background({ newDir.deleteRecursively() }, { toast("Listo."); showMain() })
                }
                .setNegativeButton("Cancelar", null)
                .show()
        })
        body.add(c2)

        body.add(tv("PACKS", 12f, SOFT))
        val list = packs()
        if (list.isEmpty()) {
            body.add(tv("Todavia no hay packs. Reemplaza una imagen o guarda una skin y aparecen aqui.", 13f, SOFT))
        } else {
            val c3 = card()
            list.forEachIndexed { i, p ->
                val on = !File(p, ".off").exists()
                val row = LinearLayout(ctx)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(px(18), px(12), px(12), px(12))
                val col = LinearLayout(ctx)
                col.orientation = LinearLayout.VERTICAL
                col.addView(tv(p.name, 15f))
                col.addView(tv(pngs(p).size.toString() + " imagenes · " + (if (on) "ACTIVO" else "apagado"), 12f, SOFT))
                row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(button(if (on) "Apagar" else "Activar", on.not()) {
                    val off = File(p, ".off")
                    if (on) off.writeText("off") else off.delete()
                    changed()
                    showMain()
                })
                val del = button("Borrar", false) {
                    AlertDialog.Builder(ctx)
                        .setTitle("Borrar " + p.name)
                        .setPositiveButton("Borrar") { _, _ ->
                            File(p, ".off").writeText("off")
                            background({ applyPacks(); p.deleteRecursively() }, { onChanged(); showMain() })
                        }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
                val dp = LinearLayout.LayoutParams(-2, -2)
                dp.leftMargin = px(8)
                row.addView(del, dp)
                c3.addView(row, LinearLayout.LayoutParams(-1, -2))
                if (i < list.size - 1) c3.addView(View(ctx).apply { setBackgroundColor(0x1FFFFFFF) }, LinearLayout.LayoutParams(-1, 1))
            }
            body.add(c3)
        }
        setScreen("Mods de texturas", null, body)
    }

    // ---------------------------------------------------------------- galeria

    private fun showGallery(page: Int) {
        val files = pngs(newDir).sortedByDescending { it.lastModified() }
        val per = 24
        val pages = max(1, (files.size + per - 1) / per)
        val p = page.coerceIn(0, pages - 1)
        val slice = files.drop(p * per).take(per)
        val body = ArrayList<View>()
        if (files.isEmpty()) {
            body.add(tv("No hay texturas extraidas. Activa \"Extraer texturas\", juega un rato y vuelve.", 13f, SOFT))
        } else {
            body.add(tv("Pagina " + (p + 1) + " de " + pages + " · " + files.size + " imagenes. Toca una para cambiarla.", 12f, SOFT))
            val grid = LinearLayout(ctx)
            grid.orientation = LinearLayout.VERTICAL
            var row: LinearLayout? = null
            val thumbs = ArrayList<Pair<ImageView, File>>()
            slice.forEachIndexed { i, f ->
                if (i % 4 == 0) {
                    row = LinearLayout(ctx)
                    row!!.orientation = LinearLayout.HORIZONTAL
                    grid.addView(row, LinearLayout.LayoutParams(-1, -2))
                }
                val iv = newImageView()
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                iv.isClickable = true
                iv.setOnClickListener { showTexture(f, p) }
                val lpp = LinearLayout.LayoutParams(0, px(84), 1f)
                lpp.setMargins(px(3), px(3), px(3), px(3))
                row!!.addView(iv, lpp)
                thumbs.add(Pair(iv, f))
            }
            body.add(grid)
            Thread {
                for (t in thumbs) {
                    val bmp = decodeFile(t.second, 160)
                    if (bmp != null) ui.post { t.first.setImageBitmap(bmp) }
                }
            }.start()
            val nav = LinearLayout(ctx)
            nav.orientation = LinearLayout.HORIZONTAL
            if (p > 0) nav.addView(button("‹ Anterior", false) { showGallery(p - 1) }, LinearLayout.LayoutParams(0, -2, 1f))
            if (p < pages - 1) {
                val np = LinearLayout.LayoutParams(0, -2, 1f)
                np.leftMargin = px(8)
                nav.addView(button("Siguiente ›", false) { showGallery(p + 1) }, np)
            }
            body.add(nav)
        }
        setScreen("Texturas extraidas", { showMain() }, body)
    }

    private fun myPack(): File = File(packsRoot, "Mis cambios")

    private fun showTexture(f: File, page: Int) {
        val b = bounds(f)
        val body = ArrayList<View>()
        val iv = newImageView()
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.layoutParams = LinearLayout.LayoutParams(-1, px(240))
        val bmp = decodeFile(f, 512)
        if (bmp != null) iv.setImageBitmap(bmp)
        body.add(iv)
        body.add(tv(f.name + "  ·  " + b[0] + " x " + b[1], 12f, SOFT))
        body.add(button("Reemplazar por una foto", true) {
            AlertDialog.Builder(ctx)
                .setTitle("Como quieres la foto")
                .setItems(arrayOf("Estilo del juego (sepia, lineas, bordes oscuros)", "Tal cual la foto")) { _, which ->
                    replaceWith(f, b, page, which == 0)
                }
                .show()
        })
        body.add(button("Cambiar el texto de esta imagen", false) { askText(f, b) })
        val mine = File(myPack(), f.name)
        if (mine.exists()) {
            body.add(button("Quitar mi cambio de esta imagen", false) {
                background({ mine.delete(); File(texDir, f.name).delete(); applyPacks() }, {
                    toast("Listo, vuelve la original.")
                    onChanged()
                    showTexture(f, page)
                })
            })
        }
        setScreen("Imagen", { showGallery(page) }, body)
    }

    private fun replaceWith(f: File, b: IntArray, page: Int, styled: Boolean) {
        pickImage { uri ->
            var ok = false
            background({
                val src = decodeUri(uri, 2048)
                if (src != null) {
                    var out = cropTo(src, max(b[0], 1), max(b[1], 1))
                    if (styled) out = gameStyle(out)
                    val orig = BitmapFactory.decodeFile(f.absolutePath)
                    if (orig != null) out = useShape(out, orig)
                    savePng(out, File(myPack(), f.name))
                    applyPacks()
                    ok = true
                }
            }, {
                toast(if (ok) "Listo: imagen reemplazada. Reiniciando el juego..." else "No pude abrir esa foto.")
                if (ok) onChanged()
                showTexture(f, page)
            })
        }
    }

    /** Tono del juego: colores apagados y calidos, lineas de pantalla y bordes oscuros. */
    private fun gameStyle(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (y in 0 until h) {
            val ny = (y - h / 2f) / (h / 2f)
            for (x in 0 until w) {
                val i = y * w + x
                val c = px[i]
                val a = c ushr 24
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val bl = c and 255
                val lum = 0.3f * r + 0.59f * g + 0.11f * bl
                var rf = (lum + (r - lum) * 0.5f) * 0.82f * 1.08f + 10f
                var gf = (lum + (g - lum) * 0.5f) * 0.82f * 0.97f + 5f
                var bf = (lum + (bl - lum) * 0.5f) * 0.82f * 0.82f
                if (y % 2 == 0) {
                    rf *= 0.88f
                    gf *= 0.88f
                    bf *= 0.88f
                }
                val nx = (x - w / 2f) / (w / 2f)
                val v = 1f - 0.75f * (nx * nx + ny * ny - 0.25f).coerceIn(0f, 1f)
                rf *= v
                gf *= v
                bf *= v
                px[i] = (a shl 24) or (rf.toInt().coerceIn(0, 255) shl 16) or (gf.toInt().coerceIn(0, 255) shl 8) or bf.toInt().coerceIn(0, 255)
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    /** Si la imagen original tenia esquinas transparentes (marcos con forma), la nueva toma la misma forma. */
    private fun useShape(src: Bitmap, orig: Bitmap): Bitmap {
        if (orig.width != src.width || orig.height != src.height) return src
        val n = src.width * src.height
        val o = IntArray(n)
        orig.getPixels(o, 0, orig.width, 0, 0, orig.width, orig.height)
        var clear = 0
        for (c in o) if ((c ushr 24) < 128) clear++
        if (clear * 100 < n * 3) return src
        val p = IntArray(n)
        src.getPixels(p, 0, src.width, 0, 0, src.width, src.height)
        for (i in 0 until n) {
            val a = ((p[i] ushr 24) * (o[i] ushr 24)) / 255
            p[i] = (a shl 24) or (p[i] and 0xFFFFFF)
        }
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        out.setPixels(p, 0, src.width, 0, 0, src.width, src.height)
        return out
    }

    private fun askText(f: File, b: IntArray) {
        ask("Texto nuevo", "Por ejemplo: Ado", "") { text ->
            val names = arrayOf("Igual que el original (recomendado)", "Blanco", "Dorado", "Azul", "Rojo", "Negro")
            val cols = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFC83D.toInt(), 0xFF4D86FF.toInt(), 0xFFE53935.toInt(), 0xFF111111.toInt())
            AlertDialog.Builder(ctx)
                .setTitle("Estilo del texto")
                .setItems(names) { _, which ->
                    var ok = false
                    background({
                        val orig = BitmapFactory.decodeFile(f.absolutePath)
                        val bmp = if (which == 0 && orig != null) renderLike(text, orig)
                        else renderText(text, max(b[0], 1), max(b[1], 1), cols[max(which - 1, 0)])
                        savePng(bmp, File(myPack(), f.name))
                        applyPacks()
                        ok = true
                    }, {
                        if (ok) {
                            toast("Listo: texto cambiado. Reiniciando el juego...")
                            onChanged()
                        }
                        showTexture(f, 0)
                    })
                }
                .show()
        }
    }

    /** Texto nuevo con el mismo lugar, tamano y degradado de colores que el texto de la imagen original. */
    private fun renderLike(text: String, orig: Bitmap): Bitmap {
        val w = orig.width
        val h = orig.height
        val o = IntArray(w * h)
        orig.getPixels(o, 0, w, 0, 0, w, h)
        var l = w
        var t = h
        var r = -1
        var bt = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((o[y * w + x] ushr 24) > 40) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > bt) bt = y
            }
        }
        if (r < 0) {
            l = 0
            t = 0
            r = w - 1
            bt = h - 1
        }
        val bh = bt - t + 1
        val bw = r - l + 1
        val rows = IntArray(bh)
        var last = 0xFFFFFFFF.toInt()
        for (y in t..bt) {
            var sr = 0L
            var sg = 0L
            var sb = 0L
            var n = 0
            for (x in l..r) {
                val c = o[y * w + x]
                if ((c ushr 24) > 128) {
                    sr += ((c shr 16) and 255).toLong()
                    sg += ((c shr 8) and 255).toLong()
                    sb += (c and 255).toLong()
                    n++
                }
            }
            if (n > 0) last = (0xFF shl 24) or ((sr / n).toInt() shl 16) or ((sg / n).toInt() shl 8) or (sb / n).toInt()
            rows[y - t] = last
        }
        val mid = rows[bh / 2]
        val dark = (0xFF shl 24) or ((((mid shr 16) and 255) / 5) shl 16) or ((((mid shr 8) and 255) / 5) shl 8) or ((mid and 255) / 5)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        fill.textAlign = Paint.Align.CENTER
        fill.color = 0xFFFFFFFF.toInt()
        var size = bh * 1.1f
        fill.textSize = size
        val wide = fill.measureText(text)
        if (wide > bw * 1.05f) {
            size = size * bw * 1.05f / wide
            fill.textSize = size
        }
        val cx = (l + r) / 2f
        val by = (t + bt) / 2f - (fill.descent() + fill.ascent()) / 2f

        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(mask).drawText(text, cx, by, fill)
        val mp = IntArray(w * h)
        mask.getPixels(mp, 0, w, 0, 0, w, h)
        var mt = h
        var mb = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((mp[y * w + x] ushr 24) > 0) {
                if (y < mt) mt = y
                if (y > mb) mb = y
            }
        }
        if (mb < 0) return mask
        for (y in mt..mb) {
            val gi = ((y - mt).toFloat() / max(1, mb - mt) * (bh - 1)).toInt().coerceIn(0, bh - 1)
            val col = rows[gi] and 0xFFFFFF
            for (x in 0 until w) {
                val a = mp[y * w + x] ushr 24
                if (a > 0) mp[y * w + x] = (a shl 24) or col
            }
        }
        mask.setPixels(mp, 0, w, 0, 0, w, h)

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val stroke = Paint(fill)
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = max(2f, size * 0.12f)
        stroke.color = dark
        cv.drawText(text, cx, by, stroke)
        cv.drawBitmap(mask, 0f, 0f, null)
        return out
    }

    /** Dibuja el texto nuevo sobre un fondo transparente, ajustado al ancho de la imagen. */
    private fun renderText(text: String, w: Int, h: Int, color: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = color
        fill.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        fill.textAlign = Paint.Align.CENTER
        var size = h * 0.8f
        fill.textSize = size
        val wide = fill.measureText(text)
        if (wide > w * 0.92f) {
            size = size * (w * 0.92f) / wide
            fill.textSize = size
        }
        val stroke = Paint(fill)
        stroke.style = Paint.Style.STROKE
        stroke.strokeWidth = max(2f, size * 0.12f)
        stroke.color = 0xFF000000.toInt()
        val y = h / 2f - (fill.descent() + fill.ascent()) / 2f
        c.drawText(text, w / 2f, y, stroke)
        c.drawText(text, w / 2f, y, fill)
        return out
    }

    // ---------------------------------------------------------------- capturas de personaje

    private fun showCaptures() {
        val body = ArrayList<View>()
        val started = prefs.getLong("cap_start", 0L)
        body.add(tv(
            "1) Con \"Extraer texturas\" activado, limpia las extraidas.\n" +
                "2) Toca \"Empezar captura\" y cierra los ajustes.\n" +
                "3) Juega unos segundos con SOLO ese personaje (movete, pega, haz sus ataques).\n" +
                "4) Vuelve aqui y toca \"Terminar captura\".",
            12f, SOFT,
        ))
        if (started == 0L) {
            body.add(button("Empezar captura", true) {
                prefs.edit().putLong("cap_start", System.currentTimeMillis()).commit()
                toast("Captura iniciada. Cierra los ajustes y juega con el personaje.")
                showCaptures()
            })
        } else {
            body.add(button("Terminar captura", true) {
                ask("Nombre del personaje", "Por ejemplo: Millia", "") { name ->
                    var count = 0
                    background({
                        val dir = File(capRoot, name)
                        dir.mkdirs()
                        for (f in pngs(newDir)) if (f.lastModified() >= started) {
                            f.copyTo(File(dir, f.name), true)
                            count++
                        }
                    }, {
                        prefs.edit().putLong("cap_start", 0L).commit()
                        toast("Capturadas $count imagenes de $name.")
                        showCaptures()
                    })
                }
            })
            body.add(button("Cancelar captura", false) {
                prefs.edit().putLong("cap_start", 0L).commit()
                showCaptures()
            })
        }
        body.add(tv("PERSONAJES CAPTURADOS", 12f, SOFT))
        val caps = capRoot.listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList()
        if (caps.isEmpty()) {
            body.add(tv("Todavia no hay capturas.", 13f, SOFT))
        } else {
            val c = card()
            caps.forEachIndexed { i, d ->
                c.addView(line(d.name, pngs(d).size.toString() + " imagenes. Toca para editar sus colores.") { showEditor(d) })
                if (i < caps.size - 1) c.addView(View(ctx).apply { setBackgroundColor(0x1FFFFFFF) }, LinearLayout.LayoutParams(-1, 1))
            }
            body.add(c)
        }
        setScreen("Editor de skins", { showMain() }, body)
    }

    // ---------------------------------------------------------------- editor de colores

    private class Rule(
        val sh: Float, val ss: Float, val sv: Float,
        val tolerance: Float,
        val th: Float, val ts: Float, val tv: Float,
    )

    private val swatchNames = arrayOf("Rojo", "Naranja", "Dorado", "Verde", "Turquesa", "Azul", "Violeta", "Rosa", "Blanco", "Gris", "Negro", "Marron")
    private val swatchColors = intArrayOf(
        0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(), 0xFF43A047.toInt(), 0xFF00ACC1.toInt(), 0xFF1E5BC6.toInt(),
        0xFF7E3FBF.toInt(), 0xFFEC407A.toInt(), 0xFFF2F2F2.toInt(), 0xFF9E9E9E.toInt(), 0xFF202226.toInt(), 0xFF6D4C41.toInt(),
    )

    private fun hueDist(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }

    private fun recolor(src: Bitmap, rules: List<Rule>): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val hsv = FloatArray(3)
        val res = FloatArray(3)
        for (i in px.indices) {
            val c = px[i]
            val a = c ushr 24
            if (a < 8) continue
            Color.colorToHSV(c, hsv)
            for (r in rules) {
                val match = if (r.ss < 0.18f) {
                    hsv[1] < 0.30f && abs(hsv[2] - r.sv) < r.tolerance / 100f * 1.2f
                } else {
                    hsv[1] > 0.2f && hueDist(hsv[0], r.sh) <= r.tolerance && abs(hsv[2] - r.sv) < 0.55f
                }
                if (!match) continue
                val base = if (r.ss < 0.18f) 1f else hsv[1] / max(r.ss, 0.2f)
                res[0] = r.th
                res[1] = if (r.ts < 0.12f) hsv[1] * 0.2f else min(1f, r.ts * base)
                res[2] = (hsv[2] * (r.tv / max(r.sv, 0.08f))).coerceIn(0f, 1f)
                px[i] = Color.HSVToColor(a, res)
                break
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun showEditor(dir: File) {
        val all = pngs(dir).filter { bounds(it)[0] >= 32 }.sortedByDescending { val b = bounds(it); b[0] * b[1] }
        if (all.isEmpty()) {
            toast("Esa captura no tiene imagenes grandes.")
            return
        }
        val rules = ArrayList<Rule>()
        var index = 0
        var src: FloatArray? = null
        var tolerance = 22f
        var original: Bitmap? = null

        val body = ArrayList<View>()
        val iv = newImageView()
        val info = tv("", 12f, SOFT)
        val rulesBox = LinearLayout(ctx)
        rulesBox.orientation = LinearLayout.VERTICAL

        fun current(): Rule? {
            val s = src ?: return null
            return Rule(s[0], s[1], s[2], tolerance, 0f, 0f, 0f)
        }

        lateinit var refresh: () -> Unit
        var target: FloatArray? = null

        fun allRules(): List<Rule> {
            val list = ArrayList<Rule>(rules)
            val c = current()
            val t = target
            if (c != null && t != null) list.add(Rule(c.sh, c.ss, c.sv, c.tolerance, t[0], t[1], t[2]))
            return list
        }

        fun load() {
            val b = decodeFile(all[index], 512)
            original = b
            if (b != null) {
                val wdp = px(300)
                val lpp = LinearLayout.LayoutParams(wdp, max(px(60), (wdp.toFloat() * b.height / b.width).toInt()))
                lpp.gravity = Gravity.CENTER_HORIZONTAL
                iv.layoutParams = lpp
            }
        }

        refresh = {
            val o = original
            if (o != null) {
                val rr = allRules()
                iv.setImageBitmap(if (rr.isEmpty()) o else recolor(o, rr))
            }
            info.text = "Imagen " + (index + 1) + " de " + all.size + "  ·  " +
                (if (src == null) "toca el pelo, la ropa... para elegir qué cambiar" else "ahora elige el color nuevo") +
                "  ·  zonas: " + rules.size
            rulesBox.removeAllViews()
            rules.forEachIndexed { i, r ->
                val row = LinearLayout(ctx)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                val dot = View(ctx)
                val g = GradientDrawable()
                g.shape = GradientDrawable.OVAL
                g.setColor(Color.HSVToColor(floatArrayOf(r.sh, r.ss, max(r.sv, 0.2f))))
                dot.background = g
                row.addView(dot, LinearLayout.LayoutParams(px(22), px(22)))
                val arrow = tv("  ➜  ", 14f)
                row.addView(arrow)
                val dot2 = View(ctx)
                val g2 = GradientDrawable()
                g2.shape = GradientDrawable.OVAL
                g2.setColor(Color.HSVToColor(floatArrayOf(r.th, r.ts, max(r.tv, 0.1f))))
                dot2.background = g2
                row.addView(dot2, LinearLayout.LayoutParams(px(22), px(22)))
                val x = tv("   ✕ quitar", 12f, 0xFFFF8A94.toInt())
                x.isClickable = true
                x.setOnClickListener {
                    rules.removeAt(i)
                    refresh()
                }
                row.addView(x)
                rulesBox.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
        }

        iv.setOnTouchListener { v, ev ->
            if (ev.action == MotionEvent.ACTION_UP) {
                val o = original
                if (o != null && v.width > 0 && v.height > 0) {
                    val x = (ev.x / v.width * o.width).toInt().coerceIn(0, o.width - 1)
                    val y = (ev.y / v.height * o.height).toInt().coerceIn(0, o.height - 1)
                    val c = o.getPixel(x, y)
                    if ((c ushr 24) > 40) {
                        val hsv = FloatArray(3)
                        Color.colorToHSV(c, hsv)
                        src = hsv
                        target = null
                        refresh()
                    } else {
                        toast("Toca una parte del personaje, no el fondo vacio.")
                    }
                }
            }
            true
        }

        load()
        body.add(iv)
        body.add(info)

        val nav = LinearLayout(ctx)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.addView(button("‹", false) {
            index = (index - 1 + all.size) % all.size
            load()
            refresh()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val nl = LinearLayout.LayoutParams(0, -2, 1f)
        nl.leftMargin = px(8)
        nav.addView(button("›", false) {
            index = (index + 1) % all.size
            load()
            refresh()
        }, nl)
        body.add(nav)

        body.add(tv("COLOR NUEVO", 12f, SOFT))
        val sw = LinearLayout(ctx)
        sw.orientation = LinearLayout.HORIZONTAL
        swatchColors.forEachIndexed { i, col ->
            val dot = View(ctx)
            val g = GradientDrawable()
            g.shape = GradientDrawable.OVAL
            g.setColor(col)
            g.setStroke(px(2), 0x88FFFFFF.toInt())
            dot.background = g
            dot.isClickable = true
            dot.setOnClickListener {
                if (src == null) {
                    toast("Primero toca en la imagen la parte que quieres cambiar.")
                } else {
                    val hsv = FloatArray(3)
                    Color.colorToHSV(col, hsv)
                    target = hsv
                    refresh()
                }
            }
            val sp = LinearLayout.LayoutParams(px(36), px(36))
            sp.rightMargin = px(8)
            sw.addView(dot, sp)
        }
        val hs = HorizontalScrollView(ctx)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(sw)
        body.add(hs)

        body.add(tv("Parecido de color (mas alto = cambia mas tonos parecidos)", 12f, SOFT))
        val seek = SeekBar(ctx)
        seek.max = 55
        seek.progress = (tolerance - 5f).toInt()
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tolerance = 5f + p
                if (fromUser) refresh()
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        body.add(seek)

        body.add(button("+ Guardar esta zona y elegir otra", false) {
            val c = current()
            val t = target
            if (c == null || t == null) {
                toast("Toca una parte y elige un color primero.")
            } else {
                rules.add(Rule(c.sh, c.ss, c.sv, c.tolerance, t[0], t[1], t[2]))
                src = null
                target = null
                refresh()
            }
        })
        body.add(rulesBox)

        body.add(button("Guardar como pack", true) {
            val list = allRules()
            if (list.isEmpty()) {
                toast("Todavia no cambiaste ningun color.")
            } else {
                ask("Nombre del pack", "Por ejemplo: " + dir.name + " pelo azul", dir.name + " skin") { name ->
                    var n = 0
                    background({
                        val out = File(packsRoot, name)
                        out.mkdirs()
                        File(out, ".off").delete()
                        for (f in pngs(dir)) {
                            val b = BitmapFactory.decodeFile(f.absolutePath) ?: continue
                            savePng(recolor(b, list), File(out, f.name))
                            n++
                        }
                        applyPacks()
                    }, {
                        toast("Pack \"" + name + "\" guardado con " + n + " imagenes. Reiniciando el juego...")
                        onChanged()
                        showCaptures()
                    })
                }
            }
        })

        setScreen("Skin de " + dir.name, { showCaptures() }, body)
        refresh()
    }
}
