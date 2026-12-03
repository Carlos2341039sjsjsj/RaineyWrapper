package com.raineywrapper.player

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Pantalla de inicio y de ajustes (estilo launcher) de los juegos web: RPG Maker, HTML5 y Flash. */
object WebLauncher {
    class Row(val title: String, val sub: String, val action: () -> Unit)

    private fun px(a: Activity, v: Int) = (v * a.resources.displayMetrics.density).toInt()

    private fun tv(a: Activity, text: String, size: Float, color: Int = Color.WHITE) = TextView(a).apply {
        this.text = text
        setTextColor(color)
        textSize = size
    }

    private fun glass(a: Activity, dark: Boolean) = GradientDrawable().apply {
        cornerRadius = px(a, 18).toFloat()
        setColor(if (dark) 0x66000000 else 0x17FFFFFF)
        setStroke(px(a, 1), 0x29FFFFFF)
    }

    private fun background(a: Activity, cover: Bitmap?): FrameLayout {
        val root = FrameLayout(a)
        root.setBackgroundColor(0xFF0B0C12.toInt())
        if (cover != null) {
            root.addView(ImageView(a).apply {
                setImageBitmap(cover)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(-1, -1))
        } else {
            runCatching {
                val icon = a.packageManager.getApplicationIcon(a.packageName)
                val big = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                icon.setBounds(0, 0, 64, 64)
                icon.draw(android.graphics.Canvas(big))
                val tiny = Bitmap.createScaledBitmap(big, 12, 12, true)
                root.addView(ImageView(a).apply {
                    setImageBitmap(tiny)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }, FrameLayout.LayoutParams(-1, -1))
            }
        }
        root.addView(View(a).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                if (cover != null) intArrayOf(0xE8000000.toInt(), 0x8C000000.toInt(), 0x4D000000)
                else intArrayOf(0xCC000000.toInt(), 0x66000000, 0x99000000.toInt()),
            )
        }, FrameLayout.LayoutParams(-1, -1))
        return root
    }

    fun launcher(
        a: Activity, title: String, subtitle: String, cover: Bitmap?,
        status: String, path: String?, rows: List<Row>, onPlay: () -> Unit,
    ): View {
        val root = background(a, cover)
        val dark = cover != null
        fun section(text: String) = tv(a, text, 11f, 0x99FFFFFF.toInt()).apply { setPadding(px(a, 4), px(a, 10), 0, px(a, 6)) }
        fun row(r: Row) = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(a, 18), px(a, 12), px(a, 18), px(a, 12))
            isClickable = true
            isFocusable = true
            setOnClickListener { r.action() }
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(a, r.title, 15f))
            col.addView(tv(a, r.sub, 11.5f, 0x99FFFFFF.toInt()))
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv(a, "›", 20f, 0x88FFFFFF.toInt()))
        }

        val left = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        left.addView(tv(a, title, 30f).apply { setTypeface(typeface, Typeface.BOLD) })
        left.addView(tv(a, subtitle, 14f, 0xA6FFFFFF.toInt()).apply { setPadding(0, px(a, 6), 0, px(a, 22)) })
        val play = TextView(a).apply {
            text = "Jugar"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            isFocusable = true
            isClickable = true
            background = StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_focused),
                    GradientDrawable().apply { cornerRadius = px(a, 40).toFloat(); setColor(0xFF4A9BFF.toInt()); setStroke(px(a, 3), Color.WHITE) },
                )
                addState(intArrayOf(), GradientDrawable().apply { cornerRadius = px(a, 40).toFloat(); setColor(0xFF1A82FF.toInt()) })
            }
            setOnClickListener { onPlay() }
        }
        left.addView(play, LinearLayout.LayoutParams(px(a, 200), px(a, 48)))
        left.addView(
            tv(
                a,
                "Proyecto no oficial, sin vinculo con ninguna empresa. " +
                    "Ningun archivo del juego acompana esta aplicacion; usa tu propia copia.",
                10.5f, 0x80FFFFFF.toInt(),
            ).apply { setPadding(0, px(a, 22), 0, 0) },
            LinearLayout.LayoutParams(px(a, 300), -2),
        )

        val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        right.addView(section("DATOS DEL JUEGO"))
        val data = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(a, 18), px(a, 14), px(a, 18), px(a, 14))
            background = glass(a, dark)
        }
        data.addView(tv(a, status, 14.5f))
        if (path != null) {
            data.addView(tv(a, path, 10.5f, 0x99FFFFFF.toInt()).apply {
                typeface = Typeface.MONOSPACE
                setPadding(0, px(a, 4), 0, px(a, 8))
            })
            data.addView(tv(a, "Copiar ruta", 13f, 0xFF7EA0FF.toInt()).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val cm = a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("ruta", path))
                    android.widget.Toast.makeText(a, "Ruta copiada", android.widget.Toast.LENGTH_SHORT).show()
                }
            })
        }
        right.addView(data, LinearLayout.LayoutParams(-1, -2))
        right.addView(section("APLICACION"))
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = glass(a, dark) }
        rows.forEach { list.addView(row(it)) }
        right.addView(list, LinearLayout.LayoutParams(-1, -2))

        val landscape = a.resources.displayMetrics.widthPixels >= a.resources.displayMetrics.heightPixels
        val content = LinearLayout(a).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(px(a, 34), px(a, 18), px(a, 26), px(a, 18))
        }
        if (landscape) {
            content.addView(left, LinearLayout.LayoutParams(0, -1, 0.9f))
            content.addView(ScrollView(a).apply { addView(right) }, LinearLayout.LayoutParams(0, -1, 1.1f))
        } else {
            content.addView(left, LinearLayout.LayoutParams(-1, -2))
            content.addView(ScrollView(a).apply { addView(right) }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        play.requestFocus()
        return root
    }

    private val SKIP = listOf(
        "continuar", "salir", "recargar", "mover el juego", "controles en pantalla", "tipo de controles",
        "editar botones", "teclado del celular", "registro de bajones",
    )

    /** Opciones de la pestana "Pausa" (solo cuando se abre con el boton de pausa dentro del juego). */
    private val PAUSE_KEYS = listOf("continuar", "editar botones", "recargar", "mover el juego", "salir")

    private fun isPauseItem(label: String) = PAUSE_KEYS.any { label.lowercase().startsWith(it) }

    private fun tabOf(label: String): Int {
        val l = label.lowercase()
        return when {
            listOf("controles en", "tipo de controles", "teclado del celular").any { l.startsWith(it) } -> 1
            listOf("pantalla:", "calidad", "resolucion", "medidor", "modo grabacion", "modo ligero", "sonido de flash").any { l.startsWith(it) } -> 0
            listOf("cruz", "teclas").any { l.startsWith(it) } -> 1
            else -> 2
        }
    }

    /** Ajustes en pantalla completa: menu lateral, tarjetas con interruptores y boton Hecho. */
    fun settings(a: Activity, entries: () -> List<Pair<String, () -> Unit>>, paused: Boolean = false, onDone: () -> Unit): View {
        val tabs = if (paused) listOf("Pausa", "Pantalla", "Controles", "Juego") else listOf("Pantalla", "Controles", "Juego")
        var tab = 0
        val root = FrameLayout(a)
        root.setBackgroundColor(0xF2090A10.toInt())
        root.isClickable = true
        val sidebar = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val pane = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val paneScroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(pane) }

        fun toggle(on: Boolean): View {
            val box = FrameLayout(a)
            box.background = GradientDrawable().apply {
                cornerRadius = px(a, 14).toFloat()
                setColor(if (on) 0xFF1A82FF.toInt() else 0x44FFFFFF)
            }
            val knob = View(a).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            }
            box.addView(knob, FrameLayout.LayoutParams(px(a, 20), px(a, 20), Gravity.CENTER_VERTICAL or (if (on) Gravity.END else Gravity.START)).apply {
                setMargins(px(a, 4), 0, px(a, 4), 0)
            })
            return box
        }

        fun rebuild() {
            sidebar.removeAllViews()
            sidebar.addView(tv(a, "Ajustes", 22f).apply {
                setTypeface(typeface, Typeface.BOLD)
                setPadding(px(a, 6), 0, 0, px(a, 14))
            })
            tabs.forEachIndexed { i, name ->
                sidebar.addView(tv(a, name, 15f, if (i == tab) Color.WHITE else 0x99FFFFFF.toInt()).apply {
                    setPadding(px(a, 16), px(a, 11), px(a, 12), px(a, 11))
                    isClickable = true
                    isFocusable = true
                    background = GradientDrawable().apply {
                        cornerRadius = px(a, 12).toFloat()
                        setColor(if (i == tab) 0x2EFFFFFF else Color.TRANSPARENT)
                    }
                    setOnClickListener { tab = i; rebuild() }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(a, 4) })
            }
            sidebar.addView(TextView(a).apply {
                text = "Hecho"
                setTextColor(Color.WHITE)
                textSize = 15f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply { cornerRadius = px(a, 40).toFloat(); setColor(0xFF1A82FF.toInt()) }
                setOnClickListener { onDone() }
            }, LinearLayout.LayoutParams(-1, px(a, 42)).apply { topMargin = px(a, 14) })

            pane.removeAllViews()
            val cat = if (paused) tab - 1 else tab
            val items = entries().filter { e ->
                if (paused) (if (cat == -1) isPauseItem(e.first) else !isPauseItem(e.first) && tabOf(e.first) == cat)
                else SKIP.none { e.first.lowercase().startsWith(it) } && tabOf(e.first) == cat
            }
            if (items.isEmpty()) {
                pane.addView(tv(a, "No hay opciones en esta seccion para este juego.", 13f, 0x99FFFFFF.toInt()).apply { setPadding(px(a, 6), px(a, 6), 0, 0) })
                return
            }
            val card = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = glass(a, false) }
            items.forEachIndexed { idx, item ->
                val label = item.first
                val cut = label.indexOf(": ")
                val name = if (cut > 0) label.substring(0, cut) else label
                val value = if (cut > 0) label.substring(cut + 2) else ""
                val low = value.lowercase()
                val isSwitch = low == "si" || low == "no" || low == "on" || low == "off"
                val line = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(a, 18), px(a, 14), px(a, 18), px(a, 14))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        item.second()
                        if (paused && isPauseItem(label)) {
                            onDone()
                            return@setOnClickListener
                        }
                        root.bringToFront()
                        postDelayed({ rebuild(); root.bringToFront() }, 250)
                    }
                }
                line.addView(tv(a, name, 15f), LinearLayout.LayoutParams(0, -2, 1f))
                when {
                    isSwitch -> line.addView(toggle(low == "si" || low == "on"), LinearLayout.LayoutParams(px(a, 46), px(a, 28)))
                    value.isNotEmpty() -> line.addView(tv(a, value, 13f, 0x99FFFFFF.toInt()).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(-2, -2))
                }
                card.addView(line, LinearLayout.LayoutParams(-1, -2))
                if (idx < items.size - 1) card.addView(View(a).apply { setBackgroundColor(0x1FFFFFFF) }, LinearLayout.LayoutParams(-1, 1))
            }
            pane.addView(card, LinearLayout.LayoutParams(-1, -2))
            pane.addView(tv(a, "Algunos cambios recargan el juego.", 11f, 0x80FFFFFF.toInt()).apply { setPadding(px(a, 6), px(a, 10), px(a, 6), 0) })
        }
        rebuild()

        val landscape = a.resources.displayMetrics.widthPixels >= a.resources.displayMetrics.heightPixels
        val content = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(px(a, 26), px(a, 20), px(a, 26), px(a, 20))
        }
        content.addView(sidebar, LinearLayout.LayoutParams(if (landscape) px(a, 190) else px(a, 130), -1))
        content.addView(paneScroll, LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = px(a, 18) })
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        return root
    }
}
