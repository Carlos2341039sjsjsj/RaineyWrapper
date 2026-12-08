package com.raineywrapper.converter

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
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
                PackageInfoCompat.getLongVersionCode(p), dir,
            )
        }
        return out.sortedBy { it.title.lowercase() }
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
        content.addView(label("Los juegos que creas aparecen aqui. Cuando actualices RaineyWrapper, tocas Actualizar y se rehacen sin perder el juego ni tus partidas.", 13f, Palette.SUBTLE).apply { setPadding(0, dp(2), 0, dp(12)) })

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
            runCatching { setImageDrawable(packageManager.getApplicationIcon(g.pkg)) }
        }
        head.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        texts.addView(label(g.title, 17f))
        texts.addView(label(if (outdated) "Desactualizado: toca Actualizar" else "Al dia", 12f, if (outdated) Palette.ERROR else Palette.SUBTLE))
        head.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(head)
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        buttons.addView(button("Jugar", primary = true) {
            packageManager.getLaunchIntentForPackage(g.pkg)?.let { startActivity(it) }
        }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
        buttons.addView(button(if (outdated) "Actualizar" else "Reinstalar") { updateAll(listOf(g)) },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
        buttons.addView(button("Borrar", red = true) {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${g.pkg}")))
        }, LinearLayout.LayoutParams(0, dp(46), 1f))
        for (i in 0 until buttons.childCount) (buttons.getChildAt(i) as? android.widget.Button)?.let { compact(it) }
        box.addView(buttons)
        return box.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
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
