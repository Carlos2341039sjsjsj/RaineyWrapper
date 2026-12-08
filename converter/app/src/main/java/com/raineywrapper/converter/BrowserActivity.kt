package com.raineywrapper.converter

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Start screen: a file browser for picking a ROM. Also used, with [EXTRA_PICK_IMAGE],
 * to pick a cover image for the convert screen.
 */
class BrowserActivity : GamepadActivity() {

    companion object {
        const val EXTRA_PICK_IMAGE = "pick_image"
        const val EXTRA_START_DIR = "start_dir"
        const val RESULT_PATH = "path"
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
        const val PREFS = "browser"
        const val PREF_BG_MODE = "bg_mode"
        const val PREF_BG_DIM = "bg_dim"
        const val BG_CUSTOM = 100
        val BG_DIM_ALPHA = intArrayOf(0, 90, 150, 200)
        private val BG_DIM_NAMES = listOf("ninguna", "baja", "media", "alta")
        val BUILTIN_BG = listOf(
            "Rojo noche" to intArrayOf(Color.rgb(78, 16, 28), Color.rgb(36, 11, 18), Color.rgb(10, 6, 8)),
            "Azul profundo" to intArrayOf(Color.rgb(16, 46, 100), Color.rgb(10, 24, 56), Color.rgb(5, 8, 20)),
            "Atardecer" to intArrayOf(Color.rgb(138, 44, 74), Color.rgb(74, 30, 92), Color.rgb(18, 14, 46)),
            "Bosque" to intArrayOf(Color.rgb(22, 84, 62), Color.rgb(12, 46, 40), Color.rgb(5, 16, 16)),
            "Violeta" to intArrayOf(Color.rgb(92, 38, 142), Color.rgb(46, 20, 88), Color.rgb(12, 8, 28)),
            "Grafito" to intArrayOf(Color.rgb(58, 62, 72), Color.rgb(30, 32, 38), Color.rgb(10, 10, 12)),
        )
    }

    private class Entry(val file: File, val label: String, val isDir: Boolean)

    private val pickImage by lazy { intent.getBooleanExtra(EXTRA_PICK_IMAGE, false) }
    private lateinit var root: LinearLayout
    private lateinit var pathLabel: TextView
    private lateinit var list: ListView
    private var current: File? = null
    private var keyChecked = false
    private var translucentRows = false

    private val bgPrefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    private val pickBg = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val path = result.data?.getStringExtra(RESULT_PATH)?.takeIf { it.isNotEmpty() } ?: return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { saveCustomBackground(File(path)) }
            if (ok) {
                bgPrefs.edit().putInt(PREF_BG_MODE, BG_CUSTOM).apply()
                applyBackground()
            } else {
                toast("No se pudo usar esa imagen como fondo")
            }
        }
    }

    private fun bgDim() = bgPrefs.getInt(PREF_BG_DIM, 2).coerceIn(0, 3)

    /** Guarda una copia reducida (maximo 1600 px) para que el fondo no gaste memoria ni dependa del archivo original. */
    private fun saveCustomBackground(src: File): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(src.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            val limit = 1600
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= limit && bounds.outHeight / (sample * 2) >= limit) sample *= 2
            val decoded = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
            val big = maxOf(decoded.width, decoded.height)
            val bmp = if (big > limit) {
                val k = limit.toFloat() / big
                Bitmap.createScaledBitmap(decoded, (decoded.width * k).toInt().coerceAtLeast(1), (decoded.height * k).toInt().coerceAtLeast(1), true)
            } else decoded
            FileOutputStream(File(filesDir, "fondo.jpg")).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            true
        } catch (e: Throwable) {
            false
        }
    }

    private fun applyBackground() {
        val mode = bgPrefs.getInt(PREF_BG_MODE, 1)
        translucentRows = mode != 0
        when {
            mode == BG_CUSTOM -> {
                root.setBackgroundColor(Color.rgb(22, 11, 13))
                lifecycleScope.launch {
                    val bmp = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(File(filesDir, "fondo.jpg").path) }.getOrNull() }
                    if (bgPrefs.getInt(PREF_BG_MODE, 1) != BG_CUSTOM || bmp == null) return@launch
                    root.background = LayerDrawable(arrayOf(CropDrawable(bmp), ColorDrawable(Color.argb(BG_DIM_ALPHA[bgDim()], 0, 0, 0))))
                }
            }
            mode in 1..BUILTIN_BG.size ->
                root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, BUILTIN_BG[mode - 1].second)
            else -> root.setBackgroundColor(Color.rgb(22, 11, 13))
        }
        if (::list.isInitialized) (list.adapter as? EntryAdapter)?.let {
            it.translucent = translucentRows
            it.notifyDataSetChanged()
        }
    }

    private fun showBackgroundMenu() {
        val mode = bgPrefs.getInt(PREF_BG_MODE, 1)
        val names = mutableListOf((if (mode == 0) "● " else "") + "Sin fondo")
        BUILTIN_BG.forEachIndexed { i, b -> names += (if (mode == i + 1) "● " else "") + b.first }
        names += (if (mode == BG_CUSTOM) "● " else "") + "Mi imagen..."
        if (mode == BG_CUSTOM) names += "Oscuridad de la imagen: " + BG_DIM_NAMES[bgDim()]
        android.app.AlertDialog.Builder(this).setTitle("Fondo").setItems(names.toTypedArray()) { _, which ->
            when {
                which == 0 -> { bgPrefs.edit().putInt(PREF_BG_MODE, 0).apply(); applyBackground() }
                which <= BUILTIN_BG.size -> { bgPrefs.edit().putInt(PREF_BG_MODE, which).apply(); applyBackground() }
                which == BUILTIN_BG.size + 1 ->
                    pickBg.launch(Intent(this, BrowserActivity::class.java).putExtra(EXTRA_PICK_IMAGE, true))
                else -> { bgPrefs.edit().putInt(PREF_BG_DIM, (bgDim() + 1) % 4).apply(); applyBackground() }
            }
        }.show()
    }

    /** Dibuja la imagen llenando toda la vista, recortando lo que sobre (como un fondo de pantalla). */
    class CropDrawable(private val bmp: Bitmap) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f) return
            val k = maxOf(w / bmp.width, h / bmp.height)
            canvas.save()
            canvas.clipRect(bounds)
            canvas.translate(bounds.left + (w - bmp.width * k) / 2f, bounds.top + (h - bmp.height * k) / 2f)
            canvas.scale(k, k)
            canvas.drawBitmap(bmp, 0f, 0f, paint)
            canvas.restore()
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(8))
            setBackgroundColor(Color.rgb(22, 11, 13))
        }
        setContentView(root)
        applyBackground()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val parent = current?.parentFile
                if (parent != null && current !in storageRoots().map { it.second }) show(parent) else finish()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (!Environment.isExternalStorageManager()) showPermissionScreen() else showBrowser()
    }

    private fun showPermissionScreen() {
        root.removeAllViews()
        root.gravity = Gravity.CENTER
        root.addView(label("RaineyWrapper", 26f))
        root.addView(label(
            "\nConvierte tus ROMs en apps que abren directo en el juego.\n\n" +
                "Para encontrar ROMs e imagenes de portada en este dispositivo, RaineyWrapper necesita acceso a tus archivos.",
            16f, Palette.SUBTLE,
        ).apply { gravity = Gravity.CENTER })
        val allow = button("Permitir acceso a los archivos", primary = true, red = true) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        }
        root.addView(allow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)).apply { topMargin = dp(24) })
        defaultAction = allow
        allow.requestFocus()
    }

    private fun showBrowser() {
        if (::list.isInitialized && list.parent != null) {
            current?.let { show(it) } // refresh in case files changed
            return
        }
        root.removeAllViews()
        root.gravity = Gravity.NO_GRAVITY
        defaultAction = null

        root.addView(label(if (pickImage) "Elige una imagen de portada" else "RaineyWrapper  ·  elige un juego para convertir", 20f))
        pathLabel = label("", 13f, Palette.SUBTLE).apply { setPadding(0, dp(4), 0, dp(8)) }
        root.addView(pathLabel)

        val roots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((name, dir) in storageRoots()) {
            roots.addView(button(name, red = true) { show(dir) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(8) })
        }
        if (!pickImage) {
            roots.addView(button("Fondo", red = true) { showBackgroundMenu() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(8) })
        }
        if (pickImage) {
            roots.addView(button("Sin imagen (usar el titulo)", red = true) {
                setResult(RESULT_OK, Intent().putExtra(RESULT_PATH, ""))
                finish()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        }
        root.addView(HorizontalScrollView(this).apply { addView(roots) })

        list = ListView(this).apply {
            divider = null
            itemsCanFocus = false
            setSelector(android.R.color.transparent)
            setOnItemClickListener { _, _, position, _ ->
                val entry = adapter.getItem(position) as Entry
                if (entry.isDir) show(entry.file) else picked(entry.file)
            }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })

        val start = intent.getStringExtra(EXTRA_START_DIR)?.let(::File)?.takeIf { it.isDirectory }
            ?: getSharedPreferences(PREFS, MODE_PRIVATE).getString(prefKey(), null)?.let(::File)?.takeIf { it.isDirectory }
            ?: Environment.getExternalStorageDirectory()
        show(start)

        if (!pickImage && !keyChecked) {
            keyChecked = true
            lifecycleScope.launch {
                val origin = withContext(Dispatchers.IO) { runCatching { SigningKey.ensure(this@BrowserActivity) } }
                origin.onSuccess {
                    if (it == "imported") toast("Clave de firma importada de tu computadora. Los juegos hechos en ambos lados se pueden actualizar entre si.")
                    if (it == "restored") toast("Clave de firma recuperada de la copia de seguridad: tus juegos se pueden seguir actualizando.")
                    if (it == "generated") toast("Se creo la clave de firma de este dispositivo.")
                }.onFailure { toast("Problema con la clave de firma: ${it.message}") }
            }
        }
    }

    private fun prefKey() = if (pickImage) "last_image_dir" else "last_rom_dir"

    /** Internal storage plus any SD cards / USB drives. */
    private fun storageRoots(): List<Pair<String, File>> {
        val internal = Environment.getExternalStorageDirectory()
        val roots = mutableListOf("Almacenamiento interno" to internal)
        // Resolve aliases such as /storage/sdcard0 so each card is listed once, by its real path.
        val seen = mutableSetOf(internal.canonicalPath)
        File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" && it.canRead() }
            ?.map { it.canonicalFile }
            ?.filter { seen.add(it.path) }
            ?.sortedBy { it.path }
            ?.forEach { roots += "Tarjeta SD (${it.name})" to it }
        return roots
    }

    private fun show(dir: File) {
        current = dir
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(prefKey(), dir.absolutePath).apply()
        pathLabel.text = dir.absolutePath

        val allowed = if (pickImage) IMAGE_EXTENSIONS else Systems.supportedExtensions(this)
        val children = dir.listFiles().orEmpty().filter { !it.name.startsWith(".") }
        val dirs = children.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        // Disc tracks (Game.bin next to Game.cue) are picked through their .cue, so don't list them.
        val cueStems = children.filter { it.ext == "cue" }.map { it.nameWithoutExtension.lowercase() }.toSet()
        val files = children
            .filter { it.isFile && it.ext in allowed }
            // .exe solo cuenta si es el de un juego de RPG Maker VX Ace o de GameMaker (se ve por los archivos de al lado).
            .filter { pickImage || it.ext != "exe" || systemIdForExe(it) != null }
            .filterNot { it.ext in setOf("bin", "img", "iso") && it.nameWithoutExtension.lowercase() in cueStems }
            .sortedBy { it.name.lowercase() }

        val entries = mutableListOf<Entry>()
        val parent = dir.parentFile
        if (parent != null && dir !in storageRoots().map { it.second }) entries += Entry(parent, "⬆   ..", true)
        dirs.forEach { entries += Entry(it, "📁   ${it.name}", true) }
        files.forEach { entries += Entry(it, (if (pickImage) "🖼   " else "🎮   ") + "${it.name}    ·  ${formatSize(it.length())}", false) }
        if (entries.isEmpty() || (entries.size == 1 && parent != null)) {
            entries += Entry(dir, if (pickImage) "(no hay imagenes aqui)" else "(no hay ROMs aqui)", true)
        }

        list.adapter = EntryAdapter(this, entries).also { it.translucent = translucentRows }
        list.setSelection(0)
        list.requestFocus()
    }

    private fun picked(file: File) {
        if (pickImage) {
            setResult(RESULT_OK, Intent().putExtra(RESULT_PATH, file.absolutePath))
            finish()
        } else {
            startActivity(Intent(this, ConvertActivity::class.java).putExtra(ConvertActivity.EXTRA_ROM, file.absolutePath))
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private class EntryAdapter(context: Context, entries: List<Entry>) : ArrayAdapter<Entry>(context, 0, entries) {
        var translucent = false

        /** Fila con fondo oscuro translucido (si hay fondo) para que el texto se lea sobre cualquier imagen. */
        private fun rowBackground(): Drawable {
            val radius = context.dp(8).toFloat()
            val selected = GradientDrawable().apply { setColor(Color.rgb(120, 24, 34)); cornerRadius = radius }
            val normal = GradientDrawable().apply {
                setColor(if (translucent) Color.argb(120, 0, 0, 0) else Color.TRANSPARENT)
                cornerRadius = radius
            }
            val states = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_selected), selected)
                addState(intArrayOf(android.R.attr.state_activated), selected)
                addState(intArrayOf(android.R.attr.state_pressed), selected)
                addState(intArrayOf(), normal)
            }
            return InsetDrawable(states, 0, context.dp(2), 0, context.dp(2))
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(context).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
                isSingleLine = true
                background = android.graphics.drawable.StateListDrawable().apply {
                    val sel = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.rgb(120, 24, 34)); cornerRadius = context.dp(8).toFloat()
                    }
                    addState(intArrayOf(android.R.attr.state_selected), sel)
                    addState(intArrayOf(android.R.attr.state_activated), sel)
                    addState(intArrayOf(android.R.attr.state_pressed), sel)
                    addState(intArrayOf(), android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                }
            }
            view.text = getItem(position)!!.label
            view.background = rowBackground()
            view.setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
            return view
        }
    }
}
