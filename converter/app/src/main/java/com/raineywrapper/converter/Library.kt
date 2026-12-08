package com.raineywrapper.converter

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.lifecycleScope
import com.raineywrapper.patcher.ApkPatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Un juego creado con RaineyWrapper que esta instalado en el telefono. */
class GameApp(
    val pkg: String,
    val title: String,
    val system: String,
    val core: String,
    val versionCode: Long,
    val sourceDir: String,
    val installed: Boolean = true,
    /** Copia guardada del APK en /RaineyWrapper/juegos (sobrevive a borrar el juego o la app). */
    val saved: File? = null,
)

object Library {
    private const val GAME_DIR = "assets/game/"
    private val ICON = Regex("res/mipmap-[a-z0-9]+-v4/ic_launcher_(background|foreground)\\.png")

    /** Juegos instalados: paquetes com.raineywrapper.* que llevan assets/game/game.json dentro. */
    fun list(context: Context): List<GameApp> {
        val out = mutableListOf<GameApp>()
        val infos: List<PackageInfo> = context.packageManager.getInstalledPackages(0)
        for (p in infos) {
            val pkg = p.packageName
            if (!pkg.startsWith("com.raineywrapper.") || pkg == context.packageName || pkg == "com.raineywrapper.template") continue
            val dir = p.applicationInfo?.sourceDir ?: continue
            val json = runCatching {
                ZipFile(dir).use { z ->
                    val e = z.getEntry(GAME_DIR + "game.json") ?: return@use null
                    JSONObject(z.getInputStream(e).readBytes().toString(Charsets.UTF_8))
                }
            }.getOrNull() ?: continue
            out += GameApp(
                pkg, json.optString("title", pkg), json.optString("system"), json.optString("core"),
                PackageInfoCompat.getLongVersionCode(p), dir, installed = true, saved = savedFile(pkg),
            )
        }
        // Juegos que ya no estan instalados pero tienen copia guardada: se pueden volver a instalar.
        val have = out.map { it.pkg }.toSet()
        val pm = context.packageManager
        for (f in savedDir().listFiles(java.io.FileFilter { it.isFile && it.name.endsWith(".apk") }).orEmpty()) {
            val info = pm.getPackageArchiveInfo(f.path, 0) ?: continue
            if (info.packageName in have) continue
            val json = readGameJson(f.path) ?: continue
            out += GameApp(
                info.packageName, json.optString("title", info.packageName), json.optString("system"), json.optString("core"),
                PackageInfoCompat.getLongVersionCode(info), f.path, installed = false, saved = f,
            )
        }
        return out.sortedBy { it.title.lowercase() }
    }

    /** Hasta este tamano la copia se guarda sola; los juegos mas grandes tienen boton "Guardar copia". */
    const val AUTO_LIMIT = 300L shl 20

    fun savedDir(): File = File(Environment.getExternalStorageDirectory(), "RaineyWrapper/juegos").apply { mkdirs() }

    fun savedFile(pkg: String): File? = File(savedDir(), "$pkg.apk").takeIf { it.isFile }

    fun removeCopy(pkg: String) { savedFile(pkg)?.delete() }

    private fun readGameJson(path: String): JSONObject? = runCatching {
        ZipFile(path).use { z ->
            val e = z.getEntry(GAME_DIR + "game.json") ?: return@use null
            JSONObject(z.getInputStream(e).readBytes().toString(Charsets.UTF_8))
        }
    }.getOrNull()

    /** Copia el APK a la biblioteca guardada (via archivo temporal). false si no hay espacio o permiso. */
    fun saveCopy(context: Context, from: File, pkg: String): Boolean {
        val dir = savedDir()
        val tmp = File(dir, "$pkg.apk.tmp")
        return try {
            if (Converter.freeSpace(context) < from.length() + (100L shl 20)) return false
            from.copyTo(tmp, overwrite = true)
            val dst = File(dir, "$pkg.apk")
            dst.delete()
            tmp.renameTo(dst)
        } catch (e: Exception) {
            tmp.delete()
            false
        }
    }

    /** Un juego esta desactualizado si se creo antes de la ultima actualizacion de RaineyWrapper. */
    fun outdated(context: Context, game: GameApp): Boolean {
        val mine = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime / 60_000
        return game.versionCode < mine
    }

    /** Rehace el APK del juego con el reproductor nuevo, conservando juego, guardado de datos, icono y firma. */
    fun rebuild(context: Context, game: GameApp, status: (String, Float?) -> Unit): File {
        val needed = File(game.sourceDir).length() * 2 + (150L shl 20)
        val free = Converter.freeSpace(context)
        if (free < needed) {
            throw UserError("No hay espacio: actualizar ${game.title} necesita unos ${formatSize(needed)} y hay ${formatSize(free)} libres.")
        }
        status("Preparando ${game.title}…", null)
        val template = Converter.templateFile(context)
        val dir = File(context.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val unsigned = File(dir, "unsigned.apk")
        val signed = File(dir, game.pkg + ".apk")
        ZipFile(game.sourceDir).use { old ->
            val spec = ApkPatcher.Spec().apply {
                templatePackage = Converter.TEMPLATE_PACKAGE
                packageName = game.pkg
                label = game.title
                versionCode = (System.currentTimeMillis() / 60_000).toInt()
                versionName = "device"
                keepCore = game.core.ifEmpty { null }
                keepRuffle = game.system == "swf"
            }
            val entries = old.entries()
            while (entries.hasMoreElements()) {
                val e: ZipEntry = entries.nextElement()
                if (e.isDirectory) continue
                if (e.name.startsWith(GAME_DIR)) {
                    spec.assets.add(
                        ApkPatcher.Asset(e.name.removePrefix(GAME_DIR), e.size, e.method != ZipEntry.STORED) { old.getInputStream(e) },
                    )
                } else if (ICON.matches(e.name)) {
                    spec.replace[e.name] = old.getInputStream(e).use { it.readBytes() }
                }
            }
            ApkPatcher.patch(template, unsigned, spec) { done, total ->
                status("Actualizando ${game.title}… ${formatSize(done)} de ${formatSize(total)}", if (total > 0) done.toFloat() / total else null)
            }
        }
        status("Firmando ${game.title}…", null)
        SigningKey.ensure(context)
        val key = SigningKey.load(context)
        ApkPatcher.sign(unsigned, signed, key.key, key.certs)
        unsigned.delete()
        return signed
    }
}

/** Pantalla de inicio: los juegos que has creado, siempre a mano y actualizables. */
class LibraryActivity : GamepadActivity() {
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var statusText: TextView
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(22, 11, 13))
            addView(content)
        }
        setContentView(scroll)
        applyBackground()
    }

    override fun onResume() {
        super.onResume()
        if (!busy) render()
        autoSave()
    }

    @Volatile private var saving = false

    /** Guarda sola la copia de los juegos chicos que todavia no la tienen (o cuya copia quedo vieja). */
    private fun autoSave() {
        if (saving) return
        saving = true
        lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) {
                var count = 0
                runCatching {
                    for (g in Library.list(this@LibraryActivity)) {
                        if (!g.installed) continue
                        val file = File(g.sourceDir)
                        if (file.length() > Library.AUTO_LIMIT) continue
                        val old = g.saved?.let { packageManager.getPackageArchiveInfo(it.path, 0) }?.let { PackageInfoCompat.getLongVersionCode(it) }
                        if (old != null && old >= g.versionCode) continue
                        if (Library.saveCopy(this@LibraryActivity, file, g.pkg)) count++
                    }
                }
                count
            }
            saving = false
            if (n > 0 && !busy) render()
        }
    }

    private fun applyBackground() {
        val prefs = getSharedPreferences(BrowserActivity.PREFS, MODE_PRIVATE)
        val mode = prefs.getInt(BrowserActivity.PREF_BG_MODE, 1)
        val builtin = BrowserActivity.BUILTIN_BG
        when {
            mode == BrowserActivity.BG_CUSTOM -> lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching { android.graphics.BitmapFactory.decodeFile(File(filesDir, "fondo.jpg").path) }.getOrNull()
                } ?: return@launch
                val dim = BrowserActivity.BG_DIM_ALPHA[prefs.getInt(BrowserActivity.PREF_BG_DIM, 2).coerceIn(0, 3)]
                scroll.background = android.graphics.drawable.LayerDrawable(
                    arrayOf(BrowserActivity.CropDrawable(bmp), android.graphics.drawable.ColorDrawable(Color.argb(dim, 0, 0, 0))),
                )
            }
            mode in 1..builtin.size ->
                scroll.background = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR, builtin[mode - 1].second,
                )
        }
    }

    private fun render() {
        content.removeAllViews()
        content.addView(label("Mis juegos", 26f))
        content.addView(label("Los juegos que creas aparecen aqui y se guarda una copia: puedes borrarlos del telefono y volver a instalarlos cuando quieras. Al actualizar RaineyWrapper, tocas Actualizar y se rehacen sin perder el juego ni tus partidas.", 13f, Palette.SUBTLE).apply { setPadding(0, dp(2), 0, dp(12)) })

        val games = Library.list(this)
        val old = games.filter { Library.outdated(this, it) }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(button("+ Nuevo juego", primary = true) { startActivity(Intent(this, BrowserActivity::class.java)) },
            LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(10) })
        if (old.isNotEmpty()) {
            top.addView(button("Actualizar todos (${old.size})", red = true) { updateAll(old) }, LinearLayout.LayoutParams(0, dp(52), 1f))
        }
        for (i in 0 until top.childCount) (top.getChildAt(i) as? android.widget.Button)?.let { compact(it) }
        content.addView(top)

        statusText = label("", 13f, Palette.SUBTLE).apply { setPadding(0, dp(10), 0, dp(4)); visibility = View.GONE }
        content.addView(statusText)

        if (games.isEmpty()) {
            content.addView(label("Todavia no hay juegos. Toca \"+ Nuevo juego\", elige una ROM y se instalara; luego aparecera aqui.", 15f, Palette.SUBTLE).apply { setPadding(0, dp(24), 0, 0) })
            return
        }
        for (g in games) content.addView(row(g, g in old))
    }

    private fun compact(b: android.widget.Button) {
        b.textSize = 13f
        b.setPadding(dp(4), 0, dp(4), 0)
        b.maxLines = 1
    }

    private fun row(g: GameApp, outdated: Boolean): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.argb(150, 20, 20, 26)); cornerRadius = dp(12).toFloat()
            }
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val icon = ImageView(this).apply {
            runCatching {
                if (g.installed) setImageDrawable(packageManager.getApplicationIcon(g.pkg))
                else packageManager.getPackageArchiveInfo(g.sourceDir, 0)?.applicationInfo?.let { ai ->
                    ai.sourceDir = g.sourceDir
                    ai.publicSourceDir = g.sourceDir
                    setImageDrawable(ai.loadIcon(packageManager))
                }
            }
        }
        head.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        texts.addView(label(g.title, 17f))
        val state = when {
            !g.installed -> "No instalado" + (if (outdated) " (version vieja: toca Actualizar)" else "")
            outdated -> "Desactualizado: toca Actualizar"
            else -> "Al dia"
        } + (g.saved?.let { " · copia guardada (${formatSize(it.length())})" } ?: "")
        texts.addView(label(state, 12f, if (outdated) Palette.ERROR else Palette.SUBTLE))
        head.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(head)
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        buttons.addView(button(if (g.installed) "Jugar" else "Instalar", primary = true) {
            if (g.installed) packageManager.getLaunchIntentForPackage(g.pkg)?.let { startActivity(it) } else installSaved(g)
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
        buttons.addView(button(if (outdated) "Actualizar" else "Reinstalar") { updateAll(listOf(g)) },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
        buttons.addView(
            if (g.installed) button("Borrar", red = true) {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${g.pkg}")))
            } else button("Quitar copia", red = true) {
                Library.removeCopy(g.pkg)
                render()
            },
            LinearLayout.LayoutParams(0, dp(46), 1f),
        )
        for (i in 0 until buttons.childCount) (buttons.getChildAt(i) as? android.widget.Button)?.let { compact(it) }
        box.addView(buttons)
        if (g.installed) {
            val extra = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
            val b = if (g.saved == null) button("Guardar copia (${formatSize(File(g.sourceDir).length())})") { saveNow(g) }
            else button("Quitar copia guardada") { Library.removeCopy(g.pkg); render() }
            compact(b)
            extra.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
            box.addView(extra)
        }
        return box.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        }
    }

    private fun installSaved(g: GameApp) {
        if (busy) return
        busy = true
        statusText.visibility = View.VISIBLE
        statusText.text = "Instalando ${g.title}…"
        lifecycleScope.launch {
            val r = runCatching { Installer.install(this@LibraryActivity, File(g.sourceDir), g.pkg) { } }
            busy = false
            render()
            val failure = r.exceptionOrNull()?.message ?: (r.getOrNull() as? Installer.Result.Failure)?.message
            if (failure != null) {
                statusText.visibility = View.VISIBLE
                statusText.setTextColor(Palette.ERROR)
                statusText.text = "${g.title}: $failure"
            }
        }
    }

    private fun saveNow(g: GameApp) {
        if (busy) return
        busy = true
        statusText.visibility = View.VISIBLE
        statusText.text = "Guardando copia de ${g.title}…"
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Library.saveCopy(this@LibraryActivity, File(g.sourceDir), g.pkg) }
            busy = false
            render()
            statusText.visibility = View.VISIBLE
            statusText.text = if (ok) "✓ Copia de ${g.title} guardada." else "No se pudo guardar la copia (falta espacio o el permiso de archivos)."
        }
    }

    private fun updateAll(games: List<GameApp>) {
        if (busy) return
        busy = true
        statusText.visibility = View.VISIBLE
        lifecycleScope.launch {
            val problems = mutableListOf<String>()
            for (g in games) {
                var apk: File? = null
                try {
                    apk = withContext(Dispatchers.IO) {
                        Library.rebuild(this@LibraryActivity, g) { t, _ -> runOnUiThread { statusText.text = t } }
                    }
                    statusText.text = "Instalando ${g.title}…"
                    val r = Installer.install(this@LibraryActivity, apk, g.pkg) { }
                    if (r is Installer.Result.Success) {
                        val built: File = apk!!
                        if (g.saved != null || built.length() <= Library.AUTO_LIMIT) {
                            statusText.text = "Guardando copia de ${g.title}…"
                            withContext(Dispatchers.IO) { Library.saveCopy(this@LibraryActivity, built, g.pkg) }
                        }
                    }
                    if (r is Installer.Result.Failure) {
                        problems += "${g.title}: ${r.message}\n\nSi habla de otra clave/firma: ese juego se creo con una clave distinta. Borralo (se pierden sus partidas) y crealo de nuevo; los que crees desde ahora se podran actualizar siempre."
                    }
                } catch (e: UserError) {
                    problems += "${g.title}: ${e.message}"
                } catch (e: Exception) {
                    problems += "${g.title}: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    withContext(Dispatchers.IO) { apk?.delete(); File(cacheDir, "update").deleteRecursively() }
                }
            }
            busy = false
            render()
            if (problems.isNotEmpty()) {
                statusText.visibility = View.VISIBLE
                statusText.setTextColor(Palette.ERROR)
                statusText.text = problems.joinToString("\n\n")
            } else {
                statusText.visibility = View.VISIBLE
                statusText.text = "✓ Todo actualizado."
            }
        }
    }
}
