package com.raineywrapper.player

import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroView.GLRetroEvents
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class GameActivity : ComponentActivity() {

    companion object {
        private const val TAG = "RaineyWrapper"
        private const val SRAM_AUTOSAVE_MS = 30_000L
        private const val PREFS = "player"
        private const val PREF_TOUCH = "touch_controls"
        private const val PREF_FILTER = "screen_filter"
        private const val PREF_RESOLUTION = "resolution_level"
  const val PREF_MULTIPLAYER = "multiplayer_level"
  const val PREF_DOLPHIN_OPT = "dolphin_opt_level"
        private const val PREF_WII_CONTROLLER = "wii_controller"
        private const val PREF_FPS = "fps_counter"
        private const val PREF_PAD_MODE = "pad_mode"
        private const val PREF_MOD_PATH = "mod_path"
        private const val PREF_PSP_GFX = "psp_gfx_level"
        private const val PREF_PS2_OPT = "ps2_opt_level"
        private const val PREF_AUTO_OPT = "auto_optimize"
        private const val PREF_DOLPHIN_CLOCK = "dolphin_clock_level"
        private const val PREF_PSP_FS = "psp_frameskip_level"
        private const val PREF_PSP_CHEATS = "psp_cheats"
        private const val PREF_NET_SCAN = "psp_net_scan"
        private const val PREF_AUDIO_API = "audio_api"
        private const val PREF_AUDIO_SOFT = "audio_soft2"
        private const val PREF_AUDIO_BUF = "audio_buf"
        private const val PREF_N64_OPT = "n64_opt_level"
        private const val PREF_MOVED_PATH = "moved_path"
        private const val PREF_MOVED_FROM = "moved_from"
        private const val PREF_ASKED_MOVE = "asked_move"
        private const val PREF_MOD_TEX = "mod_textures"
        private const val PREF_PSP_BACKEND = "psp_backend"
        private const val PREF_BACKEND_TRIAL = "psp_backend_trial"
        private const val PREF_MP_IP = "mp_server_ip"
        private const val PREF_MP_MAC = "mp_mac"
        private const val PREF_LITE = "lite_mode"
        private const val PREF_REC = "rec_mode"
        private const val PREF_TILT = "tilt_mode"
        private const val PREF_3DS_STARTING = "3ds_starting"
        private const val PREF_3DS_FAILS = "3ds_start_fails"
        private const val PREF_REC_PREV_LITE = "rec_prev_lite"
        private const val PREF_REC_PREV_FPS = "rec_prev_fps"
        private const val PREF_REC_PREV_PANEL = "rec_prev_panel"
        private const val PREF_REC_PREV_SUST = "rec_prev_sust"
        private const val PREF_SUSTAINED = "sustained_perf"
        private const val PREF_LITE_ASKED = "lite_asked"
        private const val PREF_GPU_TIER = "gpu_tier"
        private const val PREF_LITE_PLUS = "lite_plus"
        private const val PREF_LAUNCHER = "launcher_on"
        private const val PREF_PERF_PANEL = "perf_panel"
        private const val PREF_FRAME_LIMIT = "frame_limit_hz"
        private const val PREF_SKIP_LAUNCHER = "skip_launcher_once"
        private const val PREF_DS_LAND = "ds_landscape"
        private const val PREF_DS_PERF = "ds_perf_high"
        private const val PREF_DS_SOUND = "ds_sound_level"
        private const val PREF_DS_WFC = "ds_wfc_server"
        private const val PREF_DS_ONE = "ds_one_screen"
        private const val PREF_3DS_FLIP_MODE = "flip_mode_3ds"
        private const val PREF_SCREEN_SIZE = "screen_size"
        private const val PREF_RES_SCALE = "res_scale"
        private const val PREF_MINI_SIZE = "mini_size"
        private const val PREF_MINI_POS = "mini_pos"
        private const val PREF_MINI_X = "mini_x"
        private const val PREF_MINI_Y = "mini_y"
        private const val PREF_MINI_FW = "mini_fw"
    }

    private lateinit var container: FrameLayout
    private var redirected = false
    private lateinit var config: GameConfig
    private lateinit var saves: SaveStore
    private lateinit var menu: GameMenu
    private var retroView: GLRetroView? = null
    private var gamepad: GamepadInput? = null
    private var overlay: TouchOverlay? = null
    private var message: View? = null
    private var fpsLabel: TextView? = null
    private var starting = false

    /** True once the core has loaded the game; SRAM and states can't be touched before that. */
    private var gameRunning = false

    /** Resolution level the core was started with; a different saved level needs a restart. */
    private var startedResolution = 0

    /** Wii controller the core was started with; like resolution, a change needs a restart. */
    private var startedMultiplayer = 0
    private var startedDolphin = 1
    private var startedPspGfx = 0
    private var startedPs2 = 1
    private var perfWatch: PerfWatch? = null
    private var perfPillCount = 0
    private var startedPspFs = 0
    private var startedN64 = 0
    private var currentRom: File? = null
    private var startedPspBackend = 0
    private var startedWiiController = WiiController.NUNCHUK
    private var startedAzaharApi = 0

    /** Physical Start/Select currently held, for the Start+Select menu shortcut. */
    private val heldCombo = mutableSetOf<Int>()

    /** Elegir el archivo del juego cuando el APK (enlazado) se paso a otro telefono y la ruta original no existe. */
    private val pickRom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val path = pathFromUri(uri)
        if (path == null || !File(path).isFile) {
            toast("No pude leer la ruta de ese archivo. Elige el juego desde el almacenamiento interno o la tarjeta SD (carpeta Download o similar).")
            return@registerForActivityResult
        }
        GameConfig.saveOverride(this, path)
        config = GameConfig.load(this)
        clearMessage()
        prepareAndStart()
    }

    private fun pathFromUri(uri: Uri): String? {
        try {
            if (uri.authority == "com.android.externalstorage.documents") {
                val parts = DocumentsContract.getDocumentId(uri).split(":", limit = 2)
                if (parts.size != 2) return null
                val base = if (parts[0] == "primary") Environment.getExternalStorageDirectory().path else "/storage/" + parts[0]
                return base + "/" + parts[1]
            }
            if (uri.authority == "com.android.providers.downloads.documents") {
                val id = DocumentsContract.getDocumentId(uri)
                if (id.startsWith("raw:")) return id.removePrefix("raw:")
            }
            contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0)
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun showMissingRom() {
        showMessage(
            "No encuentro el archivo del juego:\n${config.rom}\n\n" +
                "Si te pasaron este juego, elige el archivo del juego (la ISO) que tienes en tu telefono. Tiene que ser el mismo juego. " +
                "Se recuerda la ruta que elijas. Con Atras sales.",
            "Elegir archivo del juego",
        ) { pickRom.launch(arrayOf("*/*")) }
    }

    private val pickMod = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importMod(uri)
    }
    private var skinKey: String? = null
    private val pickSkin = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val k = skinKey
        if (uri != null && k != null) overlay?.applySkin(k, uri)
    }
    private val pickStartSound = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val ok = AudioPack.importStart(this, uri)
            Toast.makeText(this, if (ok) "Sonido de inicio guardado. Suena al abrir el juego" else "No se pudo usar ese archivo (maximo 40 MB)", Toast.LENGTH_LONG).show()
            menu.refresh()
        }
    }
    private val pickSave = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importSave(uri)
    }
    private val pickModZip = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importModZip(uri)
    }
    private val pickPatch = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) applyPatch(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try { System.loadLibrary("c++_shared") } catch (e: Throwable) { android.util.Log.w("Rainey", "c++_shared no cargo: $e") }
        super.onCreate(savedInstanceState)
        CrashLogger.install(this)
        // Juegos web: los abre otra pantalla, sin nucleo libretro.
        // rpgmv = RPG Maker MV/MZ (carpeta local), unityweb = juego de Unity que se abre desde un enlace.
        val webScreen = try {
            when (GameConfig.load(this).system) {
                "rpgmv", "swf" -> WebGameActivity::class.java
                "unityweb" -> UrlGameActivity::class.java
                else -> null
            }
        } catch (e: Exception) { null }
        if (webScreen != null) {
            redirected = true
            startActivity(Intent(this, webScreen))
            finish()
            return
        }
        installCrashLog()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applySustained()
        preferSixtyHz()
        container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(container)
        enterImmersiveMode()

        config = GameConfig.load(this)
        if (isDualScreen() && !dsLandscape()) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        saves = SaveStore(this)
        PpssppMultiplayer.customIp = prefs().getString(PREF_MP_IP, null)
        PpssppMultiplayer.mac = prefs().getString(PREF_MP_MAC, null) ?: newMac()
        revertFailedBackendTrial()
        revertFailedAzaharTrial()
        markAzaharTrial()
        menu = GameMenu(this, config.title).apply { setItems(menuItems()) }
        if (savedInstanceState == null) AudioPack.playStart(this)
    }

    /** Writes uncaught Java/Kotlin errors to Download/RaineyWrapper-crash.txt (falls back to the app's own folder). */
    private fun installCrashLog() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val text = "== " + java.util.Date() + " " + packageName + "\n" + Log.getStackTraceString(e) + "\n"
                val dirs = listOfNotNull(File(Environment.getExternalStorageDirectory(), "Download"), getExternalFilesDir(null))
                for (dir in dirs) {
                    try {
                        File(dir, "RaineyWrapper-crash.txt").appendText(text)
                        break
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }

    override fun onResume() {
        super.onResume()
        startTilt()
        if (redirected || retroView != null || starting) return
        if (launcherState == 0) {
            if (prefs().getBoolean(PREF_SKIP_LAUNCHER, false)) {
                prefs().edit().putBoolean(PREF_SKIP_LAUNCHER, false).commit()
                launcherState = 2
            } else if (!launcherEnabled()) {
                launcherState = 2
            } else {
                launcherState = 1
            }
        }
        if (launcherState == 1) {
            showLauncher()
            return
        }
        prepareAndStart()
    }

    private var launcherState = 0   // 0 sin decidir, 1 mostrando, 2 ya se pulso Jugar (o desactivada)
    private var launcherView: View? = null

    private fun launcherEnabled() = prefs().getBoolean(PREF_LAUNCHER, true)

    private fun systemLabel(): String = when (config.system) {
        "nds" -> "Nintendo DS"
        "3ds" -> "Nintendo 3DS"
        "psp" -> "PSP"
        "gamecube", "gc" -> "GameCube"
        "wii" -> "Wii"
        "n64" -> "Nintendo 64"
        else -> config.system.uppercase()
    }

    /** Pantalla de inicio (estilo launcher): titulo y Jugar a la izquierda; estado del juego y opciones a la derecha. */
    private fun showLauncher() {
        launcherView?.let { container.removeView(it) }
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF0B0C12.toInt())
        val cover = runCatching {
            assets.open("game/cover.jpg").use { android.graphics.BitmapFactory.decodeStream(it) }
        }.getOrNull()
        if (cover != null) {
            root.addView(android.widget.ImageView(this).apply {
                setImageBitmap(cover)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(-1, -1))
        } else runCatching {
            val icon = packageManager.getApplicationIcon(packageName)
            val big = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, 64, 64)
            icon.draw(android.graphics.Canvas(big))
            val tiny = android.graphics.Bitmap.createScaledBitmap(big, 12, 12, true)
            root.addView(android.widget.ImageView(this).apply {
                setImageBitmap(tiny)
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(View(this).apply {
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                if (cover != null) intArrayOf(0xE8000000.toInt(), 0x8C000000.toInt(), 0x4D000000)
                else intArrayOf(0xCC000000.toInt(), 0x66000000, 0x99000000.toInt()),
            )
        }, FrameLayout.LayoutParams(-1, -1))

        fun glass() = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = px(18).toFloat()
            setColor(if (cover != null) 0x66000000 else 0x17FFFFFF)
            setStroke(px(1), 0x29FFFFFF)
        }
        fun tv(text: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = size
        }
        fun section(text: String) = tv(text, 11f, 0x99FFFFFF.toInt()).apply { setPadding(px(4), px(10), 0, px(6)) }
        fun row(title: String, sub: String, action: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(18), px(12), px(18), px(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            val col = LinearLayout(this@GameActivity).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(title, 15f))
            col.addView(tv(sub, 11.5f, 0x99FFFFFF.toInt()))
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv("\u203A", 20f, 0x88FFFFFF.toInt()))
        }

        // izquierda
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        left.addView(tv(config.title, 30f).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
        left.addView(tv("Juego convertido con RaineyWrapper \u00B7 " + systemLabel(), 14f, 0xA6FFFFFF.toInt()).apply {
            setPadding(0, px(6), 0, px(22))
        })
        val play = TextView(this).apply {
            text = "Jugar"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            isFocusable = true
            isClickable = true
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_focused),
                    android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = px(40).toFloat(); setColor(0xFF4A9BFF.toInt()); setStroke(px(3), Color.WHITE)
                    },
                )
                addState(
                    intArrayOf(),
                    android.graphics.drawable.GradientDrawable().apply { cornerRadius = px(40).toFloat(); setColor(0xFF1A82FF.toInt()) },
                )
            }
            setOnClickListener {
                launcherView?.let { container.removeView(it) }
                launcherView = null
                launcherState = 2
                prepareAndStart()
            }
        }
        left.addView(play, LinearLayout.LayoutParams(px(200), px(48)))
        left.addView(tv(
            "Proyecto no oficial, sin vinculo con Nintendo ni con ninguna otra empresa. " +
                "Ningun archivo del juego acompana esta aplicacion; usa tu propia copia.",
            10.5f, 0x80FFFFFF.toInt(),
        ).apply { setPadding(0, px(22), 0, 0) }, LinearLayout.LayoutParams(px(300), -2))

        // derecha
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        right.addView(section("DATOS DEL JUEGO"))
        val data = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(14), px(18), px(14))
            background = glass()
        }
        val needsPermission = config.linked && !Environment.isExternalStorageManager()
        val romFile = File(config.rom)
        when {
            config.external.isNotEmpty() -> data.addView(tv("Se abre en el emulador que tengas instalado.", 14f))
            needsPermission -> {
                data.addView(tv("Falta el permiso de archivos.", 14.5f))
                data.addView(tv("Este juego se lee desde su carpeta y hace falta dar acceso a los archivos.", 11.5f, 0x99FFFFFF.toInt()).apply { setPadding(0, px(4), 0, px(8)) })
                data.addView(tv("Dar permiso", 13f, 0xFF7EA0FF.toInt()).apply {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                    }
                })
            }
            config.linked -> {
                val found = romFile.exists()
                data.addView(tv(if (found) "Juego encontrado." else "No se encontro el archivo del juego.", 14.5f))
                data.addView(tv(config.rom, 10.5f, 0x99FFFFFF.toInt()).apply {
                    typeface = android.graphics.Typeface.MONOSPACE
                    setPadding(0, px(4), 0, px(8))
                })
                data.addView(tv("Copiar ruta", 13f, 0xFF7EA0FF.toInt()).apply {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("ruta", config.rom))
                        toast("Ruta copiada")
                    }
                })
            }
            else -> data.addView(tv("Juego incluido en la app.", 14.5f))
        }
        right.addView(data, LinearLayout.LayoutParams(-1, -2))
        right.addView(section("APLICACION"))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glass() }
        list.addView(row("Partidas guardadas", "Exportar e importar tus partidas.") { showSlots(false) })
        list.addView(row("Rendimiento", "RAM, temperatura y nivel de tu equipo.") { showDeviceInfo() })
        list.addView(row("Ajustes del juego", "Pantalla, rendimiento, controles y mas.") { showSettings() })
        right.addView(list, LinearLayout.LayoutParams(-1, -2))

        val landscape = resources.displayMetrics.widthPixels >= resources.displayMetrics.heightPixels
        val content = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(px(34), px(18), px(26), px(18))
        }
        if (landscape) {
            content.addView(left, LinearLayout.LayoutParams(0, -1, 0.9f))
            content.addView(ScrollView(this).apply { addView(right) }, LinearLayout.LayoutParams(0, -1, 1.1f))
        } else {
            content.addView(left, LinearLayout.LayoutParams(-1, -2))
            content.addView(ScrollView(this).apply { addView(right) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        launcherView = root
        container.addView(root, FrameLayout.LayoutParams(-1, -1))
        play.requestFocus()
    }


    private var settingsView: View? = null

    /** Ajustes del juego (estilo del port de Strikers): menu lateral por categorias + tarjetas con interruptores. */
    private var pauseSettings = false

    private fun showSettings(startTab: Int = 0, paused: Boolean = false) {
        settingsView?.let { container.removeView(it) }
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val base = listOf("Pantalla", "Rendimiento", "Controles", "Juego", "Acerca de")
        val tabs = if (paused) listOf("Pausa") + base else base
        val pauseKeys = listOf("resume", "edit controls", "save state", "load state", "partidas guardadas", "reset game",
            "editar mini", "mi dispositivo", "patch game", "import mod", "import save", "back to original", "game is stored",
            "move game", "restart", "quit", "probar sonido", "quitar sonido", "asistente multijugador", "red psp - ip")
        fun tr(n: String) = when (n.lowercase()) {
            "resume" -> "Continuar"
            "edit controls" -> "Editar controles en pantalla"
            "save state" -> "Guardar partida"
            "load state" -> "Cargar partida"
            "reset game" -> "Reiniciar el juego"
            "quit" -> "Salir"
            else -> n
        }
        var tab = startTab
        val root = FrameLayout(this)
        root.setBackgroundColor(if (paused) 0xE6090A10.toInt() else 0xF2090A10.toInt())
        root.isClickable = true

        fun tv(text: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = size
        }
        fun glass() = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = px(16).toFloat()
            setColor(0x1AFFFFFF)
            setStroke(px(1), 0x29FFFFFF)
        }
        fun toggle(on: Boolean): View {
            val box = FrameLayout(this)
            box.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = px(14).toFloat()
                setColor(if (on) 0xFF1A82FF.toInt() else 0x44FFFFFF)
            }
            val knob = View(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
            }
            box.addView(knob, FrameLayout.LayoutParams(px(20), px(20), Gravity.CENTER_VERTICAL or (if (on) Gravity.END else Gravity.START)).apply {
                setMargins(px(4), 0, px(4), 0)
            })
            return box
        }

        val sidebar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(tabBox) }
        val pane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val paneScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(pane) }

        // Categoria de cada opcion del menu, segun su texto.
        fun tabOf(label: String): Int {
            val l = label.lowercase()
            return when {
                listOf("screen filter", "filtro de pantalla", "resolution", "resolución", "límite", "resolucion", "pantalla ds", "pantallas ds", "tamano", "mini pantalla",
                    "invertir", "renderer", "texturas", "psp graphics", "psp graficos").any { l.startsWith(it) } -> 0
                listOf("modo ", "ligero", "rendimiento", "ds rendimiento", "3ds rendimiento", "3ds reloj", "3ds modelo", "reloj cpu", "optimize",
                    "n64", "psp salto", "psp backend", "fps", "contador de fps", "optimizacion", "panel de", "auto-optimizar", "registro de rendimiento").any { l.startsWith(it) } -> 1
                listOf("touch controls", "controles en pantalla", "controllers", "mandos", "wii controller", "mando wii", "estilo de controles").any { l.startsWith(it) } -> 2
                else -> 3
            }
        }
        // No tienen sentido antes de arrancar el juego (necesitan la partida en marcha o la pantalla del juego).
        val skip = listOf("resume", "continuar", "edit controls", "editar controles", "editar mini", "patch game", "aplicar parche", "import mod", "importar mod", "import save", "importar partida", "load game", "cargar otro juego",
            "back to original", "game is stored", "move game", "probar sonido", "quitar sonido", "asistente multijugador",
            "red psp - ip", "restart game", "restart ", "reinicia el juego", "save state", "load state", "guardado rapido", "cargar guardado", "reset game", "reiniciar juego", "volver al juego", "partidas guardadas", "mi dispositivo",
            "resolution:", "3ds resolucion", "resolucion de pantalla")

        fun rebuild() {
            sidebar.removeAllViews()
            sidebar.addView(tv("Ajustes", 22f).apply {
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(px(6), 0, 0, px(8))
            })
            sidebar.addView(tabScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            tabBox.removeAllViews()
            tabs.forEachIndexed { i, name ->
                tabBox.addView(tv(name, 15f, if (i == tab) Color.WHITE else 0x99FFFFFF.toInt()).apply {
                    setPadding(px(16), px(9), px(12), px(9))
                    isClickable = true
                    isFocusable = true
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = px(12).toFloat()
                        setColor(if (i == tab) 0x2EFFFFFF else Color.TRANSPARENT)
                    }
                    setOnClickListener { tab = i; rebuild() }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(4) })
            }
            sidebar.addView(TextView(this).apply {
                text = "Hecho"
                setTextColor(Color.WHITE)
                textSize = 15f
                gravity = Gravity.CENTER
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                isClickable = true
                isFocusable = true
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = px(40).toFloat(); setColor(0xFF1A82FF.toInt()) }
                setOnClickListener { closeSettings() }
            }, LinearLayout.LayoutParams(-1, px(42)).apply { topMargin = px(8) })

            pane.removeAllViews()
            val cat = if (paused) tab - 1 else tab
            if (cat == 4) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(18), px(14), px(18), px(14))
                    background = glass()
                }
                card.addView(tv(config.title, 16f))
                card.addView(tv("Juego convertido con RaineyWrapper · " + systemLabel(), 12f, 0x99FFFFFF.toInt()).apply { setPadding(0, px(4), 0, px(10)) })
                card.addView(tv("Rendimiento y datos de tu equipo", 14f, 0xFF7EA0FF.toInt()).apply {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { showDeviceInfo() }
                })
                pane.addView(card, LinearLayout.LayoutParams(-1, -2))
                pane.addView(tv(
                    "Proyecto no oficial, sin vinculo con Nintendo ni con ninguna otra empresa. " +
                        "Ningun archivo del juego acompana esta aplicacion; usa tu propia copia.",
                    11f, 0x80FFFFFF.toInt(),
                ).apply { setPadding(px(6), px(10), px(6), 0) })
                return
            }
            val items = menuItems().filter { item ->
                val label = item.label()
                if (cat == -1) pauseKeys.any { label.lowercase().startsWith(it) }
                else skip.none { label.lowercase().startsWith(it) } && tabOf(label) == cat
            }
            if (items.isEmpty()) {
                pane.addView(tv("No hay opciones en esta seccion para este juego.", 13f, 0x99FFFFFF.toInt()).apply { setPadding(px(6), px(6), 0, 0) })
                return
            }
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glass() }
            items.forEachIndexed { idx, item ->
                val label = item.label()
                val cut = label.indexOf(": ")
                val name = tr(if (cut > 0) label.substring(0, cut) else label)
                val value = if (cut > 0) label.substring(cut + 2) else ""
                val low = value.lowercase()
                val isSwitch = low == "si" || low == "no" || low == "on" || low == "off"
                val enabled = item.enabled()
                val line = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(18), px(14), px(18), px(14))
                    isClickable = enabled
                    isFocusable = enabled
                    alpha = if (enabled) 1f else 0.4f
                    setOnClickListener {
                        item.action()
                        if (paused && !menu.isOpen) {
                            closeSettings()
                            return@setOnClickListener
                        }
                        postDelayed({ if (settingsView != null) rebuild() }, 200)
                    }
                }
                line.addView(tv(name, 15f), LinearLayout.LayoutParams(0, -2, 1f))
                when {
                    isSwitch -> line.addView(toggle(low == "si" || low == "on"), LinearLayout.LayoutParams(px(46), px(28)))
                    value.isNotEmpty() -> line.addView(tv(value, 13f, 0x99FFFFFF.toInt()).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(-2, -2))
                }
                card.addView(line, LinearLayout.LayoutParams(-1, -2))
                if (idx < items.size - 1) card.addView(View(this).apply { setBackgroundColor(0x1FFFFFFF) }, LinearLayout.LayoutParams(-1, 1))
            }
            pane.addView(card, LinearLayout.LayoutParams(-1, -2))
            pane.addView(tv("Los cambios que necesitan reiniciar reinician el juego solos.", 11f, 0x80FFFFFF.toInt()).apply { setPadding(px(6), px(10), px(6), 0) })
        }
        rebuild()
        settingsRefresh = { rebuild() }

        val landscape = resources.displayMetrics.widthPixels >= resources.displayMetrics.heightPixels
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(26), px(12), px(26), px(12))
        }
        content.addView(sidebar, LinearLayout.LayoutParams(if (landscape) px(190) else px(130), -1))
        content.addView(paneScroll, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = px(18) })
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        settingsView = root
        container.addView(root, FrameLayout.LayoutParams(-1, -1))
    }

    private fun closeSettings() {
        pauseSettings = false
        settingsRefresh = null
        settingsView?.let { container.removeView(it) }
        settingsView = null
        if (menu.isOpen) closeMenu()
    }

    private fun prepareAndStart() {
        if (config.linked && !Environment.isExternalStorageManager()) {
            showMessage(
                "${config.title}\n\nThis game plays its ROM from your device storage, so it needs " +
                    "permission to read files.",
                "Allow file access",
            ) {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")),
                )
            }
            return
        }
        if (config.linked && movedFile() == null && !File(config.rom).exists()) {
            // Antes de pedir nada, buscar la ISO por nombre en el telefono.
            starting = true
            toast("Buscando el archivo del juego...")
            lifecycleScope.launch {
                val found = withContext(Dispatchers.IO) { GameConfig.findRom(File(config.rom).name) }
                starting = false
                if (found != null) {
                    GameConfig.saveOverride(this@GameActivity, found)
                    config = GameConfig.load(this@GameActivity)
                    prepareAndStart()
                } else {
                    showMissingRom()
                }
            }
            return
        }
        if (config.external.isNotEmpty()) {
            launchExternal()
            return
        }
        starting = true
        lifecycleScope.launch {
            val loading = if (config.isExtracted(this@GameActivity)) null else showLoading()
            val rom = try {
                withContext(Dispatchers.IO) {
                    config.installSystemFiles(this@GameActivity, saves.systemDir)
                    config.installCoreData(this@GameActivity, saves.systemDir)
                    var lastPercent = -1
                    movedFile()?.also { File(config.rom).delete() } ?: config.extractRom(this@GameActivity) { progress ->
                        val percent = (progress * 100).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            loading?.post { loading.text = loadingText(percent) }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to prepare game files", e)
                loading?.let { container.removeView(it) }
                showMessage(e.message ?: "No se pudieron preparar los archivos del juego", "Salir") { finishAndRemoveTask() }
                starting = false
                return@launch
            }
            loading?.let { container.removeView(it) }
            clearMessage()
            val sram = withContext(Dispatchers.IO) {
                saves.applyPendingImports()
                saves.readSram()
            }
            currentRom = rom
            markBackendTrial()
            startEmulator(modFile() ?: rom, sram)
            if (config.system == "psp") detectPspMultiplayer(rom)
            offerLiteMode { offerMoveGame() }
        }
    }

    private fun startEmulator(rom: File, sram: ByteArray?) {
        // Ajustes de audio del motor nativo (los lee el audio de LibretroDroid al iniciar).
        try {
            android.system.Os.setenv("RAINEY_AUDIO_API", if (audioApi() == 1) "opensl" else "aaudio", true)
            android.system.Os.setenv("RAINEY_AUDIO_SOFT", audioSoftEnv(), true)
            android.system.Os.setenv("RAINEY_AUDIO_BUF", (audioBuf() + 1).toString(), true)
        } catch (_: Throwable) {
        }
        val data = GLRetroViewData(this).apply {
            coreFilePath = config.core
            gameFilePath = rom.absolutePath
            systemDirectory = saves.systemDir.absolutePath
            savesDirectory = saves.savesDir.absolutePath
            saveRAMState = sram
            shader = screenFilter().config
            preferLowLatencyAudio = lowLatencyAudio()
            rumbleEventsEnabled = false
            startedResolution = resolutionLevel()
        startedMultiplayer = multiplayerLevel()
        startedDolphin = dolphinLevel()
        startedPspGfx = pspGfxLevel()
        startedPs2 = ps2Level()
        startedPspFs = pspFsLevel()
        startedN64 = n64Level()
        startedPspBackend = pspBackend()
        startedAzaharApi = azaharApi()
        // Avisa al nucleo de que hay sensores (antes de cargar el juego): la 3DS pide el giroscopio al arrancar.
        if (config.system == "3ds") com.swordfish.libretrodroid.LibretroDroid.setRaineySensors(0f, 0f, -1f, 0f, 0f, 0f)
        if (config.system == "3ds") azaharStartGuard()
            startedWiiController = wiiController()
            variables = coreVariables(config.system) +
                listOfNotNull(InternalResolution.levels(config.system).getOrNull(startedResolution)?.variable) + (if (config.system == "psp") PpssppMultiplayer.levels().getOrNull(startedMultiplayer)?.variables.orEmpty() else emptyList()) + (if (config.system == "psp") PpssppGraphics.levels().getOrNull(startedPspGfx)?.variables.orEmpty() else emptyList()) + (if (config.system == "n64") N64Options.levels().getOrNull(startedN64)?.variables.orEmpty() else emptyList()) + (if (config.system == "psp") PspFrameskip.levels().getOrNull(startedPspFs)?.variables.orEmpty() else emptyList()) + (if (config.system in listOf("wii", "gamecube", "gc")) dolphinClockVars() else emptyList()) + modTextureVariables() + pspBackendVariables() + (if (config.system == "psp" && prefs().getBoolean(PREF_PSP_CHEATS, false)) listOf(Variable("ppsspp_cheats", "enabled")) else emptyList()) + (if (config.system in listOf("wii", "gamecube", "gc")) DolphinOptimize.levels().getOrNull(startedDolphin)?.variables.orEmpty() else emptyList())
        }

        // Pantalla completa estirada: la dibuja el codigo nativo (llena de borde a borde sin depender de la proporcion del nucleo).
        try {
            android.system.Os.setenv("RAINEY_FILL", if (screenSize() == 4 && !isDualScreen()) "1" else "0", true)
        } catch (e: Exception) { }
        // Imagen invertida (3DS): el codigo nativo lee esta variable al crear el video.
        try {
            android.system.Os.setenv(
                "RAINEY_FLIP_Y",
                if (config.system == "3ds" && flip3ds()) "1" else "0",
                true,
            )
        } catch (e: Exception) { }
        try {
            android.system.Os.setenv("RAINEY_MINI_W", miniWidthFrac().toString(), true)
            android.system.Os.setenv("RAINEY_MINI_POS", miniPos().toString(), true)
            android.system.Os.setenv("RAINEY_MINI_X", prefs().getFloat(PREF_MINI_X, -1f).toString(), true)
            android.system.Os.setenv("RAINEY_MINI_Y", prefs().getFloat(PREF_MINI_Y, -1f).toString(), true)
        } catch (e: Exception) { }
        try {
            android.system.Os.setenv(
                "RAINEY_MINI_FILL",
                when {
                    dsOne() == 3 && screenSize() == 4 -> "2"
                    dsOne() == 3 && screenSize() != 0 && !litePlusWeak() -> "1"
                    else -> "0"
                },
                true,
            )
        } catch (e: Exception) { }
        try {
            android.system.Os.setenv(
                "RAINEY_MINI",
                if (dsOne() == 3) (if (config.system == "3ds") "2" else "1") else "0",
                true,
            )
        } catch (e: Exception) { }
        val view = GLRetroView(this, data)
        retroView = view
        gamepad = GamepadInput(view, config.system, startedWiiController)
        gamepad?.padMode = if (multiPadSystem()) padModeLevel() else 0
        lifecycle.addObserver(view)
        // Registered after the view's own observers, so on resume this runs after
        // LibretroDroid restarts emulation and can re-pause it if the menu is open.
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && menu.isOpen) pauseEmulation()
        })
        val dsSplit = dsSplit()
        container.addView(
            view,
            gameParams(dsSplit),
        )
        applyStretch(view, dsSplit)
        view.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            if (r - l != lastResW || b - t != lastResH) applyResScale(view)
        }

        overlay = TouchOverlay(this, TouchOverlay.layoutFor(config.system, startedWiiController),
            onKey = { action, key ->
                if (config.system == "3ds" && action == android.view.KeyEvent.ACTION_DOWN) {
                    if (key == android.view.KeyEvent.KEYCODE_DPAD_UP) perfWatch?.mark("primera persona")
                    if (key == android.view.KeyEvent.KEYCODE_DPAD_DOWN) perfWatch?.mark("tercera persona")
                }
                view.sendKeyEvent(action, key, 0)
                if (config.system == "n64" && key == android.view.KeyEvent.KEYCODE_BUTTON_L2) {
                    view.sendKeyEvent(action, android.view.KeyEvent.KEYCODE_BUTTON_R2, 0)
                }
            },
            onAnalog = { right, x, y ->
                if (right && config.system == "3ds" && tiltMode() >= 3) {
                    virtualTilt(x, y)
                } else {
                    val source = if (right) GLRetroView.MOTION_SOURCE_ANALOG_RIGHT else GLRetroView.MOTION_SOURCE_ANALOG_LEFT
                    view.sendMotionEvent(source, x, y, 0)
                }
            },
            onMenu = { openMenu() },
        ).also {
            it.visibility = if (touchControlsEnabled()) View.VISIBLE else View.GONE
            if (config.system == "3ds") it.setStickUpPulse(true)
            it.onPickImage = { key ->
                skinKey = key
                pickSkin.launch(arrayOf("image/*"))
            }
            // DS en horizontal: el overlay cubre toda la pantalla; lo que no es un control va al juego (lapiz).
            if (isDualScreen() && dsLandscape()) it.onPass = { ev -> routeTouch(ev, view) }
            if (dsSplit != null) {
                // DS: el panel de controles ocupa solo la parte de abajo, asi los toques sobre las pantallas llegan al juego.
                it.setBackgroundColor(0xFF1E2026.toInt())
                container.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dsSplit.second, Gravity.BOTTOM))
            } else {
                container.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        }
        // FPS counter: top middle, just below the touch controls' menu button (which ends at 0.9 of
        // TouchOverlay's size unit, a tenth of the short side).
        fpsLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
            textSize = 14f
            visibility = if (fpsCounterEnabled() || perfPanelEnabled()) View.VISIBLE else View.GONE
        }.also {
            val top = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 13 / 100
            container.addView(it, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply { topMargin = top })
        }
        container.addView(menu, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Aviso mientras el juego prepara los graficos (la pantalla puede quedar en blanco un buen rato): muestra los segundos que pasan.
        val prep = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setShadowLayer(8f, 0f, 0f, Color.BLACK)
            text = ""
        }
        container.addView(
            prep,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        lifecycleScope.launch {
            var s = 0
            while (!gameRunning && !isFinishing) {
                prep.text = if (s < 2) "" else config.title + "\n\nPreparando el juego… " + s + " s\nLa primera vez tarda mas: se preparan los graficos."
                if (s == 2) {
                    runCatching {
                        val ic = packageManager.getApplicationIcon(packageName)
                        ic.setBounds(0, 0, (96 * resources.displayMetrics.density).toInt(), (96 * resources.displayMetrics.density).toInt())
                        prep.compoundDrawablePadding = (14 * resources.displayMetrics.density).toInt()
                        prep.setCompoundDrawables(null, ic, null, null)
                    }
                }
                kotlinx.coroutines.delay(1000L)
                s++
            }
        }

        lifecycleScope.launch {
            view.getGLRetroEvents().first { it is GLRetroEvents.FrameRendered }
            gameRunning = true
            container.removeView(prep)
            if (config.system == "3ds") prefs().edit().putBoolean(PREF_3DS_STARTING, false).putInt(PREF_3DS_FAILS, 0).apply()
        }

        lifecycleScope.launch {
            view.getGLRetroErrors().collect { code ->
                Log.e(TAG, "Emulator error $code")
                perfWatch?.log("ERROR del nucleo: $code")
                Toast.makeText(this@GameActivity, "Emulator error ($code)", Toast.LENGTH_LONG).show()
                finish()
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var tick = 0
                var temp = "--"
                if (perfWatch == null) {
                    perfWatch = PerfWatch(this@GameActivity, config.system).also {
                        it.header(
                            when (config.system) {
                                "ps2" -> "ps2 optimize=" + ps2Level() + " resolucion=" + prefs().getInt(PREF_RESOLUTION, 0)
                                "psp" -> "psp backend=" + pspBackendLabel() + " graficos=" + PpssppGraphics.levels()[pspGfxLevel()].label +
                                    " frameskip=" + PspFrameskip.levels()[pspFsLevel()].label + " resolucion=" + prefs().getInt(PREF_RESOLUTION, 0)
                                "3ds" -> "3ds api=" + azaharApi() + " res=" + azaharRes() + " filtro=" + (if (!litePlusWeak() && !prefs().getBoolean(PREF_3DS_PERF, false)) (azaharTexLabel() ?: "ninguno") else "ninguno") +
                                    " reloj=" + azaharClock() + " rendimiento_alto=" + prefs().getBoolean(PREF_3DS_PERF, false)
                                else -> "resolucion=" + prefs().getInt(PREF_RESOLUTION, 0)
                            } + " ligero=" + liteMode() + " auto=" + autoOpt() + " sostenido=" + sustained() + (if (config.system == "3ds") " modelo_original=" + azaharOld() else ""),
                        )
                    }
                }
                while (true) {
                    if (gameRunning) {
                        val panel = perfPanelEnabled()
                        fpsLabel?.let { lbl ->
                            if (panel) {
                                if (tick % 3 == 0) temp = withContext(Dispatchers.IO) { tempText() }
                                lbl.visibility = View.VISIBLE
                                lbl.text = perfLine(view.getFps(), temp)
                            } else if (lbl.visibility == View.VISIBLE && fpsCounterEnabled()) {
                                lbl.text = String.format(java.util.Locale.US, "%.1f FPS", view.getFps())
                            }
                        }
                        if (tick % 20 == 5) batteryNotice()
                        if (!menu.isOpen) {
                            val fpsNow = view.getFps().toFloat()
                            reportHint(fpsNow)
                            val verdict = withContext(Dispatchers.IO) { perfWatch?.sample(fpsNow, availMb(), thermalStatus(), batteryTempC()) }
                            if (verdict != null && autoOpt()) showPerfPill(verdict)
                        }
                    }
                    tick++
                    delay(1_000)
                }
            }
        }

        // Periodic SRAM flush so a crash or force-stop doesn't lose in-game saves.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(SRAM_AUTOSAVE_MS)
                    if (!gameRunning || menu.isOpen) continue
                    val bytes = view.serializeSRAM()
                    withContext(Dispatchers.IO) { saves.writeSram(bytes) }
                }
            }
        }
    }

    /** Core options that differ from the core's defaults. */
    private fun coreVariables(system: String): Array<Variable> = when (system) {
        "gamecube" -> dolphinVariables()
        "wii" -> dolphinVariables() + arrayOf(
            Variable("dolphin_wiimote_default_device", startedWiiController.device),
            // The right stick moves the Wii pointer and it stays put when released (the default snaps
            // back to the centre), so you can aim, let go and press A with the same thumb.
            Variable("dolphin_ir_mode", "0"),
        )
        "ps2" -> arrayOf(
            // LibretroDroid solo ofrece OpenGL ES (3.2 en Mali-G52); Vulkan queda fuera.
            Variable("armsx2_renderer", "OpenGL"),
            Variable("armsx2_mtvu", "enabled"),
            Variable("armsx2_instant_vu1", "enabled"),
            Variable("armsx2_show_fps", "disabled"),
        ) + ps2Vars()
        // TGB Dual: emulate two Game Boys side by side, linked by cable (restart to apply).
        "gb2" -> arrayOf(Variable("tgbdual_gblink_enable", "enabled"))
        "3ds" -> azaharVariables()
        // melonDS: renderizador de software en su propio hilo y compilador JIT (nombres comprobados con
        // `strings`; los valores "enabled" siguen la convencion de libretro y no estan verificados).
        "nds" -> arrayOf(
            Variable("melonds_threaded_renderer", "enabled"),
            Variable("melonds_jit_enable", "enabled"),
            // Pantalla tactil: el modo "Touch" lee el puntero que manda el reproductor (el modo por
            // defecto lee un mouse y por eso el dedo no hacia nada). Nombre comprobado con `strings`.
            Variable("melonds_touch_mode", "touch"),
            // Nucleo nuevo: sin firmware original arranca en modo directo con el BIOS integrado.
            Variable("melonds_boot_mode", "direct"),
            Variable("melonds_sysfile_mode", "builtin"),
        ) + (if (prefs().getBoolean(PREF_DS_PERF, false)) arrayOf(
            // "Rendimiento alto": optimizaciones extra del JIT (se pueden quitar desde el menu).
            Variable("melonds_jit_fast_memory", "enabled"),
            Variable("melonds_jit_branch_optimisations", "enabled"),
            Variable("melonds_jit_literal_optimisations", "enabled"),
        ) else emptyArray<Variable>()) + dsSoundVars() + dsOneVars() + arrayOf(Variable("melonds_firmware_wfc_dns", dsWfcValue()))
        else -> emptyArray()
    }

    private fun dolphinVariables() = arrayOf(
        // Compile shaders in the background and skip drawing until they're ready, instead of
        // freezing the game each time a new effect appears (Dolphin's main source of stutter).
        // Dolphin logs every disc read at its default level; errors only.
        Variable("dolphin_log_level", "2"),
        // No "Video Info" banner and other emulator messages over the game.
        Variable("dolphin_osd_enabled", "disabled"),
    )

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        perfWatch?.log("el sistema pide liberar memoria (nivel $level)")
    }

    override fun onPause() {
        stopTilt()
        perfWatch?.summary()
        // A normal pause means the chosen backend didn't crash the start.
        prefs().edit().putBoolean(PREF_BACKEND_TRIAL, false).apply()
        // The emulation thread is already paused at this point (lifecycle observers
        // see ON_PAUSE first), so read SRAM directly instead of queueing onto it.
        if (gameRunning) retroView?.let { saves.writeSram(it.serializeSRAM(false)) }
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersiveMode()
    }

    /**
     * Systems without a bundled core (PS2, Dreamcast) open the game in an installed emulator app.
     * Single-file games are shared through this app's FileProvider, so the emulator needs no
     * permission of its own. Multi-file discs (.gdi/.cue) need their sibling tracks, which a
     * single shared file can't provide, so they're passed as a storage document URI the way
     * frontends like ES-DE do; the emulator must already have access to that folder.
     */
    private fun launchExternal() {
        val file = File(config.rom)
        if (!file.exists()) {
            showMessage("No encuentro el archivo del juego:\n${config.rom}\n\nPudo haberse movido, renombrado o borrado, o la tarjeta SD se quito.", "Salir") {
                finishAndRemoveTask()
            }
            return
        }
        val emulator = config.external.firstOrNull { isInstalled(it.packageName) }
        if (emulator == null) {
            val names = config.external.map { it.name }.distinct().joinToString(" o ")
            showMessage("${config.title}\n\nEste juego necesita tener instalado $names para jugar.", "Salir") { finishAndRemoveTask() }
            return
        }
        val intent = Intent(emulator.action)
            .setComponent(ComponentName(emulator.packageName, emulator.activity))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (emulator.passPath && emulator.extra != null) {
            intent.putExtra(emulator.extra, file.absolutePath)
        } else {
            val multiFile = file.extension.lowercase() in setOf("gdi", "cue", "m3u")
            val uri = if (multiFile) storageDocumentUri(file) else FileProvider.getUriForFile(this, "$packageName.files", file)
            if (!multiFile) {
                grantUriPermission(emulator.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (emulator.extra != null) {
                intent.putExtra(emulator.extra, uri.toString())
                intent.clipData = ClipData.newRawUri(file.name, uri) // carries the read grant with the extra
            } else {
                intent.data = uri
            }
        }
        try {
            startActivity(intent)
            finishAndRemoveTask()
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't start ${emulator.name}", e)
            showMessage("No se pudo abrir ${emulator.name}: ${e.message}", "Salir") { finishAndRemoveTask() }
        }
    }

    /** /storage/emulated/0/a/b.gdi -> content://com.android.externalstorage.documents/document/primary%3Aa%2Fb.gdi */
    private fun storageDocumentUri(file: File): Uri {
        val path = file.canonicalPath
        val internal = Environment.getExternalStorageDirectory().canonicalPath
        val docId = if (path.startsWith("$internal/")) {
            "primary:" + path.removePrefix("$internal/")
        } else {
            val parts = path.removePrefix("/storage/").split("/", limit = 2) // [volume id, relative path]
            parts[0] + ":" + parts.getOrElse(1) { "" }
        }
        return DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId)
    }

    private fun isInstalled(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    // --- menu ---------------------------------------------------------------

    private fun menuItems() = listOfNotNull(
        GameMenu.Item({ "Continuar" }) { closeMenu() },
        GameMenu.Item({ "Editar controles" }, { touchControlsEnabled() }) {
            closeMenu()
            overlay?.beginEdit()
        },
        GameMenu.Item({ "Guardado rapido" }, { gameRunning && config.system != "3ds" }) { saveState() },
        GameMenu.Item({ "Cargar guardado rapido" }, { gameRunning && saves.hasState() && config.system != "3ds" }) { loadState() },
        GameMenu.Item({ "Partidas guardadas (ranuras y copia)" }, { gameRunning }) { showSlots() },
        GameMenu.Item({ "Pantalla de inicio: " + (if (launcherEnabled()) "si" else "no") }) {
            prefs().edit().putBoolean(PREF_LAUNCHER, !launcherEnabled()).commit()
            menu.refresh()
        },
        GameMenu.Item({ "Reiniciar juego" }, { gameRunning }) {
            retroView?.reset(false)
            closeMenu()
        },
        GameMenu.Item({ "Filtro de pantalla: " + screenFilter().label }) {
            val next = ScreenFilter.entries[(screenFilter().ordinal + 1) % ScreenFilter.entries.size]
            prefs().edit().putString(PREF_FILTER, next.name).apply()
            retroView?.shader = next.config
            menu.refresh()
        },
        GameMenu.Item(
            { "Resolution: " + resolutionLabel() },
            { InternalResolution.levels(config.system).isNotEmpty() },
        ) {
            val count = InternalResolution.levels(config.system).size
            prefs().edit().putInt(PREF_RESOLUTION, (resolutionLevel() + 1) % count).apply()
            menu.refresh()
        },
        GameMenu.Item({ "Asistente multijugador PSP (detectado: " + pspNetLabel() + ")" }) {
            closeMenu()
            pspWizard()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "Red PSP (modo): " + multiplayerLabel() }) {
            prefs().edit().putInt(PREF_MULTIPLAYER, (multiplayerLevel() + 1) % PpssppMultiplayer.levels().size).apply()
            menu.refresh()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "PSP graficos: " + (PpssppGraphics.levels().getOrNull(pspGfxLevel())?.label ?: "-") }) {
            prefs().edit().putInt(PREF_PSP_GFX, (pspGfxLevel() + 1) % PpssppGraphics.levels().size).apply()
            menu.refresh()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "PSP backend: " + pspBackendLabel() }) {
            prefs().edit().putInt(PREF_PSP_BACKEND, (pspBackend() + 1) % 3).apply()
            menu.refresh()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "Red PSP - MAC propia: " + (PpssppMultiplayer.mac ?: "-").chunked(2).joinToString(":") }) {
            PpssppMultiplayer.mac = newMac()
            Toast.makeText(this, "Nueva MAC. Reinicia el juego", Toast.LENGTH_LONG).show()
            menu.refresh()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "Red PSP - IP del anfitrion: " + (PpssppMultiplayer.customIp ?: "sin definir") }) {
            closeMenu()
            ipSavedCb = null
            askServerIp()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "DS rendimiento: " + (if (prefs().getBoolean(PREF_DS_PERF, false)) "alto" else "normal") }) {
            prefs().edit().putBoolean(PREF_DS_PERF, !prefs().getBoolean(PREF_DS_PERF, false)).commit()
            restartGame()
        }.takeIf { config.system == "nds" },
        GameMenu.Item({ "Servidor online DS: " + dsWfcLabel() }) {
            prefs().edit().putInt(PREF_DS_WFC, (dsWfcLevel() + 1) % 3).commit()
            restartGame()
        }.takeIf { config.system == "nds" },
        GameMenu.Item({ "Sonido DS: " + dsSoundLabel() }) {
            prefs().edit().putInt(PREF_DS_SOUND, (dsSoundLevel() + 1) % 3).commit()
            restartGame()
        }.takeIf { config.system == "nds" },
        GameMenu.Item({ "Modo estable (100% de velocidad)" }) {
            setStable()
            restartGame()
        }.takeIf { config.system in listOf("nds", "3ds", "wii", "gamecube", "gc", "ps2") },
        GameMenu.Item({ "Pantallas DS: " + (if (dsLandscape()) "horizontal" else "vertical") }) {
            prefs().edit().putBoolean(PREF_DS_LAND, !dsLandscape()).commit()
            restartGame()
        }.takeIf { isDualScreen() },
        GameMenu.Item({ "Pantalla DS/3DS: " + dsOneLabel() }) {
            prefs().edit().putInt(PREF_DS_ONE, (dsOne() + 1) % 4).commit()
            restartGame()
        }.takeIf { isDualScreen() },
        GameMenu.Item({ "Tamano de pantalla: " + screenSizeLabel() }) {
            prefs().edit().putInt(PREF_SCREEN_SIZE, (screenSize() + 1) % 5).commit()
            restartGame()
        },
        GameMenu.Item({ "Mini pantalla tamano: " + (miniSizes[miniSize()] * 100).toInt() + "%" }) {
            prefs().edit().putInt(PREF_MINI_SIZE, (miniSize() + 1) % miniSizes.size)
                .remove(PREF_MINI_X).remove(PREF_MINI_Y).remove(PREF_MINI_FW).commit()
            restartGame()
        }.takeIf { isDualScreen() && dsOne() == 3 },
        GameMenu.Item({ "Mini pantalla posicion: " + listOf("arriba derecha", "arriba izquierda", "abajo derecha", "abajo izquierda")[miniPos()] }) {
            prefs().edit().putInt(PREF_MINI_POS, (miniPos() + 1) % 4)
                .remove(PREF_MINI_X).remove(PREF_MINI_Y).remove(PREF_MINI_FW).commit()
            restartGame()
        }.takeIf { isDualScreen() && dsOne() == 3 },
        GameMenu.Item({ "Editar mini pantalla (mover y tamano)" }) {
            menu.close()
            openMiniEditor()
        }.takeIf { isDualScreen() && dsOne() == 3 },
        GameMenu.Item({ "Resolución interna: " + internalResOptions().getOrElse(internalResCurrent()) { "-" } }) {
            pickChoice("Resolución interna", internalResOptions(), internalResCurrent()) { setInternalRes(it) }
        },
        GameMenu.Item({ "Límite de fotogramas: " + frameLimitLabel() }) { pickFrameLimit() },
        GameMenu.Item({ "Resolucion de pantalla: " + resScalePct() + "%" }) {
            prefs().edit().putInt(PREF_RES_SCALE, (resScale() + 1) % 4).commit()
            lastResW = 0
            retroView?.let { applyResScale(it) }
            menu.refresh()
        },
        GameMenu.Item({ "Mi dispositivo" }) { showDeviceInfo() },
        GameMenu.Item({ "Modo ligero: " + (if (liteMode()) "si" else "no") }) {
            setLite(!liteMode())
            Toast.makeText(this, "Reinicia el juego para aplicar", Toast.LENGTH_LONG).show()
            menu.refresh()
        }.takeIf { config.system in listOf("psp", "wii", "gamecube", "gc", "3ds", "nds", "n64") },
        GameMenu.Item({ "Ligero extra (segun tu GPU): " + (if (prefs().getBoolean(PREF_LITE_PLUS, false)) "si" else "no") }) {
            prefs().edit().putBoolean(PREF_LITE_PLUS, !prefs().getBoolean(PREF_LITE_PLUS, false)).commit()
            restartGame()
        }.takeIf { liteMode() && config.system in listOf("3ds", "nds") },
        GameMenu.Item({ "Rendimiento sostenido: " + (if (sustained()) "si" else "no") }) {
            prefs().edit().putBoolean(PREF_SUSTAINED, !sustained()).commit()
            applySustained()
            menu.refresh()
        },
        GameMenu.Item({ "Mandos: " + listOf("1 jugador", "Mandos = J1, J2...", "Pantalla = J1, mandos = J2...")[padModeLevel()] }) {
            prefs().edit().putInt(PREF_PAD_MODE, (padModeLevel() + 1) % 3).apply()
            gamepad?.let { it.padMode = padModeLevel(); it.resetPorts() }
            menu.refresh()
        }.takeIf { multiPadSystem() },
        GameMenu.Item({ "3DS renderer: " + azaharApiLabel() }) {
            prefs().edit().putInt(PREF_3DS_API, (azaharApi() + 1) % 4).apply()
            menu.refresh()
            Toast.makeText(this, "Renderizador cambiado. Reinicia el juego para aplicarlo", Toast.LENGTH_LONG).show()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "Invertir imagen: " + flip3dsLabel() }) {
            prefs().edit().putInt(PREF_3DS_FLIP_MODE, (flip3dsMode() + 1) % 3).commit()
            restartGame()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({
            "3DS resolucion: " + (if (azaharRes() == 0) "1x (nativa)" else "${azaharRes() + 1}x") +
                ""
        }) {
            prefs().edit().putInt(PREF_3DS_RES, (azaharRes() + 1) % 4).commit()
            restartGame()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({
            "3DS texturas: " + listOf("normal", "ScaleForce (suave)", "xBRZ (pesado)", "Bicubic")[azaharTex()]
        }) {
            prefs().edit().putInt(PREF_3DS_TEX, (azaharTex() + 1) % 4).commit()
            restartGame()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "3DS modelo: " + (if (azaharOld()) "Original (prueba)" else "New 3DS (normal)") }) {
            prefs().edit().putBoolean("azahar_old3ds", !azaharOld()).commit()
            restartGame()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "3DS reloj CPU: " + listOf("100% (normal)", "80%", "70%", "60%")[azaharClock()] }) {
            prefs().edit().putInt(PREF_3DS_CLOCK, (azaharClock() + 1) % 4).commit()
            restartGame()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "3DS inclinacion: " + listOf("telefono", "telefono (invertida)", "apagada", "stick derecho", "stick derecho (invertido)")[tiltMode()] }) {
            prefs().edit().putInt(PREF_TILT, (tiltMode() + 1) % 5).commit()
            applyTilt()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "3DS limpiar cache de shaders (reinicia el juego)" }) {
            val n = clearAzaharShaderCache()
            prefs().edit().putInt(PREF_3DS_FAILS, 0).apply()
            Toast.makeText(this, "Cache de shaders borrada ($n). Cierra y abre el juego.", Toast.LENGTH_LONG).show()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "3DS inclinacion: diagnostico" }) {
            Toast.makeText(this, tiltReport(), Toast.LENGTH_LONG).show()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "3DS rendimiento: " + (if (azaharPerf()) "alto" else "normal") }) {
            prefs().edit().putBoolean(PREF_3DS_PERF, !azaharPerf()).commit()
            restartGame()
        }.takeIf { config.system == "3ds" },
        GameMenu.Item({ "N64 optimizacion: " + (N64Options.levels().getOrNull(n64Level())?.label ?: "-") }) {
            prefs().edit().putInt(PREF_N64_OPT, (n64Level() + 1) % N64Options.levels().size).commit()
            menu.refresh()
        }.takeIf { config.system == "n64" },
        GameMenu.Item({ "PSP salto de cuadros: " + (PspFrameskip.levels().getOrNull(pspFsLevel())?.label ?: "-") }) {
            prefs().edit().putInt(PREF_PSP_FS, (pspFsLevel() + 1) % PspFrameskip.levels().size).commit()
            menu.refresh()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "PSP cheats internos: " + (if (prefs().getBoolean(PREF_PSP_CHEATS, false)) "si" else "no") }) {
            prefs().edit().putBoolean(PREF_PSP_CHEATS, !prefs().getBoolean(PREF_PSP_CHEATS, false)).commit()
            restartGame()
        }.takeIf { config.system == "psp" },
        GameMenu.Item({ "Reloj CPU: " + listOf("100% (normal)", "80%", "70%", "60%")[dolphinClock()] }) {
            prefs().edit().putInt(PREF_DOLPHIN_CLOCK, (dolphinClock() + 1) % 4).commit()
            restartGame()
        }.takeIf { config.system in listOf("wii", "gamecube", "gc") },
        GameMenu.Item({ "Optimizacion: " + dolphinLabel() }) {
            prefs().edit().putInt(PREF_DOLPHIN_OPT, (dolphinLevel() + 1) % 4).apply()
            menu.refresh()
        }.takeIf { config.system in listOf("wii", "gamecube", "gc") },
        GameMenu.Item({ "Optimizacion: " + ps2Label() }) {
            prefs().edit().putInt(PREF_PS2_OPT, (ps2Level() + 1) % 3).commit()
            restartGame()
        }.takeIf { config.system == "ps2" },
        GameMenu.Item({ "Mando Wii: " + wiiController().label }) {
            val next = WiiController.entries[(wiiController().ordinal + 1) % WiiController.entries.size]
            prefs().edit().putString(PREF_WII_CONTROLLER, next.name).commit()
            restartGame()
        }.takeIf { config.system == "wii" },
        GameMenu.Item({ "Estilo de controles: " + (overlay?.controlStyleName() ?: "") }) {
            overlay?.let { it.setStyle(TouchOverlay.nextStyle(it.controlStyle)) }
            menu.refresh()
        },
            GameMenu.Item({ when {
                resolutionLevel() != startedResolution -> "Reinicia el juego para aplicar la resolucion"
                multiplayerLevel() != startedMultiplayer -> "Reinicia el juego para aplicar el multijugador"
                dolphinLevel() != startedDolphin -> "Reinicia el juego para aplicar la optimizacion"
                ps2Level() != startedPs2 -> "Reinicia el juego para aplicar la optimizacion"
                pspGfxLevel() != startedPspGfx -> "Reinicia el juego para aplicar los graficos"
                pspFsLevel() != startedPspFs -> "Reinicia el juego para aplicar el salto de cuadros"
                n64Level() != startedN64 -> "Reinicia el juego para aplicar la optimizacion de N64"
                pspBackend() != startedPspBackend -> "Reinicia el juego para aplicar el motor grafico"
                config.system == "3ds" && azaharApi() != startedAzaharApi -> "Reinicia el juego para aplicar el renderizador"
                wiiController() != startedWiiController -> "Restart game to apply controller"
                else -> "Restart game"
            } }, { gameRunning }) { restartGame() },
        GameMenu.Item({ "Contador de FPS: " + if (fpsCounterEnabled()) "si" else "no" }) {
            val enabled = !fpsCounterEnabled()
            prefs().edit().putBoolean(PREF_FPS, enabled).apply()
            fpsLabel?.visibility = if (enabled || perfPanelEnabled()) View.VISIBLE else View.GONE
            menu.refresh()
        },
        GameMenu.Item({ "Modo grabacion: " + (if (recMode()) "si (estable y liviano)" else "no") }) {
            setRec(!recMode())
            restartGame()
        },
        GameMenu.Item({ "Panel de rendimiento: " + (if (perfPanelEnabled()) "si" else "no") }) {
            val on = !perfPanelEnabled()
            prefs().edit().putBoolean(PREF_PERF_PANEL, on).apply()
            fpsLabel?.visibility = if (on || fpsCounterEnabled()) View.VISIBLE else View.GONE
            menu.refresh()
        },
        GameMenu.Item({ "Auto-optimizar: " + (if (autoOpt()) "si" else "no") }) {
            prefs().edit().putBoolean(PREF_AUTO_OPT, !autoOpt()).apply()
            menu.refresh()
        },
        GameMenu.Item({ "Registro de rendimiento" }) { showPerfLog() },
        GameMenu.Item({ "Controles en pantalla: " + if (touchControlsEnabled()) "si" else "no" }) {
            setTouchControls(!touchControlsEnabled())
            menu.refresh()
        },
        GameMenu.Item({ "Aplicar parche (IPS/BPS/PPF)" }, { gameRunning && config.external.isEmpty() && currentRom != null }) {
            closeMenu()
            pickPatch.launch(arrayOf("*/*"))
        },
        GameMenu.Item({ "Importar mod (zip)" }, { gameRunning && config.external.isEmpty() }) {
            closeMenu()
            pickModZip.launch(arrayOf("*/*"))
        },
        GameMenu.Item({ "Sonido de inicio: " + (if (AudioPack.hasStart(this)) "si (tocar para cambiar)" else "elegir un archivo") }) {
            closeMenu()
            pickStartSound.launch(arrayOf("audio/*"))
        },
        GameMenu.Item({ "Probar sonido de inicio" }, { AudioPack.hasStart(this) }) {
            AudioPack.playStart(this) { m -> Toast.makeText(this, "No suena: " + m, Toast.LENGTH_LONG).show() }
        },
        GameMenu.Item({ "Quitar sonido de inicio" }, { AudioPack.hasStart(this) }) {
            AudioPack.clearStart(this)
            menu.refresh()
        },
        GameMenu.Item({ "Importar partida" }, { gameRunning }) {
            closeMenu()
            pickSave.launch(arrayOf("*/*"))
        },
        GameMenu.Item({ "Cargar otro juego o mod" }, { config.external.isEmpty() }) {
            closeMenu()
            pickMod.launch(arrayOf("*/*"))
        },
        GameMenu.Item({ "Volver al juego original" }, { modFile() != null }) { clearMod() },
        GameMenu.Item(
            { if (movedFile() != null) "Game is stored in the app" else "Move game into app (free space)" },
            { canMoveGame() },
        ) {
            closeMenu()
            moveGameIntoApp()
        }.takeIf { config.linked },
        GameMenu.Item({
            "Audio: " + listOf(
                if (isHeavySystem()) "auto (estable)" else "auto (baja latencia)",
                "baja latencia",
                "estable (menos cortes)",
            )[audioMode()]
        }) {
            prefs().edit().putInt(PREF_AUDIO_MODE, (audioMode() + 1) % 3).commit()
            restartGame()
        },
        GameMenu.Item({ "Motor de audio: " + (if (audioApi() == 1) "OpenSL ES" else "AAudio (normal)") }) {
            prefs().edit().putInt(PREF_AUDIO_API, 1 - audioApi()).commit()
            restartGame()
        },
        GameMenu.Item({
            "Audio en juegos lentos: " + listOf(
                "auto",
                "estirar (voces normales)",
                "seguir (mas grave)",
                "cortar (sin ajuste)",
            )[audioSoftMode()]
        }) {
            prefs().edit().putInt(PREF_AUDIO_SOFT, (audioSoftMode() + 1) % 4).commit()
            restartGame()
        },
        GameMenu.Item({ "Buffer de audio: " + listOf("normal", "grande", "enorme")[audioBuf()] }) {
            prefs().edit().putInt(PREF_AUDIO_BUF, (audioBuf() + 1) % 3).commit()
            restartGame()
        },
        GameMenu.Item({ "Salir" }) { finishAndRemoveTask() },
    )

    // --- graphics -------------------------------------------------------------

    /** DS en vertical: (alto del juego, alto del panel de controles); null para el resto de sistemas. */
    private fun dsSplit(): Pair<Int, Int>? {
        if (!isDualScreen() || dsLandscape()) return null
        val dm = resources.displayMetrics
        val w = minOf(dm.widthPixels, dm.heightPixels)
        val h = maxOf(dm.widthPixels, dm.heightPixels)
        // DS: dos pantallas de 256x192 (2:3). 3DS: 400x240 sobre 320x240 (5:6).
        val ratio = when {
            (dsOne() == 1 || dsOne() == 3) && config.system == "3ds" -> 3f / 5f
            dsOne() != 0 -> 3f / 4f
            config.system == "3ds" -> 6f / 5f
            else -> 3f / 2f
        }
        val gameH = minOf((w * ratio).toInt(), h * 62 / 100)
        return gameH to (h - gameH)
    }

    private fun prefs() = getSharedPreferences(PREFS, MODE_PRIVATE)

    // --- modo ligero ---------------------------------------------------------

    private fun liteMode() = prefs().getBoolean(PREF_LITE, false)

    /** Nivel de GPU (0 muy debil .. 4 tope) leido la primera vez; -1 si todavia no se pudo leer. */
    private fun gpuTier() = prefs().getInt(PREF_GPU_TIER, -1)

    /**
     * "Ligero extra": ajustes que dependen del nivel de GPU, solo con el modo ligero activo (idea del perfil de GPU
     * de Dragon Rage). Nivel desconocido se trata como debil (1). Nivel 0: 75% de resolucion y 3DS al 70% de reloj;
     * nivel 0 y 1: sin relleno de bordes y sin filtro de texturas en 3DS.
     */
    private fun litePlus() = liteMode() && prefs().getBoolean(PREF_LITE_PLUS, false)

    private fun litePlusWeak() = litePlus() && (gpuTier() < 0 || gpuTier() <= 1)

    private fun litePlusVeryWeak() = litePlus() && gpuTier() == 0

    /** Guarda el nivel de GPU una sola vez (la lectura usa un contexto GL temporal). */
    private fun rememberGpuTier() {
        if (gpuTier() >= 0) return
        lifecycleScope.launch {
            val gpu = withContext(Dispatchers.Default) { DeviceProfile.gpuName() }
            val t = DeviceProfile.fullTier(gpu)
            if (t >= 0) prefs().edit().putInt(PREF_GPU_TIER, t.coerceIn(0, 4)).apply()
        }
    }

    private fun dolphinClock() = prefs().getInt(PREF_DOLPHIN_CLOCK, 0).coerceIn(0, 3)

    /** dolphin_cpu_clock_rate: null = el valor normal del nucleo (100%). Los valores siguen el estilo "80%" de Azahar. */
    private fun dolphinClockVars(): List<Variable> =
        listOfNotNull(listOf(null, "80%", "70%", "60%")[dolphinClock()]?.let { Variable("dolphin_cpu_clock_rate", it) })

    /** Muestra la GPU y su nivel (0 a 4) para ver que perfil le toca; se puede copiar y mandar. */
    private var batteryWarned = false
    private var settingsRefresh: (() -> Unit)? = null

    /** Lista de opciones con boton de radio (como en el port de Strikers). */
    private fun pickChoice(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(options.toTypedArray(), selected) { d, which ->
                d.dismiss()
                onPick(which)
                settingsRefresh?.invoke()
                if (menu.isOpen) menu.refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun internalResOptions(): List<String> {
        val lv = InternalResolution.levels(config.system)
        return when {
            config.system == "3ds" -> listOf("1x (nativa)", "2x", "3x", "4x")
            lv.isNotEmpty() -> lv.map { it.label }
            else -> listOf("Seguir la pantalla (100%)", "75%", "60%", "50%")
        }
    }

    private fun internalResCurrent(): Int {
        val lv = InternalResolution.levels(config.system)
        return when {
            config.system == "3ds" -> azaharRes()
            lv.isNotEmpty() -> resolutionLevel()
            else -> resScale()
        }
    }

    private fun setInternalRes(i: Int) {
        val lv = InternalResolution.levels(config.system)
        when {
            config.system == "3ds" -> prefs().edit().putInt(PREF_3DS_RES, i).commit()
            lv.isNotEmpty() -> prefs().edit().putInt(PREF_RESOLUTION, i).commit()
            else -> {
                prefs().edit().putInt(PREF_RES_SCALE, i).commit()
                lastResW = 0
                retroView?.let { applyResScale(it) }
                return
            }
        }
        if (gameRunning) restartGame()
    }

    @Suppress("DEPRECATION")
    private fun displayRates(): List<Int> {
        val display = windowManager.defaultDisplay
        val cur = display.mode
        return display.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .map { Math.round(it.refreshRate) }.distinct().sorted()
    }

    private fun frameLimitChoices(): List<Pair<Int, String>> =
        listOf(0 to "Recomendado (60 Hz)", -1 to "Según la pantalla") + displayRates().filter { it != 60 }.map { it to "$it Hz" }

    private fun frameLimitLabel(): String {
        val v = prefs().getInt(PREF_FRAME_LIMIT, 0)
        return frameLimitChoices().firstOrNull { it.first == v }?.second ?: "Recomendado (60 Hz)"
    }

    private fun pickFrameLimit() {
        val ch = frameLimitChoices()
        val cur = ch.indexOfFirst { it.first == prefs().getInt(PREF_FRAME_LIMIT, 0) }.coerceAtLeast(0)
        pickChoice("Límite de fotogramas", ch.map { it.second }, cur) { i ->
            prefs().edit().putInt(PREF_FRAME_LIMIT, ch[i].first).commit()
            preferSixtyHz()
            if (gameRunning) restartGame()
        }
    }

    private fun perfPanelEnabled() = prefs().getBoolean(PREF_PERF_PANEL, false)

    private fun autoOpt() = prefs().getBoolean(PREF_AUTO_OPT, true)

    private fun availMb(): Long {
        val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        return android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem shr 20
    }

    /** 0 normal .. 6 apagado de emergencia (Android 10+); 0 si no se puede leer. */
    private fun thermalStatus(): Int = try {
        if (android.os.Build.VERSION.SDK_INT >= 29) (getSystemService(POWER_SERVICE) as android.os.PowerManager).currentThermalStatus else 0
    } catch (_: Throwable) { 0 }

    private fun batteryTempC(): Double = try {
        val b = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        (b?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    } catch (_: Throwable) { 0.0 }

    /** Que se puede aflojar para este juego: un paso a la vez; null si ya no queda nada que bajar. */
    private fun perfFix(): Pair<String, () -> Unit>? {
        if (config.system == "ps2") {
            val lvl = ps2Level()
            if (lvl > 0) {
                val name = listOf("Rendimiento", "Equilibrado", "Calidad")[lvl - 1]
                return ("bajar Optimize a $name y reiniciar") to { prefs().edit().putInt(PREF_PS2_OPT, lvl - 1).commit(); restartGame() }
            }
            val res = prefs().getInt(PREF_RESOLUTION, 0)
            if (res > 0) return "bajar la resolucion y reiniciar" to { prefs().edit().putInt(PREF_RESOLUTION, res - 1).commit(); restartGame() }
            return null
        }
        if (config.system == "3ds") {
            val perfOn = azaharPerf()
            if (!perfOn && azaharTex() != 0) {
                return "quitar el filtro de texturas y reiniciar" to { prefs().edit().putInt(PREF_3DS_TEX, 0).commit(); restartGame() }
            }
            if (!perfOn) {
                return "activar el rendimiento alto (shaders rapidos) y reiniciar" to { prefs().edit().putBoolean(PREF_3DS_PERF, true).commit(); restartGame() }
            }
        }
        if (!liteMode() && config.system in listOf("psp", "wii", "gamecube", "gc", "3ds", "nds", "n64")) {
            return "activar el modo ligero y reiniciar" to { setLite(true); restartGame() }
        }
        return null
    }

    /** Aviso por bajon sostenido: dice la causa y, si hay algo que aflojar, un toque lo aplica. */
    private fun showPerfPill(v: PerfWatch.Verdict) {
        if (recMode() || perfPillCount >= 3) return
        perfPillCount++
        val fix = perfFix()
        val d = resources.displayMetrics.density
        val pill = TextView(this).apply {
            text = String.format(java.util.Locale.US, "Va a %.0f FPS: %s.", v.fps, v.cause) + (fix?.let { " Toca aqui para " + it.first + "." } ?: "")
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 40 * d
                setColor(0xE6202026.toInt())
                setStroke((1 * d).toInt().coerceAtLeast(1), 0x55FFFFFF)
            }
            if (fix != null) setOnClickListener {
                perfWatch?.log("ACCION aplicada: " + fix.first)
                runCatching { container.removeView(this) }
                fix.second()
            }
        }
        container.addView(pill, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply { topMargin = (18 * d).toInt() })
        pill.postDelayed({ runCatching { container.removeView(pill) } }, 10_000)
    }

    private fun showPerfLog() {
        val w = perfWatch ?: PerfWatch(this, config.system)
        val text = w.text(40)
        android.app.AlertDialog.Builder(this)
            .setTitle("Registro de rendimiento")
            .setMessage(text)
            .setPositiveButton("Compartir") { _, _ ->
                val full = w.text(2500)
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Registro de rendimiento")
                    putExtra(Intent.EXTRA_TEXT, full)
                }, "Compartir registro"))
            }
            .setNeutralButton("Borrar") { _, _ -> w.clear(); toast("Registro borrado") }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    /** Porcentaje de bateria (-1 si no se puede leer) y si esta cargando. */
    private fun batteryInfo(): Pair<Int, Boolean> {
        val b = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1 to false
        val level = b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        val st = b.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
        val charging = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL
        return (if (level < 0 || scale <= 0) -1 else level * 100 / scale) to charging
    }

    /** Linea del panel de rendimiento: FPS, RAM libre, temperatura y bateria. */
    private fun perfLine(fps: Any, temp: String): String {
        val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val t = temp.split(", ").take(2).joinToString(" ")
        val (pct, _) = batteryInfo()
        return String.format(
            java.util.Locale.US, "%.1f FPS  |  RAM libre %.1f GB  |  %s  |  bat %d%%",
            fps, mi.availMem / 1073741824.0, t, pct,
        )
    }

    /** Aviso unico cuando la bateria esta baja; si se puede, un toque activa el modo ligero. */
    private fun batteryNotice() {
        if (recMode() || batteryWarned) return
        val (pct, charging) = batteryInfo()
        if (pct !in 0..15 || charging) return
        batteryWarned = true
        val canLite = !liteMode() && config.system in listOf("psp", "wii", "gamecube", "gc", "3ds", "nds", "n64")
        val d = resources.displayMetrics.density
        val pill = TextView(this).apply {
            text = "Bateria al $pct%. " + (if (canLite) "Toca aqui para activar el modo ligero." else "Conecta el cargador.")
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 30 * d
                setColor(0xE6202028.toInt())
            }
            if (canLite) setOnClickListener {
                setLite(true)
                toast("Modo ligero activado. Reinicia el juego para aplicarlo")
                container.removeView(this)
            }
        }
        container.addView(pill, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL,
        ).apply { topMargin = (18 * d).toInt() })
        pill.postDelayed({ runCatching { container.removeView(pill) } }, 9_000)
    }

    /** Temperaturas que el equipo deja leer (bateria y zonas termicas de CPU/GPU/SoC); "--" si no hay ninguna. */
    private fun tempText(): String {
        val parts = mutableListOf<String>()
        runCatching {
            val b = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val t = b?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            if (t > 0) parts += "bateria %.1f C".format(t / 10.0)
        }
        for (i in 0 until 40) {
            val dir = File("/sys/class/thermal/thermal_zone$i")
            val type = runCatching { File(dir, "type").readText().trim() }.getOrNull() ?: continue
            if (!(type.contains("cpu", true) || type.contains("gpu", true) || type.contains("soc", true))) continue
            val raw = runCatching { File(dir, "temp").readText().trim().toLong() }.getOrNull() ?: continue
            val c = if (raw > 1000) raw / 1000.0 else raw.toDouble()
            if (c in 1.0..130.0) parts += "%s %.1f C".format(type, c)
        }
        return if (parts.isEmpty()) "--" else parts.take(4).joinToString(", ")
    }

    private fun showDeviceInfo() {
        lifecycleScope.launch {
            val gpu = withContext(Dispatchers.Default) { DeviceProfile.gpuName() }
            val level = DeviceProfile.fullTier(gpu)
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val soc = if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MODEL else "-"
            val ram = "%.1f".format(mi.totalMem / 1073741824.0)
            val weak = if (DeviceProfile.weakChip(gpu)) " (GPU muy floja)" else ""
            val text = "GPU: " + (gpu ?: "no se pudo leer") + "\n" +
                "Nivel: " + DeviceProfile.describe(gpu) + "\n" +
                "Modo ligero sugerido: " + (if (level in 0..1) "si" else "no") + weak + "\n" +
                "Ligero extra: " + (if (litePlus()) "si" else "no") + " (nivel guardado: " + gpuTier() + ")\n" +
                "Equipo: " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n" +
                "Chip: " + soc + "\n" +
                "Android: " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ")\n" +
                "RAM: " + ram + " GB (libre " + "%.1f".format(mi.availMem / 1073741824.0) + " GB)\n" +
                "Temperatura: " + tempText() + "\n" +
                "Nucleos CPU: " + Runtime.getRuntime().availableProcessors() + "\n" +
                "Juego: " + config.system
            if (isFinishing || isDestroyed) return@launch
            android.app.AlertDialog.Builder(this@GameActivity)
                .setTitle("Mi dispositivo")
                .setMessage(text)
                .setPositiveButton("Copiar") { _, _ ->
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Mi dispositivo", text))
                    Toast.makeText(this@GameActivity, "Copiado", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cerrar", null)
                .show()
        }
    }

    /**
     * Ajustes por nivel de GPU (0 muy debil .. 4 tope), que se suman al modo ligero cuando se acepta el aviso:
     * rendimiento sostenido siempre; en 3DS, los niveles 0 y 1 usan el preset de rendimiento alto y el nivel 2 solo 1x.
     */
    private fun applyGpuTier(level: Int) {
        val e = prefs().edit().putBoolean(PREF_SUSTAINED, true)
        if (config.system == "3ds") e.putBoolean(PREF_3DS_PERF, level <= 1).putInt(PREF_3DS_RES, 0)
        e.commit()
        applySustained()
    }

    private fun sustained() = prefs().getBoolean(PREF_SUSTAINED, this::config.isInitialized && config.system == "3ds")

    /** Modo de rendimiento sostenido de Android (evita que el celular se frene al calentarse). */
    private fun applySustained() {
        try {
            val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
            if (android.os.Build.VERSION.SDK_INT >= 24 && pm.isSustainedPerformanceModeSupported) {
                window.setSustainedPerformanceMode(sustained())
            }
        } catch (_: Throwable) {
        }
    }

    private fun audioMode() = prefs().getInt(PREF_AUDIO_MODE, 0).coerceIn(0, 2)

    private fun audioApi() = prefs().getInt(PREF_AUDIO_API, 0).coerceIn(0, 1)
    /** 0 auto, 1 estirar (tono normal), 2 seguir (tono mas grave), 3 cortar (sin ajuste). */
    private fun audioSoftMode() = prefs().getInt(PREF_AUDIO_SOFT, 0).coerceIn(0, 3)
    private fun audioSoftEnv(): String = when (audioSoftMode()) {
        1 -> "2"
        2 -> "1"
        3 -> "0"
        else -> if (isHeavySystem()) "2" else "0"
    }
    private fun audioBuf() = prefs().getInt(PREF_AUDIO_BUF, if (config.system == "ps2") 1 else 0).coerceIn(0, 2)

    /** Sistemas que en un celular de gama media/baja suelen ir por debajo de la velocidad real. */
    private fun isHeavySystem() = config.system in listOf("psp", "3ds", "nds", "wii", "gamecube", "gc", "n64", "ps2", "dreamcast")

    /** Baja latencia = buffer chico (4 cuadros): responde antes pero corta el sonido si el juego se atrasa. */
    private fun lowLatencyAudio(): Boolean = when (audioMode()) {
        1 -> true
        2 -> false
        else -> !isHeavySystem()
    }

    private fun dsLandscape() = prefs().getBoolean(PREF_DS_LAND, true)

    /** 0 ambas pantallas, 1 solo la de arriba, 2 solo la de abajo (DS y 3DS). */
    private fun dsOne() = if (isDualScreen()) prefs().getInt(PREF_DS_ONE, 3).coerceIn(0, 3) else 0

    private fun dsOneLabel() = listOf("ambas", "solo arriba", "solo abajo", "arriba + mini abajo")[dsOne()]

    /** Una sola pantalla en melonDS (nombres/valores sacados de `strings` del nucleo). */
    private fun dsOneVars(): Array<Variable> = when (dsOne()) {
        1 -> arrayOf(Variable("melonds_number_of_screen_layouts", "1"), Variable("melonds_screen_layout1", "top"))
        2 -> arrayOf(Variable("melonds_number_of_screen_layouts", "1"), Variable("melonds_screen_layout1", "bottom"))
        3 -> arrayOf(Variable("melonds_number_of_screen_layouts", "1"), Variable("melonds_screen_layout1", "top-bottom"))
        else -> emptyArray()
    }

    /** Boton ⇄: cambia entre la pantalla de arriba y la de abajo (sin reiniciar, salvo si viene de la mini). */
    private fun swapScreens(view: GLRetroView) {
        val now = dsOne()
        val next = if (now == 2) 1 else 2
        prefs().edit().putInt(PREF_DS_ONE, next).commit()
        if (now == 3) {
            restartGame()
            return
        }
        try {
            if (config.system == "3ds") {
                view.updateVariables(Variable("citra_swap_screen", if (next == 1) "Top Screen" else "Bottom Screen"))
            } else {
                view.updateVariables(Variable("melonds_screen_layout1", if (next == 1) "top" else "bottom"))
            }
        } catch (e: Exception) { }
    }

    private var miniTouch = false

    private fun miniWidthFrac(): Float = prefs().getFloat(PREF_MINI_FW, -1f).takeIf { it > 0f } ?: miniSizes[miniSize()]

    /** Esquina izquierda, arriba y ancho (en pixeles) de la mini dentro de una vista w x h. */
    private fun miniRect(w: Float, h: Float): FloatArray {
        val mw = w * miniWidthFrac()
        val mh = mw * 0.75f
        val fx = prefs().getFloat(PREF_MINI_X, -1f)
        val fy = prefs().getFloat(PREF_MINI_Y, -1f)
        if (fx >= 0f && fy >= 0f) {
            return floatArrayOf((fx * w).coerceIn(0f, w - mw), (fy * h).coerceIn(0f, h - mh), mw)
        }
        val left = if (miniPos() == 0 || miniPos() == 2) w - mw else 0f
        val top = if (miniPos() == 0 || miniPos() == 1) 0f else h - mh
        return floatArrayOf(left, top, mw)
    }

    private var miniEditor: FrameLayout? = null

    /** Editor: arrastra el recuadro para mover la mini, - / + para el tamano; "Listo" guarda y reinicia el juego. */
    private fun openMiniEditor() {
        val view = retroView ?: return
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w < 1f || h < 1f) return
        val rect = miniRect(w, h)
        var left = rect[0]
        var top = rect[1]
        var mw = rect[2]
        val density = resources.displayMetrics.density
        val host = FrameLayout(this)
        host.setBackgroundColor(0x33000000)
        val box = TextView(this).apply {
            text = "MINI (arrastra)"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 12f
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0x5500AAFF)
                setStroke((3 * density).toInt(), 0xFFFFDD00.toInt())
            }
        }
        fun place() {
            val lp = FrameLayout.LayoutParams(mw.toInt().coerceAtLeast(1), (mw * 0.75f).toInt().coerceAtLeast(1))
            lp.leftMargin = left.toInt()
            lp.topMargin = top.toInt()
            box.layoutParams = lp
        }
        host.addView(box)
        place()
        var dx = 0f
        var dy = 0f
        var dragging = false
        host.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = true
                    dx = ev.x - left
                    dy = ev.y - top
                }
                MotionEvent.ACTION_MOVE -> if (dragging) {
                    left = (ev.x - dx).coerceIn(0f, w - mw)
                    top = (ev.y - dy).coerceIn(0f, h - mw * 0.75f)
                    place()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
            }
            true
        }
        fun btn(label: String, onClick: () -> Unit) = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            textSize = 16f
            setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(0xCC222222.toInt())
                setStroke(2, 0xAAFFFFFF.toInt())
            }
            setOnClickListener { onClick() }
        }
        fun resize(f: Float) {
            mw = (mw * f).coerceIn(w * 0.08f, w * 0.60f)
            left = left.coerceIn(0f, w - mw)
            top = top.coerceIn(0f, h - mw * 0.75f)
            place()
        }
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            val m = (6 * density).toInt()
            fun add(b: View) = addView(b, android.widget.LinearLayout.LayoutParams(-2, -2).apply { setMargins(m, m, m, m) })
            add(btn("\u2212") { resize(0.88f) })
            add(btn("+") { resize(1.14f) })
            add(btn("Esquina") {
                prefs().edit().remove(PREF_MINI_X).remove(PREF_MINI_Y).remove(PREF_MINI_FW).commit()
                restartGame()
            })
            add(btn("Cancelar") {
                miniEditor?.let { container.removeView(it) }
                miniEditor = null
                resumeEmulation()
            })
            add(btn("Listo") {
                prefs().edit()
                    .putFloat(PREF_MINI_X, left / w)
                    .putFloat(PREF_MINI_Y, top / h)
                    .putFloat(PREF_MINI_FW, mw / w)
                    .commit()
                restartGame()
            })
        }
        host.addView(row, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = (12 * density).toInt()
        })
        miniEditor = host
        container.addView(host, FrameLayout.LayoutParams(-1, -1))
    }

    /**
     * Con "arriba + mini abajo" solo los toques sobre la miniatura llegan al juego, convertidos a la
     * posicion que el codigo nativo espera (relativa a la imagen de arriba) para caer sobre la pantalla de abajo.
     */
    private fun routeTouch(ev: MotionEvent, view: GLRetroView): Boolean {
        if (dsOne() != 3) return view.onTouchEvent(ev)
        val act = ev.actionMasked
        if (act != MotionEvent.ACTION_DOWN && act != MotionEvent.ACTION_MOVE &&
            act != MotionEvent.ACTION_UP && act != MotionEvent.ACTION_CANCEL) return false
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w < 1f || h < 1f) return false
        val rect = miniRect(w, h)
        val left = rect[0]
        val top = rect[1]
        val mw = rect[2]
        val mh = mw * 0.75f
        if (act == MotionEvent.ACTION_DOWN) miniTouch = ev.x >= left && ev.x <= left + mw && ev.y >= top && ev.y <= top + mh
        if (!miniTouch) return false
        val u = ((ev.x - left) / mw).coerceIn(0f, 1f)
        val v = ((ev.y - top) / mh).coerceIn(0f, 1f)
        val px = if (config.system == "3ds") 2f * (0.1f + 0.8f * u) - 1f else 2f * u - 1f
        val py = v
        val ca = contentAspect()
        val sa = w / h
        val halfW = if (sa > ca) ca / sa else 1f
        val halfH = if (sa > ca) 1f else sa / ca
        val nx = (px * halfW + 1f) / 2f * w
        val ny = (py * halfH + 1f) / 2f * h
        val out = MotionEvent.obtain(ev.downTime, ev.eventTime, act, nx, ny, 0)
        val r = view.onTouchEvent(out)
        out.recycle()
        if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) miniTouch = false
        return r
    }

    private val miniSizes = listOf(0.12f, 0.16f, 0.20f, 0.26f)

    private fun miniSize() = prefs().getInt(PREF_MINI_SIZE, 1).coerceIn(0, miniSizes.size - 1)

    /** 0 arriba derecha, 1 arriba izquierda, 2 abajo derecha, 3 abajo izquierda. */
    private fun miniPos() = prefs().getInt(PREF_MINI_POS, 0).coerceIn(0, 3)

    private var lastResW = 0
    private var lastResH = 0

    private fun resScale() = maxOf(prefs().getInt(PREF_RES_SCALE, 0).coerceIn(0, 3), if (litePlusVeryWeak()) 1 else 0)

    private fun resScalePct() = listOf(100, 75, 60, 50)[resScale()]

    /** Dibuja el juego en una superficie mas chica (se estira al tamano de la pantalla): menos trabajo para la GPU. */
    private fun applyResScale(view: GLRetroView) {
        try {
            val w = view.width
            val h = view.height
            if (w < 2 || h < 2) return
            lastResW = w
            lastResH = h
            if (resScale() == 0) {
                view.holder.setSizeFromLayout()
            } else {
                val p = resScalePct() / 100f
                view.holder.setFixedSize(maxOf(2, (w * p).toInt()), maxOf(2, (h * p).toInt()))
            }
        } catch (e: Exception) { }
    }

    private fun screenSize() = prefs().getInt(PREF_SCREEN_SIZE, 4).coerceIn(0, 4)

    private fun screenSizeLabel() =
        listOf("normal", "grande (+15%)", "mas grande (+30%)", "llenar (recorta bordes)", "estirar (deforma)")[screenSize()]

    /** Proporcion aproximada de la imagen del juego (ancho/alto), para "llenar" y "estirar". */
    private fun contentAspect(): Float = when (config.system) {
        "nds" -> if (dsOne() != 0) 4f / 3f else if (dsLandscape()) 8f / 3f else 2f / 3f
        "3ds" -> when (dsOne()) {
            1, 3 -> 5f / 3f
            2 -> 4f / 3f
            else -> if (dsLandscape()) 3f else 5f / 6f
        }
        "psp" -> 16f / 9f
        "gba" -> 3f / 2f
        "gb", "gbc" -> 10f / 9f
        "gb2" -> 20f / 9f
        else -> 4f / 3f
    }

    /** Vista del juego: normal, o mas grande que la pantalla (el exceso se recorta) para llenarla. */
    private fun gameParams(dsSplit: Pair<Int, Int>?): FrameLayout.LayoutParams {
        if (dsSplit != null) return FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dsSplit.first, Gravity.TOP)
        if (dsOne() == 3) {
            return FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val s = when (screenSize()) {
            1 -> 1.15f
            2 -> 1.30f
            3 -> {
                val sa = w / h
                val ca = contentAspect()
                maxOf(sa / ca, ca / sa).coerceIn(1f, 3f)
            }
            else -> 1f
        }
        if (s <= 1.001f) {
            return FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        return FrameLayout.LayoutParams((w * s).toInt(), (h * s).toInt(), Gravity.CENTER)
    }

    /** "Estirar": agranda la imagen en un solo eje hasta tocar los bordes (deforma un poco; no en DS/3DS por el toque). */
    private fun applyStretch(view: View, dsSplit: Pair<Int, Int>?) {
        if (screenSize() != 4 || dsSplit != null || !isDualScreen()) return
        if (isDualScreen() && dsOne() != 1) return
        try {
            val dm = resources.displayMetrics
            val sa = dm.widthPixels.toFloat() / dm.heightPixels.toFloat()
            val ca = contentAspect()
            if (sa > ca) view.scaleX = sa / ca else view.scaleY = ca / sa
        } catch (e: Exception) { }
    }

    /** Sonido DS: 0 Estable (None, 10-bit: lo mas liviano, suena seco), 1 Equilibrado (Cosine, 16-bit), 2 Calidad (Cubic, 16-bit). */
    private fun dsSoundLevel() = prefs().getInt(PREF_DS_SOUND, 1).coerceIn(0, 2)

    /** Servidor online de DS: 0 Kaeru WFC (por defecto del nucleo), 1 Wiimmfi (el mas usado en Mario Kart DS), 2 AltWFC. Todos los jugadores deben usar el mismo. */
    private fun dsWfcLevel() = prefs().getInt(PREF_DS_WFC, 0).coerceIn(0, 2)

    private fun dsWfcLabel() = listOf("Kaeru WFC", "Wiimmfi", "AltWFC")[dsWfcLevel()]

    private fun dsWfcValue() = listOf("Kaeru WFC (178.62.43.212)", "Wiimmfi (95.217.77.181)", "AltWFC (172.104.88.237)")[dsWfcLevel()]

    private fun dsSoundLabel() = listOf("Estable", "Equilibrado", "Calidad")[dsSoundLevel()]

    private fun dsSoundVars(): Array<Variable> = when (dsSoundLevel()) {
        0 -> arrayOf(Variable("melonds_audio_interpolation", "None"), Variable("melonds_audio_bitdepth", "10-bit"))
        2 -> arrayOf(Variable("melonds_audio_interpolation", "cubic"), Variable("melonds_audio_bitdepth", "16-bit"))
        else -> arrayOf(Variable("melonds_audio_interpolation", "cosine"), Variable("melonds_audio_bitdepth", "16-bit"))
    }

    /**
     * Modo estable para las consolas pesadas (DS, 3DS, Wii, GameCube): velocidad al 100% (sin bajar el reloj),
     * resolucion 1x, rendimiento sostenido, audio con buffer grande y los presets de rendimiento ya probados.
     */
    private fun setStable() {
        val e = prefs().edit().putBoolean(PREF_SUSTAINED, true).putInt(PREF_AUDIO_MODE, 2)
        when (config.system) {
            "nds" -> e.putBoolean(PREF_DS_PERF, true).putInt(PREF_DS_SOUND, 1)
            "3ds" -> e.putBoolean(PREF_3DS_PERF, true).putInt(PREF_3DS_RES, 0).putInt(PREF_3DS_CLOCK, 0)
            "ps2" -> e.putInt(PREF_PS2_OPT, 0).putInt(PREF_RESOLUTION, 0)
            else -> e.putInt(PREF_DOLPHIN_OPT, 0).putInt(PREF_RESOLUTION, 0).putInt(PREF_DOLPHIN_CLOCK, 0)
        }
        e.commit()
        applySustained()
    }

    /** DS y 3DS: dos pantallas apiladas, la de abajo es tactil. */
    private fun isDualScreen() = config.system == "nds" || config.system == "3ds"

    /** 0 = Auto, 1 = OpenGL, 2 = Vulkan, 3 = Software (citra_graphics_api). */
    private fun azaharApi() = prefs().getInt(PREF_3DS_API, 0).coerceIn(0, 3)

    /** 0 automatico (Vulkan se invierte, el resto no), 1 siempre, 2 nunca. */
    private fun flip3dsMode() = prefs().getInt(PREF_3DS_FLIP_MODE, 0).coerceIn(0, 2)

    private fun flip3ds() = when (flip3dsMode()) {
        1 -> true
        2 -> false
        else -> azaharApi() == 2
    }

    private fun flip3dsLabel() = when (flip3dsMode()) {
        1 -> "si"
        2 -> "no"
        else -> "automatico (" + (if (flip3ds()) "si" else "no") + ")"
    }

    private fun azaharApiLabel() = when (azaharApi()) {
        1 -> "OpenGL"
        2 -> "Vulkan"
        3 -> "Software"
        else -> "Auto"
    }

    private fun azaharVariables(): Array<Variable> = azaharExtra() + azaharApiVars()

    private fun azaharApiVars(): Array<Variable> = when (azaharApi()) {
        1 -> arrayOf(Variable("citra_graphics_api", "OpenGL"))
        2 -> arrayOf(Variable("citra_graphics_api", "Vulkan"))
        3 -> arrayOf(Variable("citra_graphics_api", "Software"))
        else -> emptyArray()
    }

    private fun azaharTex() = prefs().getInt(PREF_3DS_TEX, 1).coerceIn(0, 3)

    /** Valor de citra_texture_filter (null = no tocar la opcion). */
    private fun azaharTexLabel(): String? = when (azaharTex()) {
        1 -> "ScaleForce"
        2 -> "xBRZ"
        3 -> "Bicubic"
        else -> null
    }

    private fun azaharRes() = prefs().getInt(PREF_3DS_RES, 0).coerceIn(0, 3)

    /** 3DS: 0 = 100%, 1 = 80%, 2 = 70%, 3 = 60%. Los juegos pesados conocidos (Luigi's Mansion) arrancan al 70% la primera vez. */
    private fun azaharClock() = prefs().getInt(PREF_3DS_CLOCK, if (config.title.lowercase().contains("luigi")) 2 else 0).coerceIn(0, 3)

    /**
     * Preset de rendimiento de la 3DS (multiplicacion de shaders rapida, sin filtro de texturas). Si la persona no lo
     * eligio, se activa solo en GPUs de nivel bajo o medio (0 a 2), donde la 3DS necesita todo el margen posible.
     */
    private fun azaharPerf() = prefs().getBoolean(PREF_3DS_PERF, gpuTier() in 0..2)

    private fun azaharOld() = prefs().getBoolean("azahar_old3ds", false)

    // --- arranque seguro de la 3DS -------------------------------------------
    private fun azaharFails() = prefs().getInt(PREF_3DS_FAILS, 0)

    /** Borra la cache de shaders del emulador de 3DS (si se corrompe, el juego se queda en blanco al arrancar). */
    private fun clearAzaharShaderCache(): Int {
        var n = 0
        val dirs = filesDir.walkTopDown().maxDepth(8)
            .filter { it.isDirectory && it.name == "shaders" && it.parentFile?.name == "Azahar" }.toList()
        for (d in dirs) if (d.deleteRecursively()) n++
        return n
    }

    /**
     * Si la vez anterior el juego no llego a dibujar ni un cuadro (se congelo y se cerro la app), limpia la cache de shaders
     * y, si se repite, la apaga. Se marca "arrancando" y se desmarca cuando sale el primer cuadro.
     */
    private fun azaharStartGuard() {
        val p = prefs()
        if (p.getBoolean(PREF_3DS_STARTING, false)) {
            val fails = p.getInt(PREF_3DS_FAILS, 0) + 1
            p.edit().putInt(PREF_3DS_FAILS, fails).commit()
            val n = clearAzaharShaderCache()
            perfWatch?.log("la vez anterior no llego al primer cuadro (fallos seguidos: $fails); cache de shaders borrada: $n")
            Toast.makeText(
                this,
                "La vez anterior no arranco. Limpie la cache de shaders" + (if (fails >= 2) " y la apague por seguridad." else "."),
                Toast.LENGTH_LONG,
            ).show()
        }
        p.edit().putBoolean(PREF_3DS_STARTING, true).commit()
    }

    // --- inclinacion de la 3DS con los sensores del telefono ------------------
    /** 0 = telefono, 1 = telefono con los ejes invertidos, 2 = apagada, 3 = stick derecho, 4 = stick derecho invertido. */
    private fun tiltMode() = prefs().getInt(PREF_TILT, if (config.title.lowercase().contains("kirby")) 4 else 0).coerceIn(0, 4)

    private var tiltMgr: android.hardware.SensorManager? = null
    private var tiltListener: android.hardware.SensorEventListener? = null
    private val tiltAcc = FloatArray(3)
    private val tiltGyr = FloatArray(3)

    private fun sendTilt(ax: Float, ay: Float, az: Float, gx: Float, gy: Float, gz: Float) {
        com.swordfish.libretrodroid.LibretroDroid.setRaineySensors(ax, ay, az, gx, gy, gz)
    }

    private fun startTilt() {
        if (!this::config.isInitialized || config.system != "3ds" || tiltListener != null) return
        if (tiltMode() >= 2) {
            sendTilt(0f, 0f, -1f, 0f, 0f, 0f)
            return
        }
        val mgr = getSystemService(SENSOR_SERVICE) as? android.hardware.SensorManager ?: return
        val acc = mgr.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) ?: return
        val gyr = mgr.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE)
        tiltAcc.fill(0f)
        tiltGyr.fill(0f)
        val l = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                @Suppress("DEPRECATION") val rot = windowManager.defaultDisplay.rotation
                val x = e.values[0]
                val y = e.values[1]
                val z = e.values[2]
                // Ejes del telefono -> ejes de la pantalla en horizontal.
                val sx: Float
                val sy: Float
                when (rot) {
                    android.view.Surface.ROTATION_90 -> { sx = -y; sy = x }
                    android.view.Surface.ROTATION_180 -> { sx = -x; sy = -y }
                    android.view.Surface.ROTATION_270 -> { sx = y; sy = -x }
                    else -> { sx = x; sy = y }
                }
                val dst = if (e.sensor.type == android.hardware.Sensor.TYPE_ACCELEROMETER) tiltAcc else tiltGyr
                dst[0] = sx
                dst[1] = sy
                dst[2] = z
                val inv = if (tiltMode() == 1) -1f else 1f
                val g = 9.80665f
                // Ejes de la 3DS: giro de 180 grados sobre el eje X de la pantalla (reposo plano = 0, 0, -1 g).
                sendTilt(
                    inv * tiltAcc[0] / g, -inv * tiltAcc[1] / g, -tiltAcc[2] / g,
                    inv * tiltGyr[0], -inv * tiltGyr[1], -tiltGyr[2],
                )
            }

            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}
        }
        tiltListener = l
        tiltMgr = mgr
        mgr.registerListener(l, acc, android.hardware.SensorManager.SENSOR_DELAY_GAME)
        if (gyr != null) mgr.registerListener(l, gyr, android.hardware.SensorManager.SENSOR_DELAY_GAME)
    }

    // Inclinacion virtual: el stick derecho de la pantalla inclina la "consola" (angulo y velocidad de giro).
    private var vtA = 0f
    private var vtB = 0f
    private var vtT = 0L
    private val vtStop = Runnable { vtSend(vtA, vtB, 0f, 0f) }

    private fun vtSend(a: Float, b: Float, ga: Float, gb: Float) {
        val inv = if (tiltMode() == 4) -1f else 1f
        val sa = Math.sin(a.toDouble()).toFloat()
        val ca = Math.cos(a.toDouble()).toFloat()
        val sb = Math.sin(b.toDouble()).toFloat()
        val cb = Math.cos(b.toDouble()).toFloat()
        // Mismos ejes que con el telefono: derecha = borde derecho abajo, abajo = borde de abajo hacia abajo.
        sendTilt(inv * -sa, -inv * sb, -(ca * cb), inv * gb, -inv * ga, 0f)
    }

    private fun virtualTilt(x: Float, y: Float) {
        val a = x * 0.55f
        val b = y * 0.55f
        val now = android.os.SystemClock.uptimeMillis()
        val first = vtT == 0L
        val dt = (now - vtT).coerceAtLeast(8L) / 1000f
        vtT = now
        val ga = if (first) 0f else ((a - vtA) / dt).coerceIn(-6f, 6f)
        val gb = if (first) 0f else ((b - vtB) / dt).coerceIn(-6f, 6f)
        vtA = a
        vtB = b
        vtSend(a, b, ga, gb)
        window.decorView.removeCallbacks(vtStop)
        window.decorView.postDelayed(vtStop, 60)
    }

    private fun tiltReport(): String {
        fun stat(i: Int) = com.swordfish.libretrodroid.LibretroDroid.getRaineySensorStat(i)
        val mgr = getSystemService(SENSOR_SERVICE) as? android.hardware.SensorManager
        val hasAcc = mgr?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) != null
        val hasGyr = mgr?.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null
        fun f(v: Float) = String.format(java.util.Locale.US, "%.2f", v)
        return "Telefono: acelerometro " + (if (hasAcc) "si" else "NO") + ", giroscopio " + (if (hasGyr) "si" else "NO") +
            ", escucha " + (if (tiltListener != null) "si" else "NO") +
            "\nAcel " + f(tiltAcc[0]) + " " + f(tiltAcc[1]) + " " + f(tiltAcc[2]) +
            "\nGiro " + f(tiltGyr[0]) + " " + f(tiltGyr[1]) + " " + f(tiltGyr[2]) +
            "\nNucleo: pidio sensores " + stat(0) + " veces, activados " + stat(1) +
            ", lecturas " + stat(2)
    }

    private fun stopTilt() {
        tiltListener?.let { tiltMgr?.unregisterListener(it) }
        tiltListener = null
        tiltMgr = null
    }

    private fun applyTilt() {
        stopTilt()
        startTilt()
    }

    private var hintSession: android.os.PerformanceHintManager.Session? = null
    private var hintTried = false

    /** Android 12+: avisa al sistema que el juego va por debajo de 60 FPS para que suba la CPU (ADPF). */
    private fun startHint() {
        val mgr = getSystemService(android.os.PerformanceHintManager::class.java)
        if (mgr == null) {
            perfWatch?.log("pista de rendimiento (ADPF): no disponible")
            return
        }
        val tids = java.io.File("/proc/self/task").listFiles()
            ?.filter { t -> try { java.io.File(t, "comm").readText().trim().startsWith("GLThread") } catch (_: Throwable) { false } }
            ?.mapNotNull { it.name.toIntOrNull() }?.toIntArray()
        if (tids == null || tids.isEmpty()) {
            perfWatch?.log("pista de rendimiento (ADPF): no encontre el hilo del juego")
            return
        }
        hintSession = mgr.createHintSession(tids, 16_666_666L)
        perfWatch?.log("pista de rendimiento (ADPF): " + (if (hintSession != null) "activa en " + tids.size + " hilo(s)" else "el sistema la rechazo"))
    }

    private fun reportHint(fps: Float) {
        if (android.os.Build.VERSION.SDK_INT < 31 || fps < 1f) return
        try {
            if (hintSession == null && !hintTried) {
                hintTried = true
                startHint()
            }
            hintSession?.reportActualWorkDuration((1_000_000_000.0 / fps).toLong())
        } catch (_: Throwable) {
            hintSession = null
        }
    }

    /** null = el valor normal del nucleo (100%). */
    private fun azaharClockValue(): String? =
        if (azaharClock() <= 1 && litePlusVeryWeak()) "70%" else listOf(null, "80%", "70%", "60%")[azaharClock()]

    private fun azaharResLabel() = if (azaharRes() == 0) "1x (Native)" else "${azaharRes() + 1}x"

    /**
     * Diseno de pantallas (lado a lado en horizontal) y, si se pidio, el preset de rendimiento.
     * Los valores del diseno y la resolucion salen del core de Citra (`strings`); en Azahar pueden
     * variar: si el core no reconoce un valor, lo ignora y queda el predeterminado.
     */
    private fun azaharExtra(): Array<Variable> {
        val v = mutableListOf(
            Variable("citra_layout_option",
                if (dsOne() in 1..2) "Single Screen Only" else if (dsOne() == 0 && dsLandscape()) "Side by Side" else "Default Top-Bottom Screen"),
        )
        if (dsOne() in 1..2) v += Variable("citra_swap_screen", if (dsOne() == 1) "Top Screen" else "Bottom Screen")
        // Tras dos arranques fallidos seguidos se apaga la cache de shaders en disco (una cache dañada congela el inicio).
        v += Variable("citra_use_disk_shader_cache", if (azaharFails() >= 2) "disabled" else "enabled")
        if (!litePlusWeak() && !azaharPerf()) azaharTexLabel()?.let { v += Variable("citra_texture_filter", it) }
        // El stick derecho solo mueve el stick C (si tambien moviera el puntero tactil, estorbaria en la pantalla de abajo).
        v += Variable("citra_analog_function", "C-Stick")
        v += Variable("citra_audio_emulation", "hle")
        if (azaharOld()) v += Variable("citra_is_new_3ds", "Original 3DS")
        val perf = azaharPerf()
        v += Variable("citra_resolution_factor", azaharResLabel())
        azaharClockValue()?.let { v += Variable("citra_cpu_clock_percentage", it) }
        if (perf) {
            v += Variable("citra_use_cpu_jit", "enabled")
            v += Variable("citra_use_shader_jit", "enabled")
            v += Variable("citra_shaders_accurate_mul", "disabled")
            v += Variable("citra_use_hw_shader", "enabled")
            v += Variable("citra_texture_sampling", "Game Controlled")
        }
        return v.toTypedArray()
    }

    /** Con un renderizador distinto de Auto: si la app muere antes de 15 s, el proximo arranque vuelve a Auto. */
    private fun markAzaharTrial() {
        if (config.system == "3ds") PerfWatch(this, config.system).log("arranque 3DS: renderizador pedido = " + azaharApiLabel())
        if (config.system != "3ds" || azaharApi() == 0) return
        prefs().edit().putBoolean(PREF_3DS_TRIAL, true).commit()
        container.postDelayed({
            prefs().edit().putBoolean(PREF_3DS_TRIAL, false).apply()
            perfWatch?.log("el renderizador " + azaharApiLabel() + " arranco bien (15 s sin cierres)")
        }, 15_000L)
    }

    private fun revertFailedAzaharTrial() {
        if (!prefs().getBoolean(PREF_3DS_TRIAL, false)) return
        PerfWatch(this, config.system).log("el renderizador " + azaharApiLabel() + " NO arranco (la app se cerro antes de 15 s): se vuelve a Auto")
        prefs().edit().putBoolean(PREF_3DS_TRIAL, false).putInt(PREF_3DS_API, 0).commit()
        Toast.makeText(this, "El renderizador elegido no arranco. Volvi a Auto.", Toast.LENGTH_LONG).show()
    }

    // --- modo grabacion ------------------------------------------------------
    private fun recMode() = prefs().getBoolean(PREF_REC, false)

    /**
     * Modo grabacion: la configuracion mas estable y liviana para grabar la pantalla del telefono. Activa el modo ligero
     * (resolucion 1x y presets de rendimiento), el rendimiento sostenido (menos subidas y bajadas por calor) y oculta
     * medidores y avisos para que no salgan en el video. Al desactivarlo vuelve a como estaba.
     */
    private fun setRec(on: Boolean) {
        val canLite = config.system in listOf("psp", "wii", "gamecube", "gc", "3ds", "nds", "n64", "ps2")
        val p = prefs()
        if (on) {
            p.edit().putBoolean(PREF_REC_PREV_LITE, liteMode()).putBoolean(PREF_REC_PREV_FPS, fpsCounterEnabled())
                .putBoolean(PREF_REC_PREV_PANEL, perfPanelEnabled()).putBoolean(PREF_REC_PREV_SUST, sustained()).commit()
            if (canLite) setLite(true)
            p.edit().putBoolean(PREF_REC, true).putBoolean(PREF_FPS, false).putBoolean(PREF_PERF_PANEL, false)
                .putBoolean(PREF_SUSTAINED, true).commit()
        } else {
            if (canLite) setLite(p.getBoolean(PREF_REC_PREV_LITE, false))
            p.edit().putBoolean(PREF_REC, false).putBoolean(PREF_FPS, p.getBoolean(PREF_REC_PREV_FPS, false))
                .putBoolean(PREF_PERF_PANEL, p.getBoolean(PREF_REC_PREV_PANEL, false))
                .putBoolean(PREF_SUSTAINED, p.getBoolean(PREF_REC_PREV_SUST, false)).commit()
        }
    }

    /** Modo ligero = presets de rendimiento ya existentes: PSP "Rendimiento" o Dolphin "Rendimiento", resolucion 1x. */
    private fun setLite(on: Boolean) {
        val e = prefs().edit().putBoolean(PREF_LITE, on)
        if (config.system == "psp") e.putInt(PREF_PSP_GFX, if (on) 1 else 0)
        else if (config.system == "3ds") e.putBoolean(PREF_3DS_PERF, on).putInt(PREF_3DS_RES, 0).putInt(PREF_3DS_CLOCK, if (on) 1 else 0)
        else if (config.system == "nds") e.putBoolean(PREF_DS_PERF, on)
        else if (config.system == "ps2") e.putInt(PREF_PS2_OPT, if (on) 0 else 1)
        else if (config.system == "n64") e.putInt(PREF_N64_OPT, if (on) 1 else 0)
        else e.putInt(PREF_DOLPHIN_OPT, if (on) 0 else 1)
        if (on) e.putInt(PREF_RESOLUTION, 0)
        e.putInt(PREF_AUDIO_MODE, if (on) 2 else 0)
        e.commit()
    }

    /** Primera vez: si la GPU es floja, ofrece el modo ligero. PSP solo en GPU basica; GameCube/Wii tambien en media. */
    /** Evita ofrecer "Liberar espacio" justo antes de reiniciar por haber activado el modo ligero. */
    private var liteRestarting = false

    private fun offerLiteMode(next: () -> Unit) {
        if (recMode()) { next(); return }
        if (config.system !in listOf("psp", "wii", "gamecube", "gc", "3ds", "nds", "n64")) { next(); return }
        if (prefs().getBoolean(PREF_LITE_ASKED, false)) { rememberGpuTier(); next(); return }
        lifecycleScope.launch {
            val gpu = withContext(Dispatchers.Default) { DeviceProfile.gpuName() }
            val tier = DeviceProfile.tier(gpu)
            DeviceProfile.fullTier(gpu).let { if (it >= 0) prefs().edit().putInt(PREF_GPU_TIER, it.coerceIn(0, 4)).apply() }
            val heavy = config.system != "psp"
            if (tier > 1 || (tier == 1 && !heavy)) {
                prefs().edit().putBoolean(PREF_LITE_ASKED, true).apply()
                next()
                return@launch
            }
            if (isFinishing || isDestroyed) return@launch
            showLiteDialog(gpu, tier, next)
        }
    }

    private fun showLiteDialog(gpu: String?, tier: Int, next: () -> Unit) {
        val gpuText = if (gpu.isNullOrBlank()) "tu GPU" else "$gpu (${DeviceProfile.describe(gpu)})"
        val details = if (config.system == "n64") {
            "- N64 optimizacion: Rendimiento (hilo de render, sin copias a RDRAM, sin suavizados)\n" +
                "- Rendimiento sostenido y audio estable\n\n"
        } else if (config.system == "nds") {
            "- Rendimiento alto de DS (audio sin interpolacion, 10 bits)\n" +
                "- Audio estable (buffer mas grande, menos cortes)\n" +
                "- Rendimiento sostenido (el celular no baja la velocidad al calentarse)\n\n"
        } else if (config.system == "3ds") {
            "- Resolucion interna 1x (nativa)\n" +
                "- Rendimiento alto (menos precision en el GPU, puede haber pequenos fallos graficos)\n" +
                "- La 3DS es muy exigente: aun asi puede no ir fluido en juegos pesados\n\n"
        } else if (config.system == "psp") {
            "- Graficos PSP: Rendimiento (salto de cuadros automatico, sin lecturas de GPU)\n" +
                "- Resolucion interna 1x (480x272)\n\n"
        } else {
            "- Resolucion interna 1x\n" +
                "- Optimizacion Dolphin: Rendimiento (shaders asincronos, fastmem, hilo de CPU, " +
                "profundidad y texturas rapidas, disco rapido, EFB a textura)\n\n"
        } + "Todo se puede cambiar despues en el menu."
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Modo ligero")
            .setMessage("Detectamos $gpuText. Tu dispositivo es mas debil. Activar el modo ligero para que el juego vaya mas fluido? Puedes cambiarlo despues en el menu.")
            .setPositiveButton("Activar") { _, _ ->
                setLite(true)
                prefs().edit().putBoolean(PREF_LITE_ASKED, true).commit()
                applyGpuTier(DeviceProfile.fullTier(gpu))
                liteRestarting = true
                restartGame()
            }
            .setNegativeButton("Ahora no") { _, _ -> prefs().edit().putBoolean(PREF_LITE_ASKED, true).apply() }
            .setNeutralButton("Ver que cambia", null)
            .setOnCancelListener { prefs().edit().putBoolean(PREF_LITE_ASKED, true).apply() }
            .setOnDismissListener { if (!liteRestarting && !isFinishing && !isDestroyed) next() }
            .create()
        dialog.show()
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            dialog.setMessage(details)
            it.visibility = View.GONE
        }
    }

    /** Sistemas con juegos de varios jugadores en el mismo equipo (cada mando Bluetooth toma el siguiente puerto). DS, 3DS y PSP son de un solo jugador. */
    private fun multiPadSystem() = config.system in listOf("n64", "gb2", "wii", "gamecube", "gc", "ps2", "psx", "dreamcast", "snes", "nes", "genesis", "pce")

    private fun padModeLevel() = prefs().getInt(PREF_PAD_MODE, 0).coerceIn(0, 2)

    private fun pspGfxLevel() =
        prefs().getInt(PREF_PSP_GFX, 0).coerceIn(0, PpssppGraphics.levels().size - 1)

    private fun pspFsLevel() =
        prefs().getInt(PREF_PSP_FS, 0).coerceIn(0, PspFrameskip.levels().size - 1)

    private fun n64Level() =
        prefs().getInt(PREF_N64_OPT, 0).coerceIn(0, N64Options.levels().size - 1)

    // --- mods and save import ----------------------------------------------------

    private val modExtensions = setOf(
        "iso", "cso", "pbp", "chd", "z64", "n64", "v64", "gcm", "rvz", "wbfs", "ciso", "gcz", "wad", "nfs",
    )

    /** The mod/replacement game file, when the person loaded one. */
    private fun modFile(): File? =
        prefs().getString(PREF_MOD_PATH, null)?.let { File(it) }?.takeIf { it.exists() }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "mod.bin"

    private fun importMod(uri: Uri) {
        val name = displayName(uri).replace(Regex("[^A-Za-z0-9._ -]"), "_")
        if (name.substringAfterLast('.', "").lowercase() !in modExtensions) {
            Toast.makeText(this, "Formato no soportado: $name", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Copiando $name... puede tardar", Toast.LENGTH_LONG).show()
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    val dir = File(filesDir, "mod").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val tmp = File(dir, "$name.tmp")
                    contentResolver.openInputStream(uri)!!.use { input ->
                        tmp.outputStream().use { input.copyTo(it, 1 shl 20) }
                    }
                    val target = File(dir, name)
                    tmp.renameTo(target)
                    prefs().edit().putString(PREF_MOD_PATH, target.absolutePath).commit()
                    null
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to import mod", e)
                    e.message ?: "error"
                }
            }
            if (error == null) {
                Toast.makeText(this@GameActivity, "Listo: $name", Toast.LENGTH_SHORT).show()
                restartGame()
            } else {
                Toast.makeText(this@GameActivity, "No se pudo copiar: $error", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun clearMod() {
        File(filesDir, "mod").listFiles()?.forEach { it.delete() }
        prefs().edit().remove(PREF_MOD_PATH).commit()
        restartGame()
    }

    /** The copy of a linked game that was moved into app storage; only valid for the same source path. */
    private fun movedFile(): File? {
        if (!config.linked) return null
        if (prefs().getString(PREF_MOVED_FROM, null) != config.rom) return null
        return prefs().getString(PREF_MOVED_PATH, null)?.let { File(it) }?.takeIf { it.exists() }
    }

    private fun canMoveGame() =
        config.linked && config.files.size <= 1 && movedFile() == null && File(config.rom).exists()

    /**
     * Copies the linked game into app storage, then restarts. The original is deleted at the
     * next start (prepareAndStart), once the core no longer has it open.
     */
    private fun moveGameIntoApp() {
        val src = File(config.rom)
        val free = StatFs(filesDir.absolutePath).availableBytes
        if (free < src.length() + (50L shl 20)) {
            Toast.makeText(this, "No hay espacio libre suficiente para mover el juego", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Moviendo el juego... no cierres la app", Toast.LENGTH_LONG).show()
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    val dir = File(filesDir, "game").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val tmp = File(dir, src.name + ".tmp")
                    src.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 20) } }
                    if (tmp.length() != src.length()) {
                        tmp.delete()
                        "la copia quedo incompleta"
                    } else {
                        val target = File(dir, src.name)
                        tmp.renameTo(target)
                        prefs().edit()
                            .putString(PREF_MOVED_PATH, target.absolutePath)
                            .putString(PREF_MOVED_FROM, config.rom)
                            .commit()
                        null
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to move game", e)
                    e.message ?: "error"
                }
            }
            if (error == null) {
                Toast.makeText(this@GameActivity, "Listo. Reiniciando para borrar el original", Toast.LENGTH_LONG).show()
                restartGame()
            } else {
                Toast.makeText(this@GameActivity, "No se pudo mover: $error", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** First launch of a linked game: offer to keep a single copy inside the app. Asked once per source file. */
    private fun offerMoveGame() {
        if (isFinishing || isDestroyed || recMode()) return
        if (!canMoveGame()) return
        if (prefs().getString(PREF_ASKED_MOVE, null) == config.rom) return
        prefs().edit().putString(PREF_ASKED_MOVE, config.rom).apply()
        val mb = File(config.rom).length() shr 20
        android.app.AlertDialog.Builder(this)
            .setTitle("Liberar espacio")
            .setMessage(
                "Mover el juego dentro de la app y borrar el ISO original? Queda una sola copia ($mb MB). " +
                    "Si desinstalas la app, el juego se borra con ella. Tambien podes hacerlo despues desde el menu.",
            )
            .setPositiveButton("Mover y borrar ISO") { _, _ -> moveGameIntoApp() }
            .setNegativeButton("Ahora no", null)
            .show()
    }

    /** Core options that make a core use an imported mod (texture packs, cheats). */
    private fun modTextureVariables(): List<Variable> {
        if (!prefs().getBoolean(PREF_MOD_TEX, false)) return emptyList()
        return when (config.system) {
            "psp" -> listOf(
                Variable("ppsspp_texture_replacement", "enabled"),
                Variable("ppsspp_cheats", "enabled"),
            )
            "n64" -> listOf(
                Variable("mupen64plus-txHiresEnable", "True"),
                Variable("mupen64plus-txHiresFullAlphaChannel", "True"),
            )
            "gamecube", "wii", "gc" -> listOf(
                Variable("dolphin_load_custom_textures", "enabled"),
                Variable("dolphin_cheats_enabled", "enabled"),
            )
            else -> emptyList()
        }
    }

    private fun importModZip(uri: Uri) {
        val name = displayName(uri)
        Toast.makeText(this, "Importando $name... puede tardar", Toast.LENGTH_LONG).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val key = (modFile() ?: currentRom)?.let { GameId.detect(it, config.system) }
                    val msg = contentResolver.openInputStream(uri)!!.use { saves.importMod(name, it, config.system, key) }
                    if (key != null) "$msg (juego: $key)" else "$msg (no pude leer el ID del juego)"
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to import mod zip", e)
                    "Error: ${e.message}"
                }
            }
            Toast.makeText(this@GameActivity, result, Toast.LENGTH_LONG).show()
            if (result.startsWith("OK")) {
                prefs().edit().putBoolean(PREF_MOD_TEX, true).commit()
                restartGame()
            }
        }
    }

    /** Applies an IPS/BPS/PPF patch to the original game file and plays the result. */
    private fun applyPatch(uri: Uri) {
        val base = currentRom
        if (base == null || !base.exists()) {
            Toast.makeText(this, "No encuentro el juego base para parchear", Toast.LENGTH_LONG).show()
            return
        }
        val free = StatFs(filesDir.absolutePath).availableBytes
        if (free < base.length() + (50L shl 20)) {
            Toast.makeText(this, "No hay espacio libre suficiente para el juego parcheado", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Aplicando ${displayName(uri)}... puede tardar", Toast.LENGTH_LONG).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val dir = File(filesDir, "mod").apply { mkdirs() }
                val tmp = File(dir, "patch.tmp")
                try {
                    val size = contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                    if (size > (200L shl 20)) return@withContext "El parche es demasiado grande"
                    val patch = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val res = RomPatcher.apply(base, patch, tmp)
                    if (res != "OK") {
                        tmp.delete()
                        return@withContext res
                    }
                    dir.listFiles()?.forEach { if (it != tmp) it.delete() }
                    val ext = base.extension
                    val target = File(dir, base.nameWithoutExtension + " (patched)" + if (ext.isEmpty()) "" else ".$ext")
                    tmp.renameTo(target)
                    prefs().edit().putString(PREF_MOD_PATH, target.absolutePath).commit()
                    "OK"
                } catch (e: Exception) {
                    tmp.delete()
                    Log.e(TAG, "Failed to apply patch", e)
                    "Error: ${e.message}"
                }
            }
            if (result == "OK") {
                Toast.makeText(this@GameActivity, "Parche aplicado. Reiniciando...", Toast.LENGTH_LONG).show()
                restartGame()
            } else {
                Toast.makeText(this@GameActivity, result, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** 0 = core default, 1 = OpenGL, 2 = Vulkan. */
    private fun pspBackend() = prefs().getInt(PREF_PSP_BACKEND, 0).coerceIn(0, 2)

    private fun pspBackendLabel() = when (pspBackend()) {
        1 -> "OpenGL"
        2 -> "Vulkan"
        else -> "Auto"
    }

    private fun pspBackendVariables(): List<Variable> {
        if (config.system != "psp") return emptyList()
        return when (startedPspBackend) {
            1 -> listOf(Variable("ppsspp_backend", "opengl"))
            2 -> listOf(Variable("ppsspp_backend", "vulkan"))
            else -> emptyList()
        }
    }

    /** While a non-default backend is starting, remember it; if the app dies first, undo it next launch. */
    private fun markBackendTrial() {
        if (config.system != "psp" || pspBackend() == 0) return
        prefs().edit().putBoolean(PREF_BACKEND_TRIAL, true).commit()
        container.postDelayed({ prefs().edit().putBoolean(PREF_BACKEND_TRIAL, false).apply() }, 20_000L)
    }

    private fun revertFailedBackendTrial() {
        if (!prefs().getBoolean(PREF_BACKEND_TRIAL, false)) return
        prefs().edit().putBoolean(PREF_BACKEND_TRIAL, false).putInt(PREF_PSP_BACKEND, 0).commit()
        Toast.makeText(this, "El motor grafico elegido no arranco. Volvi a Auto.", Toast.LENGTH_LONG).show()
    }

    private var ipSavedCb: (() -> Unit)? = null

    private fun pspNetLabel(): String = when (prefs().getString(PREF_NET_SCAN, null)) {
        PspNet.YES -> "si, tiene multijugador"
        PspNet.MAYBE -> "posible"
        PspNet.NO -> "no detectado"
        PspNet.UNKNOWN -> "no se pudo analizar"
        else -> "analizando..."
    }

    /** Analiza el ISO una sola vez (en segundo plano) y avisa si parece tener multijugador. */
    private fun detectPspMultiplayer(rom: File) {
        if (prefs().getString(PREF_NET_SCAN, null) != null) return
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { PspNet.scan(rom) }
            prefs().edit().putString(PREF_NET_SCAN, r).apply()
            menu.refresh()
            when (r) {
                PspNet.YES -> Toast.makeText(this@GameActivity, "Este juego tiene multijugador. Menu > Asistente multijugador PSP", Toast.LENGTH_LONG).show()
                PspNet.MAYBE -> Toast.makeText(this@GameActivity, "Este juego podria tener multijugador. Menu > Asistente multijugador PSP", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun applyNet(level: Int) {
        prefs().edit().putInt(PREF_MULTIPLAYER, level).commit()
        restartGame()
    }

    /** Asistente: deja la red lista como en el PPSSPP (modo, IP, MAC propia) y reinicia el juego. */
    private fun pspWizard() {
        val opts = arrayOf(
            "Servidor publico (todos eligen esto)",
            "Ser anfitrion en mi red Wi-Fi",
            "Ser anfitrion con ZeroTier (escribo mi IP)",
            "Unirme a un anfitrion (escribo su IP)",
            "Apagar la red",
        )
        android.app.AlertDialog.Builder(this)
            .setTitle("Multijugador PSP")
            .setItems(opts) { _, w ->
                when (w) {
                    0 -> applyNet(2)
                    1 -> applyNet(3)
                    2 -> { ipSavedCb = { applyNet(6) }; askServerIp() }
                    3 -> { ipSavedCb = { applyNet(5) }; askServerIp() }
                    else -> applyNet(0)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askServerIp() {
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            hint = "192.168.1.5"
            setText(PpssppMultiplayer.customIp ?: "")
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("IP del anfitrion")
            .setMessage("IP del telefono que hace de servidor (el que usa Multiplayer: Localhost). Vacio para quitarla.")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val text = input.text.toString().trim()
                val octets = Regex("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})").matchEntire(text)
                    ?.groupValues?.drop(1)?.map { it.toInt() }
                if (text.isNotEmpty() && (octets == null || octets.any { it > 255 })) {
                    Toast.makeText(this, "IP no valida", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                PpssppMultiplayer.customIp = text.ifEmpty { null }
                prefs().edit().putString(PREF_MP_IP, text.ifEmpty { null }).apply()
                menu.refresh()
                if (text.isNotEmpty() && ipSavedCb != null) {
                    val cb = ipSavedCb
                    ipSavedCb = null
                    cb?.invoke()
                    return@setPositiveButton
                }
                if (text.isNotEmpty()) {
                    Toast.makeText(this, "Ahora elegi Multiplayer: IP propia y reinicia", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun importSave(uri: Uri) {
        val name = displayName(uri)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openInputStream(uri)!!.use { saves.importFile(name, it, config.system) }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to import save", e)
                    "Error: ${e.message}"
                }
            }
            Toast.makeText(this@GameActivity, result, Toast.LENGTH_LONG).show()
            if (result.startsWith("OK")) restartGame()
        }
    }

    private fun fpsCounterEnabled() = prefs().getBoolean(PREF_FPS, false)

    private fun screenFilter(): ScreenFilter =
        prefs().getString(PREF_FILTER, null)?.let { name -> ScreenFilter.entries.firstOrNull { it.name == name } } ?: (if (config.system == "3ds") ScreenFilter.UPSCALE else ScreenFilter.SHARP)

    private fun wiiController(): WiiController =
        prefs().getString(PREF_WII_CONTROLLER, null)?.let { name -> WiiController.entries.firstOrNull { it.name == name } }
            ?: WiiController.NUNCHUK

    /** A fresh MAC (02 + 10 random digits), saved so this install keeps it. */
    private fun newMac(): String {
        val m = "02" + (1..10).joinToString("") { kotlin.random.Random.nextInt(10).toString() }
        prefs().edit().putString(PREF_MP_MAC, m).apply()
        return m
    }

    private fun multiplayerLevel(): Int {
        return prefs().getInt(PREF_MULTIPLAYER, 0).coerceIn(0, PpssppMultiplayer.levels().size - 1)
    }
    private fun multiplayerLabel(): String {
        return PpssppMultiplayer.levels()[multiplayerLevel()].label
    }
    /** PS2: 0 Rendimiento, 1 Equilibrado, 2 Calidad (ciclos del procesador EE y salto de ciclos; reinicia el juego). */
    private fun ps2Level(): Int = prefs().getInt(PREF_PS2_OPT, 1).coerceIn(0, 2)

    private fun ps2Label(): String = listOf("Rendimiento", "Equilibrado", "Calidad")[ps2Level()]

    private fun ps2Vars(): Array<Variable> = when (ps2Level()) {
        0 -> arrayOf(Variable("armsx2_ee_cycle_rate", "60%"), Variable("armsx2_ee_cycle_skip", "moderate"))
        1 -> arrayOf(Variable("armsx2_ee_cycle_rate", "80%"), Variable("armsx2_ee_cycle_skip", "mild"))
        else -> arrayOf(Variable("armsx2_ee_cycle_rate", "100%"), Variable("armsx2_ee_cycle_skip", "disabled"))
    }

    private fun dolphinLevel(): Int {
        return prefs().getInt(PREF_DOLPHIN_OPT, 1).coerceIn(0, 3)
    }
    private fun dolphinLabel(): String {
        return listOf("Rendimiento", "Equilibrado", "Calidad", "Maximo (GPU fuerte)")[dolphinLevel()]
    }
    private fun resolutionLevel(): Int {
        val count = InternalResolution.levels(config.system).size
        return prefs().getInt(PREF_RESOLUTION, 0).coerceIn(0, maxOf(count - 1, 0))
    }

    private fun resolutionLabel(): String {
        val levels = InternalResolution.levels(config.system)
        if (levels.isEmpty()) return "not available"
        val label = levels[resolutionLevel()].label
        return if (resolutionLevel() > 0) "$label (may slow down)" else label
    }

    /**
     * Cores read resolution options only at startup, and some (Vulkan PCSX2) can't be reloaded in
     * the same process, so restart the app in a fresh process after saving in-game progress.
     */
    private fun restartGame() {
        if (gameRunning) retroView?.let { saves.writeSram(it.serializeSRAM(false)) }
        prefs().edit().putBoolean(PREF_SKIP_LAUNCHER, true).commit()
        startActivity(
            Intent(this, GameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finishAffinity()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun openMenu() {
        if (menu.isOpen || retroView == null) return
        overlay?.releaseAll()
        heldCombo.clear()
        pauseEmulation()
        menu.open()
        pauseSettings = true
        showSettings(0, true)
        // El menu viejo sigue existiendo (para pausar y leer el mando) pero no se ve ni toma el foco.
        menu.alpha = 0f
        (menu as? android.view.ViewGroup)?.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        settingsView?.requestFocus()
    }

    private fun closeMenu() {
        if (!menu.isOpen) return
        menu.close()
        menu.alpha = 1f
        (menu as? android.view.ViewGroup)?.descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        resumeEmulation()
        if (pauseSettings) {
            pauseSettings = false
            settingsRefresh = null
            settingsView?.let { container.removeView(it) }
            settingsView = null
        }
    }

    private fun pauseEmulation() {
        retroView?.apply {
            audioEnabled = false
            onPause()
        }
    }

    private fun resumeEmulation() {
        retroView?.apply {
            onResume()
            audioEnabled = true
        }
    }

    /** Dialogo de partidas: ranuras (guardar, cargar, borrar) y copia de seguridad (exportar, importar). Con full=false solo la copia. */
    private fun showSlots(full: Boolean = true) {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val landscape = resources.displayMetrics.widthPixels >= resources.displayMetrics.heightPixels
        val root = LinearLayout(this).apply {
            orientation = if (landscape && full) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(px(14), px(12), px(14), px(8))
            setBackgroundColor(0xFF1E1F2B.toInt())
        }
        val slotsCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val backupCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var dialog: android.app.AlertDialog? = null
        val fmt = java.text.SimpleDateFormat("d MMM · HH:mm", java.util.Locale.getDefault())
        fun chip(text: String, on: Boolean, action: () -> Unit) = TextView(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 13f
            alpha = if (on) 1f else 0.35f
            setPadding(px(12), px(7), px(12), px(7))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = px(10).toFloat()
                setColor(0x33FFFFFF)
            }
            isEnabled = on
            setOnClickListener { action() }
        }
        fun box(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(8), px(12), px(8))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = px(14).toFloat()
                setColor(0x22FFFFFF)
                setStroke(px(1), 0x33FFFFFF)
            }
        }
        slotsCol.addView(TextView(this).apply {
            text = "Partidas guardadas"
            setTextColor(Color.WHITE)
            textSize = 19f
            setPadding(0, 0, 0, px(8))
        })
        if (full) for (slot in 1..5) {
            val has = saves.hasState(slot)
            val card = box()
            card.addView(TextView(this).apply {
                text = "Ranura $slot  ·  " +
                    (if (has) fmt.format(java.util.Date(saves.stateTime(slot))) + " · " + (saves.stateSize(slot) / 1024) + " KB" else "vacia")
                setTextColor(Color.WHITE)
                textSize = 13f
                setPadding(0, 0, 0, px(6))
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(chip(if (has) "Guardar (reemplaza)" else "Guardar aqui", true) { dialog?.dismiss(); saveState(slot) })
            row.addView(chip("Cargar", has) { dialog?.dismiss(); loadState(slot) },
                LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(8) })
            row.addView(chip("Borrar", has) {
                saves.deleteState(slot)
                dialog?.dismiss()
                showSlots()
            }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(8) })
            card.addView(row)
            slotsCol.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(6) })
        }
        backupCol.addView(TextView(this).apply {
            text = "COPIA DE SEGURIDAD"
            setTextColor(0x99FFFFFF.toInt())
            textSize = 11f
            setPadding(0, if (full && landscape) px(34) else px(6), 0, px(6))
        })
        val backup = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        backup.addView(chip("Exportar a Descargas", true) {
            dialog?.dismiss()
            if (gameRunning) retroView?.let { v -> runCatching { saves.writeSram(v.serializeSRAM(false)) } }
            lifecycleScope.launch {
                val msg = withContext(Dispatchers.IO) { saves.exportAll(this@GameActivity, packageName.removePrefix("com.raineywrapper.")) }
                Toast.makeText(this@GameActivity, msg, Toast.LENGTH_LONG).show()
            }
        })
        backup.addView(chip("Importar archivo", true) {
            dialog?.dismiss()
            if (gameRunning) closeMenu()
            pickSave.launch(arrayOf("*/*"))
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(8) })
        backupCol.addView(backup)
        backupCol.addView(TextView(this).apply {
            text = "Los archivos son game.srm (partida del juego) y game.state, game.state2, game.state3. " +
                "Importa uno con el mismo nombre para cargarlo."
            setTextColor(0x88FFFFFF.toInt())
            textSize = 11f
            setPadding(0, px(8), 0, 0)
        })
        if (landscape && full) {
            root.addView(slotsCol, LinearLayout.LayoutParams(0, -2, 1f))
            root.addView(backupCol, LinearLayout.LayoutParams(0, -2, 0.8f).apply { leftMargin = px(14) })
        } else {
            root.addView(slotsCol, LinearLayout.LayoutParams(-1, -2))
            root.addView(backupCol, LinearLayout.LayoutParams(-1, -2))
        }
        dialog = android.app.AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(root) })
            .setNegativeButton("Cerrar", null)
            .show()
        if (landscape) dialog?.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(), -2)
    }

    /**
     * 3DS (Azahar): el nucleo tiene hilos propios y cierra el juego si se serializa con la emulacion pausada y desde
     * el hilo principal. Aqui se reanuda el juego y se guarda/carga en el hilo de emulacion, entre dos cuadros.
     */
    private fun state3dsBlocked() {
        perfWatch?.log("estado 3DS: bloqueado (el nucleo cierra el juego al serializar)")
        toast("En 3DS el estado rapido no esta disponible (cierra el juego). Usa el guardado normal del propio juego.")
    }

    @Suppress("unused")
    private fun stateOn3ds(view: GLRetroView, slot: Int, save: Boolean) {
        closeMenu()
        toast(if (save) "Guardando estado..." else "Cargando estado...")
        val what = if (save) "guardar" else "cargar"
        lifecycleScope.launch {
            delay(500)
            perfWatch?.log("estado 3DS: empieza a $what (ranura $slot)")
            val t0 = System.currentTimeMillis()
            val msg = withContext(Dispatchers.Default) {
                try {
                    if (save) {
                        val bytes = view.serializeState(true)
                        when {
                            bytes.isEmpty() -> "Este juego no permite guardar estado. Usa el guardado normal del juego."
                            !saves.writeState(slot, bytes) -> "No se pudo escribir el estado"
                            else -> "Estado guardado (" + (bytes.size shr 20) + " MB)"
                        }
                    } else {
                        val data = saves.readState(slot)
                        when {
                            data == null -> "No hay estado guardado en esa ranura"
                            view.unserializeState(data, true) -> "Estado cargado"
                            else -> "No se pudo cargar el estado"
                        }
                    }
                } catch (t: Throwable) {
                    "No se pudo $what el estado (" + (t.message ?: t.javaClass.simpleName) + ")"
                }
            }
            perfWatch?.log("estado 3DS: $msg en " + (System.currentTimeMillis() - t0) + " ms")
            toast(msg)
        }
    }

    // While the menu is open the GL thread is paused, so states are read and
    // written directly rather than queued onto the emulation thread.
    private fun saveState(slot: Int = 1) {
        val view = retroView ?: return
        if (config.system == "3ds") { state3dsBlocked(); return }
        val ok = runCatching { saves.writeState(slot, view.serializeState(false)) }.getOrDefault(false)
        toast(if (ok) "State saved" else "Couldn't save state")
        closeMenu()
    }

    private fun loadState(slot: Int = 1) {
        val view = retroView ?: return
        if (config.system == "3ds") { state3dsBlocked(); return }
        val data = saves.readState(slot)
        val ok = data != null && runCatching { view.unserializeState(data, false) }.getOrDefault(false)
        toast(if (ok) "State loaded" else "Couldn't load state")
        closeMenu()
    }

    /**
     * Many screens switch between 60, 90 and 120 Hz. Games are made for 60 (or 50), and the emulator
     * paces frames by the refresh rate it sees at startup, so ask for the 60 Hz mode while playing:
     * steady pacing, no speed-up when the screen changes mode, and less battery.
     */
    @Suppress("DEPRECATION")
    private fun preferSixtyHz() {
        val limit = prefs().getInt(PREF_FRAME_LIMIT, 0)
        if (limit < 0) {
            window.attributes = window.attributes.apply { preferredDisplayModeId = 0 }
            return
        }
        val target = if (limit == 0) 60f else limit.toFloat()
        val display = windowManager.defaultDisplay
        val current = display.mode
        val mode = display.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .minByOrNull { kotlin.math.abs(it.refreshRate - target) } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = mode.modeId }
    }

    // --- touch controls -----------------------------------------------------

    private fun touchControlsEnabled(): Boolean {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        return if (prefs.contains(PREF_TOUCH)) prefs.getBoolean(PREF_TOUCH, true) else !hasPhysicalGamepad()
    }

    private fun setTouchControls(enabled: Boolean) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_TOUCH, enabled).apply()
        overlay?.releaseAll()
        overlay?.visibility = if (enabled) View.VISIBLE else View.GONE
    }

    private fun hasPhysicalGamepad() = InputDevice.getDeviceIds().any { id ->
        val sources = InputDevice.getDevice(id)?.sources ?: 0
        sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
    }

    // --- input --------------------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (message != null) return super.dispatchKeyEvent(translateForUi(event))
        if (settingsView != null) {
            if (event.action == KeyEvent.ACTION_UP &&
                (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_BUTTON_B)) closeSettings()
            return if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_BUTTON_B) true else super.dispatchKeyEvent(event)
        }
        if (menu.isOpen) return handleMenuKey(event)

        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (event.action == KeyEvent.ACTION_UP) openMenu()
            return true
        }
        if (code == KeyEvent.KEYCODE_BUTTON_START || code == KeyEvent.KEYCODE_BUTTON_SELECT) {
            if (event.action == KeyEvent.ACTION_DOWN) heldCombo += code else heldCombo -= code
            if (heldCombo.size == 2) {
                retroView?.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_START, 0)
                retroView?.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_SELECT, 0)
                openMenu()
                return true
            }
        }
        if (gamepad?.onKeyEvent(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    private fun handleMenuKey(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.action == KeyEvent.ACTION_UP) menu.clickFocused()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_MODE -> {
                if (event.action == KeyEvent.ACTION_UP) closeMenu()
                return true
            }
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT -> return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Lets gamepad A press the focused on-screen button outside the game. */
    private fun translateForUi(event: KeyEvent): KeyEvent =
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_A) KeyEvent(event.action, KeyEvent.KEYCODE_DPAD_CENTER) else event

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        // With the menu open, let Android turn stick movement into d-pad focus moves.
        if (!menu.isOpen && gamepad?.onMotionEvent(event) == true) return true
        return super.dispatchGenericMotionEvent(event)
    }

    // --- screens shown instead of the game ----------------------------------

    /** Shown on first launch while large games are copied out of the APK. */
    private fun showLoading(): TextView {
        val text = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            text = loadingText(0)
        }
        container.addView(
            text,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        return text
    }

    private fun loadingText(percent: Int) = "${config.title}\n\nPreparando el juego por primera vez… $percent%"

    private fun showMessage(text: String, buttonLabel: String, onClick: () -> Unit) {
        clearMessage()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 64, 64, 64)
            addView(TextView(context).apply {
                setTextColor(Color.WHITE)
                textSize = 18f
                gravity = Gravity.CENTER
                this.text = text
            })
            addView(Button(context).apply {
                this.text = buttonLabel
                isAllCaps = false
                setOnClickListener { onClick() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = 48
            })
        }
        container.addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        message = box
        box.getChildAt(1).requestFocus()
    }

    private fun clearMessage() {
        message?.let { container.removeView(it) }
        message = null
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}