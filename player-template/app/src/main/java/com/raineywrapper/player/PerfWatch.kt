package com.raineywrapper.player

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Rastrea el rendimiento del juego una vez por segundo y lo anota en un registro (perf-log.txt, dentro de la app).
 * Detecta caidas sostenidas de FPS y dice la causa probable (calor, poca RAM o el propio juego).
 * No toca el juego: solo mira y avisa; quien lo usa decide que hacer.
 */
class PerfWatch(ctx: Context, private val system: String) {
    class Verdict(val fps: Float, val ref: Float, val cause: String)

    private val file = File(ctx.filesDir, "perf-log.txt")
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    private var seconds = 0
    private var sumFps = 0.0
    private var minFps = Float.MAX_VALUE
    private var lowSeconds = 0
    private var lowStreak = 0
    private var longestLow = 0
    private var maxThermal = 0
    private var winSum = 0f
    private var winMin = Float.MAX_VALUE
    private var winN = 0
    private val warm = ArrayList<Float>()
    private var ref = 60f
    private var refSet = false
    private var lastVerdictAt = -999
    private var verdicts = 0
    private var tag = "inicio"
    private val tagSum = LinkedHashMap<String, Double>()

    // CPU del hilo del juego (GLThread) y de todo el proceso, leida de /proc cada segundo.
    private var glTids: List<Int> = emptyList()
    private val lastTicks = HashMap<Int, Long>()
    private var lastProc = -1L
    private var lastAt = 0L
    private var cpuPct = -1
    private var procPct = 0
    private var cpuSum = 0L
    private var cpuN = 0
    private var slowCpuSum = 0L
    private var slowCpuN = 0
    private val tickHz: Double = try { android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK).toDouble() } catch (_: Throwable) { 100.0 }

    private fun ticksOf(path: String): Long {
        val st = File(path).readText()
        val f = st.substringAfterLast(Char(41)).trim().split(' ')
        return f[11].toLong() + f[12].toLong()
    }

    private fun findGlTids(): List<Int> =
        File("/proc/self/task").listFiles()
            ?.filter { t -> try { File(t, "comm").readText().trim().startsWith("GLThread") } catch (_: Throwable) { false } }
            ?.mapNotNull { it.name.toIntOrNull() } ?: emptyList()

    private fun readCpu() {
        try {
            val now = android.os.SystemClock.elapsedRealtime()
            if (glTids.isEmpty()) glTids = findGlTids()
            val proc = ticksOf("/proc/self/stat")
            var best = -1
            if (lastAt > 0L && now > lastAt && glTids.isNotEmpty()) {
                val ms = (now - lastAt).toDouble()
                for (t in glTids) {
                    val ticks = ticksOf("/proc/self/task/$t/stat")
                    val prev = lastTicks[t]
                    lastTicks[t] = ticks
                    if (prev != null) {
                        val pct = ((ticks - prev) * 100000.0 / (tickHz * ms)).toInt().coerceIn(0, 100)
                        if (pct > best) best = pct
                    }
                }
                procPct = if (lastProc >= 0) ((proc - lastProc) * 100000.0 / (tickHz * ms)).toInt().coerceAtLeast(0) else 0
            } else {
                for (t in glTids) lastTicks[t] = ticksOf("/proc/self/task/$t/stat")
            }
            lastProc = proc
            lastAt = now
            cpuPct = best
            if (best >= 0) { cpuSum += best; cpuN++ }
        } catch (_: Throwable) {
            // El hilo del juego se vuelve a crear al reanudar: buscar los hilos de nuevo en el proximo segundo.
            glTids = emptyList()
            lastTicks.clear()
            lastAt = 0L
            lastProc = -1L
            cpuPct = -1
        }
    }

    private fun cpuText(): String =
        if (cpuPct < 0) "" else String.format(Locale.US, " | CPU hilo juego %d%% proceso %d%%", cpuPct, procPct)
    private val tagN = LinkedHashMap<String, Int>()

    /** Marca un cambio de escena/camara: desde aqui los FPS se promedian aparte. */
    fun mark(newTag: String) {
        if (newTag == tag) return
        tag = newTag
        log("== escena: " + newTag)
    }

    /** Una linea suelta en el registro (con hora). */
    @Synchronized
    fun log(text: String) {
        try {
            if (file.length() > MAX_BYTES) {
                val keep = file.readText().takeLast(MAX_BYTES / 2)
                file.writeText(keep.substringAfter('\n', keep))
            }
            file.appendText(clock.format(Date()) + "  " + text + "\n")
        } catch (_: Throwable) {
        }
    }

    fun header(extra: String) {
        val soc = if (android.os.Build.VERSION.SDK_INT >= 31) android.os.Build.SOC_MODEL else "-"
        log("==== sesion: " + system + " | " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " | chip " + soc +
            " | Android " + android.os.Build.VERSION.RELEASE + " | " + extra)
    }

    /** Llamar cada segundo con el juego corriendo (y sin el menu abierto). Devuelve un aviso si va lento un buen rato. */
    fun sample(fps: Float, availMb: Long, thermal: Int, tempC: Double): Verdict? {
        if (fps < 1f) return null // cargando o en pausa
        seconds++
        readCpu()
        sumFps += fps
        if (fps < minFps) minFps = fps
        if (thermal > maxThermal) maxThermal = thermal

        winSum += fps
        winN++
        if (fps < winMin) winMin = fps
        if (winN >= 10) {
            log(String.format(Locale.US, "FPS %.0f (min %.0f) | termico %d | bateria %.1f C | RAM libre %d MB%s", winSum / winN, winMin, thermal, tempC, availMb, cpuText()))
            winSum = 0f; winN = 0; winMin = Float.MAX_VALUE
        }

        // Los primeros 30 s se ignoran (compilacion de shaders, carga); con ellos se decide si el juego va a 30 o a 60.
        if (seconds <= WARMUP) {
            if (seconds > WARMUP - 15) warm.add(fps)
            return null
        }
        if (!refSet) {
            refSet = true
            val med = warm.sorted().getOrNull(warm.size / 2) ?: 60f
            ref = if (med in 24f..35f) 30f else 60f
            log("referencia de velocidad: " + ref.toInt() + " FPS")
        }
        tagSum[tag] = (tagSum[tag] ?: 0.0) + fps
        tagN[tag] = (tagN[tag] ?: 0) + 1
        if (fps < 15f) log(String.format(Locale.US, "  TIRON: %.0f FPS | escena %s", fps, tag))
        if (fps < ref * 0.8f) {
            if (lowSeconds < 1500 && fps < ref * 0.7f) {
                log(String.format(Locale.US, "  lento: %.0f FPS | %s | termico %d | bateria %.1f C | RAM libre %d MB%s", fps, tag, thermal, tempC, availMb, cpuText()))
            }
            lowSeconds++
            lowStreak++
            if (cpuPct >= 0) { slowCpuSum += cpuPct; slowCpuN++ }
            if (lowStreak > longestLow) longestLow = lowStreak
        } else {
            lowStreak = 0
        }
        if (lowStreak >= SUSTAINED && seconds - lastVerdictAt >= COOLDOWN && verdicts < 3) {
            lastVerdictAt = seconds
            verdicts++
            lowStreak = 0
            val cause = when {
                thermal >= 3 -> "el equipo esta muy caliente y se frena"
                thermal == 2 || tempC >= 42.0 -> "el equipo esta caliente"
                availMb in 1..249 -> "queda poca RAM libre"
                else -> "el juego pide mas de lo que da el equipo"
            }
            log(String.format(Locale.US, "BAJON sostenido: %.0f FPS (referencia %.0f) | causa probable: %s", fps, ref, cause))
            return Verdict(fps, ref, cause)
        }
        return null
    }

    /** Resumen de lo que va de la sesion (al pausar o salir). */
    fun summary() {
        if (seconds < 5) return
        log(String.format(
            Locale.US, "RESUMEN: %d s jugados | FPS promedio %.1f | minimo %.0f | %d %% del tiempo por debajo del 80 %% | bajon mas largo %d s | termico maximo %d",
            seconds, sumFps / seconds, minFps, lowSeconds * 100 / seconds, longestLow, maxThermal,
        ))
        if (cpuN > 0) {
            val avg = cpuSum / cpuN
            val slow = if (slowCpuN > 0) slowCpuSum / slowCpuN else -1L
            val verdict = when {
                slow >= 90 -> "el hilo del juego esta al tope: el cuello es la CPU de un solo nucleo"
                slow in 0..70 -> "el hilo del juego tiene margen: el cuello esta en la GPU o el driver"
                else -> "no esta claro: mezcla de CPU y GPU"
            }
            log("  CPU del hilo del juego: " + avg + "% en promedio" + (if (slow >= 0) ", " + slow + "% cuando va lento" else "") + " -> " + verdict)
        }
        for ((k, n) in tagN) {
            if (n >= 3) log(String.format(Locale.US, "  escena %s: %.1f FPS promedio en %d s", k, (tagSum[k] ?: 0.0) / n, n))
        }
    }

    fun text(lines: Int): String = try {
        if (!file.exists()) "Todavia no hay registro. Juga un rato y vuelve a mirar." else file.readLines().takeLast(lines).joinToString("\n")
    } catch (_: Throwable) {
        "No se pudo leer el registro."
    }

    fun clear() {
        try { file.delete() } catch (_: Throwable) { }
    }

    companion object {
        private const val MAX_BYTES = 300_000
        private const val WARMUP = 30
        private const val SUSTAINED = 15
        private const val COOLDOWN = 180
    }
}
