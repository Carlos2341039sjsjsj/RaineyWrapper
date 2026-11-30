package com.raineywrapper.player

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File

/** App-private storage for in-game saves (SRAM / memory cards) and save states. */
class SaveStore(context: Context) {

    val savesDir = File(context.filesDir, "saves").apply { mkdirs() }
    val systemDir = File(context.filesDir, "system").apply { mkdirs() }
    private val sramFile = File(savesDir, "game.srm")
    private val stateFile = File(savesDir, "game.state")

    init {
        // Builds before linked mode named the save after the ROM asset ("rom.srm").
        val legacy = File(savesDir, "rom.srm")
        if (!sramFile.exists() && legacy.exists()) legacy.renameTo(sramFile)
    }

    fun readSram(): ByteArray? = sramFile.readIfPresent()

    fun writeSram(bytes: ByteArray) = write(sramFile, bytes)

    fun hasState() = stateFile.exists() && stateFile.length() > 0

    fun readState(): ByteArray? = stateFile.readIfPresent()

    fun writeState(bytes: ByteArray) = write(stateFile, bytes)

    /** Ranuras de savestate: 1 es el archivo de siempre (game.state); 2 y 3 son game.state2 y game.state3. */
    private fun slotFile(slot: Int) = if (slot <= 1) stateFile else File(savesDir, "game.state$slot")

    fun hasState(slot: Int) = slotFile(slot).let { it.exists() && it.length() > 0 }

    fun readState(slot: Int): ByteArray? = slotFile(slot).readIfPresent()

    fun writeState(slot: Int, bytes: ByteArray) = write(slotFile(slot), bytes)

    fun stateTime(slot: Int): Long = if (hasState(slot)) slotFile(slot).lastModified() else 0L

    fun stateSize(slot: Int): Long = if (hasState(slot)) slotFile(slot).length() else 0L

    fun deleteState(slot: Int) = slotFile(slot).delete()

    /** Copia las partidas (game.srm y las ranuras) a Descargas/RaineyWrapper/<carpeta>. Devuelve un mensaje. */
    fun exportAll(context: Context, folder: String): String {
        val files = savesDir.listFiles { f ->
            f.isFile && f.length() > 0 && (f.name == "game.srm" || f.name.startsWith("game.state")) && !f.name.endsWith(".tmp")
        }.orEmpty()
        if (files.isEmpty()) return "No hay partidas para exportar"
        var count = 0
        for (f in files) {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/RaineyWrapper/$folder")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: continue
                    context.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "RaineyWrapper/$folder")
                    dir.mkdirs()
                    f.copyTo(File(dir, f.name), overwrite = true)
                }
                count++
            } catch (e: Exception) {
                Log.e("RaineyWrapper", "Failed to export ${f.name}", e)
            }
        }
        return if (count > 0) "OK: $count archivo(s) en Descargas/RaineyWrapper/$folder" else "No se pudo exportar"
    }

    private fun File.readIfPresent() = takeIf { it.exists() && it.length() > 0 }?.readBytes()

    @Synchronized
    private fun write(file: File, bytes: ByteArray): Boolean {
        // Some cores report empty data before the game has initialised it; never
        // overwrite a real save with nothing.
        if (bytes.isEmpty()) return false
        return try {
            val tmp = File(savesDir, file.name + ".tmp")
            tmp.writeBytes(bytes)
            tmp.renameTo(file)
        } catch (e: Exception) {
            Log.e("RaineyWrapper", "Failed to write ${file.name}", e)
            false
        }
    }

    /**
     * Imports are staged as import.* and applied at startup, because the game autosaves
     * its SRAM when the app pauses and would overwrite a file copied while it runs.
     */
    fun applyPendingImports() {
        val pendingSram = File(savesDir, "import.srm")
        if (pendingSram.exists()) {
            sramFile.delete()
            pendingSram.renameTo(sramFile)
        }
        val pendingState = File(savesDir, "import.state")
        if (pendingState.exists()) {
            stateFile.delete()
            pendingState.renameTo(stateFile)
        }
        for (n in 2..3) {
            val pending = File(savesDir, "import.state$n")
            if (pending.exists()) {
                slotFile(n).delete()
                pending.renameTo(slotFile(n))
            }
        }
    }

    /** Returns a message; it starts with "OK" when something was imported. */
    fun importFile(name: String, input: java.io.InputStream, system: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (system == "psp") {
            if (ext != "zip") return "En PSP hay que importar un .zip con la carpeta de guardado (SAVEDATA)"
            val count = unzipPsp(input)
            return if (count > 0) "OK: $count archivos importados" else "El zip esta vacio"
        }
        val target = when (ext) {
            "srm", "sav" -> File(savesDir, "import.srm")
            "state" -> File(savesDir, "import.state")
            "state2", "state3" -> File(savesDir, "import.$ext")
            else -> return "Archivo no soportado (usa .srm, .sav o .state)"
        }
        val tmp = File(savesDir, target.name + ".tmp")
        tmp.outputStream().use { input.copyTo(it) }
        if (tmp.length() == 0L) {
            tmp.delete()
            return "El archivo esta vacio"
        }
        target.delete()
        tmp.renameTo(target)
        return "OK: partida importada"
    }

    /** Extracts into <system>/PPSSPP/PSP/. Loose save folders go under SAVEDATA/. */
    private fun unzipPsp(input: java.io.InputStream): Int {
        val base = File(savesDir, "PSP").apply { mkdirs() }
        val baseCanon = base.canonicalPath
        var count = 0
        java.util.zip.ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    var path = entry.name.replace('\\', '/').removePrefix("/")
                    if (path.startsWith("PSP/")) path = path.removePrefix("PSP/")
                    val top = path.substringBefore('/')
                    if (top != "SAVEDATA" && top != "TEXTURES" && top != "GAME" && top != "Cheats") path = "SAVEDATA/$path"
                    val out = File(base, path)
                    // Zip-slip guard: never write outside the PSP folder.
                    if (out.canonicalPath.startsWith(baseCanon + File.separator)) {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                        count++
                    }
                }
                entry = zip.nextEntry
            }
        }
        return count
    }

    /**
     * Extracts a mod zip (texture pack, cheats) into the folder the core reads for [system].
     * [gameKey] is the game's own ID (see GameId); when the zip's folders don't match it, the pack is
     * placed under the game's ID instead.
     */
    fun importMod(name: String, input: java.io.InputStream, system: String, gameKey: String?): String {
        if (!name.lowercase().endsWith(".zip")) return "El mod tiene que ser un .zip"
        val base = when (system) {
            "psp" -> File(savesDir, "PSP")
            "n64" -> File(systemDir, "Mupen64plus")
            "gamecube", "wii", "gc" -> File(savesDir, "dolphin-emu/User")
            else -> return "Los mods en zip todavia no estan soportados para este sistema"
        }
        base.mkdirs()
        val baseCanon = base.canonicalPath
        var count = 0
        var skipped = 0
        java.util.zip.ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val path = entry.name.replace('\\', '/').removePrefix("/")
                    val out = modTarget(system, path, gameKey)?.let { File(base, it) }
                    // Zip-slip guard: never write outside the core's folder.
                    if (out != null && out.canonicalPath.startsWith(baseCanon + File.separator)) {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                        count++
                    } else {
                        skipped++
                    }
                }
                entry = zip.nextEntry
            }
        }
        return when {
            count == 0 -> "No se reconocio la estructura del zip ($skipped archivos omitidos)"
            skipped > 0 -> "OK: $count archivos importados, $skipped omitidos"
            else -> "OK: $count archivos importados"
        }
    }

    /** Where a zip entry goes, relative to the core's folder; null when it can't be placed. */
    private fun modTarget(system: String, rawPath: String, key: String?): String? {
        var segs = rawPath.split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty()) return null
        val known = when (system) {
            "psp" -> setOf("TEXTURES", "SAVEDATA", "GAME", "Cheats")
            "n64" -> setOf("hires_texture", "cache")
            else -> setOf("Load", "GameSettings", "Config")
        }
        // One wrapper folder ("MyPack/TEXTURES/...") is dropped when what follows is recognised.
        if (segs.size > 2 && segs[0] !in known && segs[1] in known) segs = segs.drop(1)
        val first = segs[0]
        val hasDir = segs.size > 1
        val path = segs.joinToString("/")
        val rest = segs.drop(1).joinToString("/")
        if (hasDir && first in known) return path
        val gameId = Regex("[A-Z0-9]{6}([A-Z0-9]{2})?")
        return when (system) {
            "psp" -> when {
                hasDir && Regex("[A-Z]{4}[0-9]{5}").matches(first) -> "TEXTURES/$path"
                key != null && hasDir -> "TEXTURES/$key/$rest"
                key != null -> "TEXTURES/$key/$path"
                else -> null
            }
            "n64" -> when {
                !hasDir && (path.endsWith(".hts", true) || path.endsWith(".htc", true)) -> "cache/$path"
                key != null && first.equals(key, true) && hasDir -> "hires_texture/$path"
                key != null && hasDir -> "hires_texture/$key/$rest"
                key != null -> "hires_texture/$key/$path"
                hasDir -> "hires_texture/$path"
                else -> null
            }
            else -> when {
                !hasDir && path.endsWith(".ini", true) && gameId.matches(path.dropLast(4)) -> "GameSettings/$path"
                hasDir && gameId.matches(first) -> "Load/Textures/$path"
                !hasDir && path.endsWith(".ini", true) && key != null -> "GameSettings/$key.ini"
                key != null && hasDir -> "Load/Textures/$key/$rest"
                key != null -> "Load/Textures/$key/$path"
                else -> null
            }
        }
    }
}
