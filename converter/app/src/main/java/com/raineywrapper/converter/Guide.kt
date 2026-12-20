package com.raineywrapper.converter

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts

private val GOLD = Color.rgb(217, 184, 74)
private val CYAN = Color.rgb(95, 211, 255)

private fun guideBackground() = GradientDrawable(
    GradientDrawable.Orientation.TL_BR,
    intArrayOf(Color.rgb(23, 52, 90), Color.rgb(12, 19, 34), Color.rgb(7, 11, 20)),
)

private fun Context.box(fill: Int, stroke: Int, strokeDp: Int, radiusDp: Int) = GradientDrawable().apply {
    setColor(fill)
    setStroke(dp(strokeDp), stroke)
    cornerRadius = dp(radiusDp).toFloat()
}

/** Guia de inicio de 4 pasos con la mascota. Se abre sola la primera vez y despues desde el boton "Guia". */
class OnboardingActivity : GamepadActivity() {
    private class Step(val mood: Mood, val title: String, val lines: List<String>)

    private var step = 0
    private lateinit var holder: FrameLayout

    private val steps by lazy {
        val n = MascotPrefs.name(this)
        listOf(
            Step(Mood.HAPPY, "¡Hola! Soy $n. ¿Qué celular tenés?", emptyList()),
            Step(Mood.THINK, "Rendimiento", listOf(
                "Modo ligero: desde el menú del juego baja los efectos pesados para ir más fluido en celulares de entrada.",
                "Ligero extra ajusta según tu GPU. Resolución interna y Límite de fotogramas se cambian por juego, según el sistema.",
                "Activá el Contador de FPS para ver cómo rinde.",
            )),
            Step(Mood.MUSIC, "Controles y partidas", listOf(
                "Editar controles: mové y agrandá los botones táctiles a tu gusto.",
                "Los mandos USB y Bluetooth funcionan; en Mandos elegís cómo se reparten los jugadores.",
                "Guardado rápido y Partidas guardadas están en el mismo menú.",
            )),
            Step(Mood.GAME, "Tus juegos", listOf(
                "Tocá + Nuevo juego, elegí la ROM y se instala como una app propia.",
                "Mis juegos guarda una copia para que puedas reinstalarlos cuando quieras.",
                "Podés cambiar la mascota o repetir esta guía con los botones de arriba.",
            )),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MascotPrefs.setGuideSeen(this)
        holder = FrameLayout(this).apply { background = guideBackground() }
        setContentView(holder)
        onBackPressedDispatcher.addCallback(this) {
            if (step > 0) { step--; show() } else finish()
        }
        show()
    }

    private fun deviceInfo(): Pair<String, Boolean> {
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else ""
        val all = "${Build.HARDWARE} ${Build.BOARD} $soc".lowercase()
        val snap = all.contains("qcom") || all.contains("qualcomm") || all.contains("snapdragon")
        val name = "${Build.MANUFACTURER} ${Build.MODEL}".trim() + " (" + Build.HARDWARE + ")"
        return name to snap
    }

    private fun show() {
        val s = steps[step]
        val last = step == steps.size - 1
        holder.removeAllViews()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = box(Color.rgb(18, 26, 46), GOLD, 2, 22)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(label("GUÍA ${MascotPrefs.name(this).uppercase()} · ${step + 1}/${steps.size}", 12f, GOLD).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(label("Saltar", 14f, CYAN).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isFocusable = true
            isClickable = true
            setOnClickListener { finish() }
            setOnFocusChangeListener { v, f -> v.setBackgroundColor(if (f) Color.argb(60, 95, 211, 255) else Color.TRANSPARENT) }
        })
        card.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        card.addView(MascotView(this, dp(150)).apply { mood = s.mood }, LinearLayout.LayoutParams(dp(150), dp(150)).apply { topMargin = dp(8); bottomMargin = dp(8) })

        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box(Color.rgb(24, 35, 62), Color.rgb(52, 80, 122), 1, 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        bubble.addView(label(s.title, 18f).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
        if (step == 0) {
            val (name, snap) = deviceInfo()
            bubble.addView(label("Detectado: $name", 13f, CYAN).apply { setPadding(0, dp(6), 0, dp(8)) })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(chip("Snapdragon", "GPU Adreno", snap), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
            row.addView(chip("Mali / Exynos / MediaTek", "GPU Mali y otras", !snap), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            bubble.addView(row)
            bubble.addView(label("No tenés que configurar nada: cada juego mide tu GPU la primera vez que se abre y se ajusta solo. Si tu celular es de entrada, activá el Modo ligero desde el menú del juego.", 13f, Palette.SUBTLE).apply { setPadding(0, dp(10), 0, 0) })
        } else {
            for (line in s.lines) bubble.addView(label("•  $line", 14f, Color.rgb(198, 212, 232)).apply { setPadding(0, dp(8), 0, 0) })
        }
        card.addView(bubble, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for (i in steps.indices) {
            dots.addView(View(this).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (i == step) GOLD else Color.rgb(59, 70, 96)) }
            }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        card.addView(dots, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14); bottomMargin = dp(12) })

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (step > 0) {
            buttons.addView(button("Volver") { step--; show() }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(10) })
        }
        val next = button(if (last) "¡A jugar!" else "Siguiente", primary = true) {
            if (last) finish() else { step++; show() }
        }
        defaultAction = next
        buttons.addView(next, LinearLayout.LayoutParams(0, dp(52), 1f))
        card.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(14), dp(14), dp(14), dp(14))
            })
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(wrap) }
        holder.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun chip(title: String, sub: String, selected: Boolean): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = box(if (selected) Color.rgb(21, 53, 90) else Color.TRANSPARENT, if (selected) CYAN else Color.rgb(52, 80, 122), 1, 12)
        setPadding(dp(6), dp(10), dp(6), dp(10))
        addView(label(title, 13f).apply { gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD) })
        addView(label(sub, 11f, Palette.SUBTLE).apply { gravity = Gravity.CENTER })
    }
}

/** Elegir la mascota: Rainey (gota) o una foto propia recortada en circulo, y su nombre. */
class MascotActivity : GamepadActivity() {
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val path = result.data?.getStringExtra(BrowserActivity.RESULT_PATH)?.takeIf { it.isNotEmpty() } ?: return@registerForActivityResult
        val bmp = MascotPrefs.loadForCrop(path)
        if (bmp == null) toast("No pude abrir esa imagen") else showCrop(bmp)
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        showMain()
    }

    private fun showMain() {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        col.addView(label("Mi mascota", 26f).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
        col.addView(MascotView(this, dp(170)), LinearLayout.LayoutParams(dp(170), dp(170)).apply { topMargin = dp(10); bottomMargin = dp(6) })
        val usingPhoto = MascotPrefs.useCustom(this)
        col.addView(label(if (usingPhoto) "Usando tu foto" else "Usando a Rainey, la gota", 14f, Palette.SUBTLE).apply { setPadding(0, 0, 0, dp(14)) })

        val wide = { b: View -> col.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(8) }) }
        if (usingPhoto) wide(button("Volver a Rainey (la gota)") { MascotPrefs.setCustom(this, false); showMain() })
        if (!usingPhoto && MascotPrefs.hasPhoto(this)) wide(button("Usar mi foto guardada") { MascotPrefs.setCustom(this, true); showMain() })
        wide(button("Elegir una foto de mi celular", primary = true) {
            pickPhoto.launch(Intent(this, BrowserActivity::class.java).putExtra(BrowserActivity.EXTRA_PICK_IMAGE, true))
        })

        col.addView(label("Nombre", 13f, Palette.SUBTLE).apply { setPadding(0, dp(18), 0, dp(4)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val nameBox = EditText(this).apply {
            setText(MascotPrefs.name(this@MascotActivity))
            hint = "Rainey"
            setTextColor(Color.WHITE)
            setHintTextColor(Palette.SUBTLE)
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(24))
        }
        col.addView(nameBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wide(button("Guardar nombre") { MascotPrefs.setName(this, nameBox.text.toString()); toast("Listo"); showMain() })
        wide(button("Ver la guía de inicio") { startActivity(Intent(this, OnboardingActivity::class.java)) })
        wide(button("Volver", red = true) { finish() })

        setContentView(ScrollView(this).apply { background = guideBackground(); addView(col) })
    }

    private fun showCrop(bmp: android.graphics.Bitmap) {
        val crop = CropView(this, bmp)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = guideBackground()
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        col.addView(label("Encuadrá tu foto", 22f).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) })
        col.addView(label("Arrastrá para mover y pellizcá (o usá + y -) para acercar. Lo que queda dentro del círculo es la mascota.", 13f, Palette.SUBTLE).apply { setPadding(0, dp(2), 0, dp(8)) })
        col.addView(crop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val zoom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        zoom.addView(button("−") { crop.zoomBy(1f / 1.2f) }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(10) })
        zoom.addView(button("+") { crop.zoomBy(1.2f) }, LinearLayout.LayoutParams(0, dp(48), 1f))
        col.addView(zoom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Cancelar", red = true) { showMain() }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(10) })
        val use = button("Usar esta foto", primary = true) {
            if (MascotPrefs.savePhoto(this, crop.result())) showMain() else toast("No pude guardar la foto")
        }
        defaultAction = use
        row.addView(use, LinearLayout.LayoutParams(0, dp(52), 1f))
        col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        setContentView(col)
    }
}
