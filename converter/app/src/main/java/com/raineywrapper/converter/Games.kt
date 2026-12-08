package com.raineywrapper.converter

import android.content.Context
import com.raineywrapper.patcher.ApkPatcher
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipFile

/** Shown to the user as-is. */
class UserError(message: String) : Exception(message)

data class GameSystem(
    val id: String,
    val name: String,
    /** Buildbot core name, e.g. "mgba"; null for systems that use an external emulator app. */
    val core: String?,
    val extensions: List<String>,
    /** Folder names that identify this system when an extension is shared (".chd" for PS1, PS2, Dreamcast). */
    val folders: List<String>,
    /** Disc-based systems default to playing from storage, since their images are huge. */
    val disc: Boolean,
    /** Emulator apps the game is handed to when there's no bundled core (PS2, Dreamcast). */
    val external: List<ExternalEmulator>,
    /** BIOS file names relative to the core's system folder, bundled when found; may end in "*.bin". */
    val bios: List<String>,
    /** The game can't start without a BIOS (PS2). */
    val biosRequired: Boolean,
    /**
     * The "ROM" is one file inside a game folder (index.html, Game.exe) and needs its sibling files,
     * so the game is always played from where it is: never embedded, never zipped.
     */
    val folderGame: Boolean = false,
    /**
     * El juego no esta en el telefono: es una pagina web que la app abre (juegos de Unity que solo se pueden
     * jugar en el navegador). El .exe elegido solo sirve para ponerle nombre; lo que cuenta es el enlace.
     */
    val webUrl: Boolean = false,
) {
    val coreLibrary get() = core?.let { "lib${it}_libretro_android.so" }
    val isExternal get() = external.isNotEmpty()
}

data class ExternalEmulator(
    val name: String,
    val packageName: String,
    val activity: String,
    val action: String,
    val extra: String?,
    /** "path" to hand over the plain file path instead of a content:// URI. */
    val uri: String?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("package", packageName).put("activity", activity).put("action", action)
        .apply {
            if (extra != null) put("extra", extra)
            if (uri != null) put("uri", uri)
        }
}

/** systems.json is copied from builder/ at build time, so desktop and device agree on extensions. */
object Systems {
    @Volatile private var cache: List<GameSystem>? = null

    /** LÖVE no esta en systems.json (lo usa tambien el constructor de escritorio): se agrega aqui. */
    private val loveSystem = GameSystem(
        id = "love", name = "LÖVE (.love)", core = null, extensions = listOf("love"), folders = listOf("love", "love2d"),
        disc = false, external = emptyList(), bios = emptyList(), biosRequired = false,
    )

    fun all(context: Context): List<GameSystem> = cache ?: run {
        val json = JSONObject(context.assets.open("systems.json").bufferedReader().use { it.readText() })
        val systems = json.getJSONObject("systems")
        systems.keys().asSequence().map { id ->
            val s = systems.getJSONObject(id)
            GameSystem(
                id = id,
                name = s.getString("name"),
                core = s.optString("core").ifEmpty { null },
                extensions = s.getJSONArray("extensions").strings().map { it.lowercase() },
                folders = s.optJSONArray("folders")?.strings()?.map { it.lowercase() } ?: emptyList(),
                disc = s.optBoolean("disc", false),
                external = s.optJSONArray("external")?.let { arr ->
                    List(arr.length()) {
                        val e = arr.getJSONObject(it)
                        ExternalEmulator(
                            e.getString("name"), e.getString("package"), e.getString("activity"),
                            e.optString("action", "android.intent.action.VIEW"), e.optString("extra").ifEmpty { null },
                            e.optString("uri").ifEmpty { null },
                        )
                    }
                } ?: emptyList(),
                bios = s.optJSONArray("bios")?.strings() ?: emptyList(),
                biosRequired = s.optBoolean("biosRequired", false),
                folderGame = s.optBoolean("folderGame", false),
                webUrl = s.optBoolean("webUrl", false),
            )
        }.toList().let { list -> if (list.any { it.id == "love" }) list else list + loveSystem }.also { cache = it }
    }

    private fun JSONArray.strings() = List(length()) { getString(it) }

    /**
     * The system for a ROM. When several systems share the extension, the ROM's folder
     * (or its parent's) decides, e.g. "dreamcast/Game.chd"; otherwise the first listed wins.
     * Nintendo discs say in their header whether they're GameCube or Wii, which beats the folder.
     */
    fun forFile(context: Context, ext: String, file: File): GameSystem? {
        var candidates = all(context).filter { ext.lowercase() in it.extensions }
        if (candidates.size <= 1) return candidates.firstOrNull()
        if (candidates.any { it.id == "gamecube" || it.id == "wii" }) {
            val kind = nintendoDisc(file)
            candidates = candidates.filter { it.id == kind }.ifEmpty { candidates }
        }
        val folders = generateSequence(file.parentFile) { it.parentFile }.take(2).map { it.name.lowercase() }.toList()
        return candidates.firstOrNull { sys -> folders.any { it in sys.folders } } ?: candidates.first()
    }

    fun supportedExtensions(context: Context) = all(context).flatMap { it.extensions }.toSet() + "zip"

    /** "wii" or "gamecube" from the disc header (both use .iso, .rvz, .gcz...), or null. */
    private fun nintendoDisc(file: File): String? = try {
        java.io.RandomAccessFile(file, "r").use { f ->
            fun read(offset: Long, size: Int): ByteArray? {
                if (f.length() < offset + size) return null
                f.seek(offset)
                return ByteArray(size).also { f.readFully(it) }
            }
            fun ByteArray.u32(at: Int, little: Boolean = false): Long {
                val b = (0 until 4).map { this[at + it].toLong() and 0xFF }
                val ordered = if (little) b.reversed() else b
                return ordered.fold(0L) { acc, v -> (acc shl 8) or v }
            }
            fun fromHeader(h: ByteArray?): String? = when {
                h == null -> null
                h.u32(0x18) == 0x5D1C9EA3L -> "wii"
                h.u32(0x1C) == 0xC2339F3DL -> "gamecube"
                else -> null
            }
            val start = read(0, 0x60) ?: return null
            val magic = String(start, 0, 4, Charsets.ISO_8859_1)
            when {
                magic == "WBFS" -> "wii"
                // WIA/RVZ: header 2 starts at 0x48 with the disc type.
                magic == "WIA\u0001" || magic == "RVZ\u0001" -> when (start.u32(0x48)) { 1L -> "gamecube"; 2L -> "wii"; else -> null }
                // GCZ: sub-type 0 = GameCube, 1 = Wii.
                start.u32(0, little = true) == 0xB10BC001L -> when (start.u32(4, little = true)) { 0L -> "gamecube"; 1L -> "wii"; else -> null }
                // CISO: the disc starts after the 32 KB block map.
                magic == "CISO" -> fromHeader(read(0x8000, 0x20))
                else -> fromHeader(start)
            }
        }
    } catch (_: java.io.IOException) {
        null
    }
}

/**
 * RPG Maker VX Ace (RGSS3) games have no index.html or RPG_RT.ldb. Unzipped they look like
 * `Game.exe`, `Game.ini` and `Game.rgss3a` (or a `Data` folder with loose `.rvdata2` files).
 * The .exe is just the RGSS player: the game lives in the files next to it.
 */
object Rgss3 {
    private fun siblings(exe: File): List<File> = exe.parentFile?.listFiles()?.toList().orEmpty()

    /** `Game.exe` is a VX Ace game when `Game.ini` (same name) and the encrypted archive or loose data sit next to it. */
    fun isGameExe(exe: File): Boolean {
        if (exe.ext != "exe") return false
        val files = siblings(exe)
        val hasIni = files.any { it.isFile && it.name.equals(exe.nameWithoutExtension + ".ini", ignoreCase = true) }
        if (!hasIni) return false
        val hasArchive = files.any { it.isFile && it.ext == "rgss3a" }
        val data = files.firstOrNull { it.isDirectory && it.name.equals("Data", ignoreCase = true) }
        val hasLooseData = data?.listFiles()?.any { it.isFile && it.name.equals("Scripts.rvdata2", ignoreCase = true) } == true
        return hasArchive || hasLooseData
    }

    /** True for a zip entry list that holds a VX Ace game. */
    fun looksLikeGame(entryNames: List<String>): Boolean {
        val names = entryNames.map { File(it).name.lowercase() }
        return names.any { it.endsWith(".rgss3a") || it == "scripts.rvdata2" }
    }
}

/**
 * Juegos de PC hechos con GameMaker (Touhou Luna Nights y similares): `juego.exe` es solo el
 * runner de Windows y el juego es `data.win` (con `data/` o los .ogg al lado).
 */
object GameMakerPc {
    fun isGameExe(exe: File): Boolean {
        if (exe.ext != "exe") return false
        return exe.parentFile?.listFiles()?.any { it.isFile && it.name.equals("data.win", ignoreCase = true) } == true
    }

    fun looksLikeGame(entryNames: List<String>): Boolean = entryNames.any { File(it).name.equals("data.win", ignoreCase = true) }
}

/**
 * Juegos de PC hechos con Unity (Kenzu y similares): `Juego.exe` junto a `UnityPlayer.dll` y a la carpeta
 * `Juego_Data`. Esa version es para Windows y no corre en el telefono; lo unico que se puede hacer es abrir
 * su version web (si el desarrollador la publica) desde un enlace.
 */
object UnityPc {
    fun isGameExe(exe: File): Boolean {
        if (exe.ext != "exe") return false
        val files = exe.parentFile?.listFiles() ?: return false
        val hasPlayer = files.any { it.isFile && it.name.equals("UnityPlayer.dll", ignoreCase = true) }
        val hasData = files.any { it.isDirectory && it.name.equals(exe.nameWithoutExtension + "_Data", ignoreCase = true) }
        return hasPlayer && hasData
    }

    fun looksLikeGame(entryNames: List<String>): Boolean = entryNames.any { File(it).name.equals("UnityPlayer.dll", ignoreCase = true) }
}

/** Direccion de un juego web: solo https, con un dominio. Si falta el esquema se lo agrega. Null si no sirve. */
fun normalizeGameUrl(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
    val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
    if (!withScheme.startsWith("https://", ignoreCase = true)) return null
    val host = runCatching { java.net.URI(withScheme).host }.getOrNull() ?: return null
    return withScheme.takeIf { host.contains('.') }
}

/**
 * Juegos RPG Maker MV / MZ empaquetados con NW.js: `Game.exe` es solo el lanzador de Windows y el juego
 * es un index.html con su carpeta js/ (en `www/` para MV, junto al .exe para MZ). Nunca se ejecuta el .exe.
 */
object RpgMv {
    private fun child(dir: File?, name: String): File? =
        dir?.listFiles()?.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun looksLikeGame(root: File?): Boolean {
        val index = child(root, "index.html")
        return index != null && index.isFile && child(root, "js")?.isDirectory == true
    }

    /** El index.html del juego cuyo lanzador es [exe], o null si no es un juego MV/MZ. */
    fun indexFor(exe: File): File? {
        if (exe.ext != "exe") return null
        val dir = exe.parentFile ?: return null
        val www = child(dir, "www")?.takeIf { it.isDirectory }
        val root = listOfNotNull(www, dir).firstOrNull { looksLikeGame(it) } ?: return null
        return child(root, "index.html")
    }
}

/** RPG Maker XP (RGSS1) y VX (RGSS2): el .exe es un reproductor de Windows y esos motores no estan soportados. */
object RpgMakerOld {
    fun engineOf(exe: File): String? {
        if (exe.ext != "exe") return null
        val files = exe.parentFile?.listFiles()?.toList().orEmpty()
        val data = files.firstOrNull { it.isDirectory && it.name.equals("Data", ignoreCase = true) }
            ?.listFiles()?.map { it.name.lowercase() }.orEmpty()
        return when {
            files.any { it.isFile && it.ext == "rgssad" } || "scripts.rxdata" in data -> "XP"
            files.any { it.isFile && it.ext == "rgss2a" } || "scripts.rvdata" in data -> "VX"
            else -> null
        }
    }
}

/** Nombre del juego para un juego de carpeta: la carpeta del index.html, o la de arriba si esta en `www`. */
fun gameFolderName(file: File): String {
    val dir = file.parentFile
    val base = if (dir?.name.equals("www", ignoreCase = true)) dir?.parentFile else dir
    return base?.name ?: "game"
}

/** Id del sistema de un .exe segun los archivos que tiene al lado, o null si no es un juego conocido. */
fun systemIdForExe(exe: File): String? = when {
    Rgss3.isGameExe(exe) -> "rgss3"
    GameMakerPc.isGameExe(exe) -> "gamemaker"
    UnityPc.isGameExe(exe) -> "unityweb"
    else -> null
}

/** Track files that only make sense together with a .cue sheet. */
private val TRACK_EXTENSIONS = setOf("bin", "img", "iso", "wav")
/** Already-compressed formats; deflating them again only costs time. */
private val PRECOMPRESSED = setOf("chd", "pbp", "zip", "7z")

/** Lower-case extension; "Game.xiso.iso" counts as "xiso" so Xbox images are recognised anywhere. */
val File.ext get() = if (name.lowercase().endsWith(".xiso.iso")) "xiso" else extension.lowercase()

/** A ROM the user picked, worked out into what the APK needs. */
sealed class GameSource(val file: File, val system: GameSystem) {
    /** Name the default title is derived from (the ROM inside a zip, not the zip). */
    abstract val displayName: String
    open val canLink get() = true

    class Single(file: File, system: GameSystem) : GameSource(file, system) {
        // Juegos de carpeta (web, VX Ace): el nombre es el de su carpeta, porque el archivo es siempre
        // index.html / Game.exe y no dice nada del juego.
        override val displayName get() = if (system.folderGame) gameFolderName(file) + "." + file.ext else file.name
    }

    class Zipped(file: File, system: GameSystem, val entryName: String, val entrySize: Long) : GameSource(file, system) {
        override val displayName get() = File(entryName).name
        override val canLink get() = false // cores need an extracted file
    }

    /** A .cue or .gdi sheet plus the track files it lists. */
    class Sheet(file: File, system: GameSystem, val tracks: List<Pair<String, File>>) : GameSource(file, system) {
        override val displayName get() = file.name
    }

    companion object {
        fun resolve(context: Context, file: File, systemOverride: GameSystem? = null): GameSource {
            if (!file.canRead()) throw UserError("Can't read ${file.name}.")
            val ext = file.ext
            if (ext == "msi" || ext == "bat") {
                throw UserError(
                    "${file.name} es un programa de Windows (.$ext) y no se puede abrir en el celular.\n\n" +
                        "Solo se leen juegos web HTML5 (index.html: RPG Maker MV/MZ, novelas visuales, plataformas) y de RPG Maker 2000/2003 (RPG_RT.ldb). " +
                        "Si tu juego es otro, busca una version para Android.",
                )
            }
            if (ext == "zip") return resolveZip(context, file, systemOverride)

            if (ext == "love") {
                val ok = try { ZipFile(file).use { it.getEntry("main.lua") != null } } catch (e: Exception) { false }
                if (!ok) {
                    throw UserError(
                        "${file.name} no es un juego de LÖVE valido: un .love es un zip que tiene main.lua en su raiz " +
                            "(no dentro de una carpeta).",
                    )
                }
            }
            val cue = File(file.parentFile, file.nameWithoutExtension + ".cue")
            if (ext in TRACK_EXTENSIONS && cue.exists()) {
                throw UserError("${file.name} is one track of a disc.\n\nPick ${cue.name} instead.")
            }
            // Game.exe de RPG Maker MV/MZ: el juego es el index.html que tiene al lado; el .exe no se ejecuta.
            if (ext == "exe") {
                RpgMv.indexFor(file)?.let { index ->
                    val web = systemOverride ?: Systems.all(context).firstOrNull { it.id == "rpgmv" }
                        ?: throw UserError("Este conversor no incluye el sistema de juegos web.")
                    return Single(index, web)
                }
            }
            // Un .exe suelto no es un juego: solo valen los de RPG Maker VX Ace (con su .ini y su .rgss3a al lado)
            // y los de GameMaker (con su data.win). El tipo lo dicen los archivos, no la carpeta.
            val exeSystemId = if (ext == "exe") systemIdForExe(file) else null
            if (ext == "exe" && exeSystemId == null) {
                RpgMakerOld.engineOf(file)?.let { engine ->
                    throw UserError(
                        "${file.name} es un juego de RPG Maker $engine, que todavia no es compatible.\n\n" +
                            "Solo se soportan RPG Maker MV/MZ y VX Ace.",
                    )
                }
                throw UserError(
                    "${file.name} no parece un juego compatible.\n\n" +
                        "RPG Maker VX Ace: tiene que estar junto a ${file.nameWithoutExtension}.ini y a su .rgss3a " +
                        "(o a Data/Scripts.rvdata2).\n" +
                        "GameMaker: tiene que estar junto a data.win.\n" +
                        "Unity: tiene que estar junto a UnityPlayer.dll y a su carpeta _Data.\n" +
                        "RPG Maker MV/MZ: tiene que estar junto a su index.html (o a la carpeta www).",
                )
            }
            val system = systemOverride
                ?: exeSystemId?.let { id -> Systems.all(context).firstOrNull { it.id == id } }
                ?: Systems.forFile(context, ext, file)
                ?: throw UserError("${file.name}: .$ext files aren't supported.")
            if (system.id == "rpgmv" && ext != "html" && ext != "htm") {
                throw UserError("Para este tipo de juego elegi el archivo index.html de su carpeta, no ${file.name}.")
            }
            if (ext == "cue") return Sheet(file, system, parseSheet(file, CUE_FILES))
            if (ext == "gdi") return Sheet(file, system, parseSheet(file, GDI_FILES))
            return Single(file, system)
        }

        private fun resolveZip(context: Context, file: File, systemOverride: GameSystem?): GameSource {
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
                // Juego web en un .zip: se descomprime junto al zip (carpeta con su nombre) y se usa su index.html.
                val webIndex = entries.filter { File(it.name).name.equals("index.html", ignoreCase = true) }
                    .minByOrNull { it.name.count { c -> c == '/' } }
                if (webIndex != null) {
                    val web = Systems.all(context).firstOrNull { it.id == "rpgmv" }
                        ?: throw UserError("Este programa no trae el modo de juegos web.")
                    return Single(extractWebZip(zip, entries, webIndex, file), web)
                }
                if (Rgss3.looksLikeGame(entries.map { it.name })) {
                    throw UserError("${file.name} es un juego de RPG Maker VX Ace.\n\nDescomprimelo primero y elegi su archivo Game.exe.")
                }
                if (GameMakerPc.looksLikeGame(entries.map { it.name })) {
                    throw UserError("${file.name} es un juego de PC (GameMaker).\n\nDescomprimelo primero y elegi su .exe.")
                }
                if (UnityPc.looksLikeGame(entries.map { it.name })) {
                    throw UserError("${file.name} es un juego de PC (Unity).\n\nDescomprimelo primero y elegi su .exe.")
                }
                if (entries.any { File(it.name).ext == "exe" }) {
                    throw UserError(
                        "${file.name} es un juego de PC (Windows), no una ROM.\n\n" +
                            "Esos juegos solo se pueden convertir si estan hechos con RPG Maker (MV/MZ o VX Ace), GameMaker, Unity o son juegos web. " +
                            "Shovel Knight y otros juegos nativos de PC no son compatibles.",
                    )
                }
                if (entries.any { File(it.name).ext == "cue" }) {
                    throw UserError("${file.name} contains a disc image (.cue).\n\nUnzip it first, then pick the .cue file.")
                }
                for (entry in entries) {
                    val system = systemOverride ?: Systems.forFile(context, File(entry.name).ext, file) ?: continue
                    if (system.isExternal) continue
                    return Zipped(file, system, entry.name, entry.size)
                }
            }
            throw UserError("${file.name} doesn't contain a supported ROM.")
        }

        /** Descomprime un juego web en una carpeta junto al .zip (con su nombre) y devuelve su index.html. */
        private fun extractWebZip(zip: ZipFile, entries: List<java.util.zip.ZipEntry>, index: java.util.zip.ZipEntry, source: File): File {
            val prefix = index.name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val dest = File(source.parentFile, source.nameWithoutExtension)
            val target = File(dest, File(index.name).name)
            if (target.isFile) return target
            try {
                dest.mkdirs()
                val rootPath = dest.canonicalPath + File.separator
                // El index.html va al final: si se corta la descompresion, la proxima vez se vuelve a hacer entera.
                for (entry in entries.sortedBy { it == index }) {
                    if (!entry.name.startsWith(prefix)) continue
                    val out = File(dest, entry.name.removePrefix(prefix))
                    if (!out.canonicalPath.startsWith(rootPath)) continue
                    out.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                }
            } catch (ex: Exception) {
                throw UserError("No pude descomprimir ${source.name}: ${ex.message}\n\nDescomprimilo a mano y elegi su archivo index.html.")
            }
            if (!target.isFile) throw UserError("No pude descomprimir ${source.name}.\n\nDescomprimilo a mano y elegi su archivo index.html.")
            return target
        }

        /** `FILE "Track 01.bin" BINARY` */
        private val CUE_FILES = Regex("""^\s*FILE\s+"?(.+?)"?\s+\S+\s*$""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
        /** `1 0 4 2352 "Track 01.bin" 0` or `1 0 4 2352 track01.bin 0` */
        private val GDI_FILES = Regex("""^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(\S+))\s+-?\d+\s*$""", RegexOption.MULTILINE)

        private fun parseSheet(sheet: File, pattern: Regex): List<Pair<String, File>> {
            val refs = pattern.findAll(sheet.readText())
                .map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.distinct().toList()
            if (refs.isEmpty()) throw UserError("${sheet.name} doesn't list any tracks.")
            return refs.map { ref ->
                val track = File(sheet.parentFile, ref)
                if (!track.exists()) throw UserError("${sheet.name} needs \"$ref\", which isn't in the same folder.")
                ref to track
            }
        }
    }
}

/** Folders that commonly hold BIOS files, relative to each storage root. */
private val BIOS_FOLDERS = listOf(
    "bios", "BIOS", "Bios", "RetroArch/system", "retroarch/system", "Roms/bios", "ROMs/bios", "ps2/bios", "bios/ps2", "bios/pcsx2/bios",
)

/** PS2 BIOS dumps are 4 MB; anything else matching "*.bin" in a bios folder isn't one. */
private const val PS2_BIOS_SIZE = 4L * 1024 * 1024

/**
 * BIOS files for [system] found on the device: next to the ROM's system folder
 * (e.g. /storage/XXXX/bios when the ROM is in /storage/XXXX/psx) or in a common bios folder.
 */
fun findBios(rom: File, system: GameSystem): Map<String, File> {
    if (system.bios.isEmpty()) return emptyMap()
    val roots = mutableListOf<File>()
    rom.parentFile?.parentFile?.let { roots += it }
    roots += android.os.Environment.getExternalStorageDirectory()
    File("/storage").listFiles()?.filter { it.isDirectory && it.canRead() && it.name != "emulated" && it.name != "self" }?.let { roots += it }
    rom.parentFile?.let { roots += it } // e.g. ps2/bios next to ps2/game.iso
    val dirs = roots.flatMap { root -> BIOS_FOLDERS.map { File(root, it) } }.filter { it.isDirectory }.distinctBy { it.canonicalPath }
    return system.bios.mapNotNull { name ->
        if (name.endsWith("*.bin")) {
            // Any BIOS dump: model-specific names (scph39001.bin, SCPH-70012.bin, ...).
            val folder = name.removeSuffix("*.bin")
            val candidates = dirs
                .flatMap { dir -> dir.listFiles().orEmpty().sortedBy { it.name.lowercase() } }
                .filter { it.isFile && it.ext == "bin" && !it.name.startsWith(".") && it.length() == PS2_BIOS_SIZE }
            val regional = regionDigits(rom.name)
            val best = candidates.firstOrNull { bios -> modelRegionDigit(bios.name) in regional } ?: candidates.firstOrNull()
            best?.let { (folder + it.name) to it }
        } else {
            dirs.firstNotNullOfOrNull { dir -> File(dir, name).takeIf { it.isFile } ?: File(dir, name.lowercase()).takeIf { it.isFile } }?.let { name to it }
        }
    }.toMap()
}

/** PS2 model numbers end in a region digit: SCPH-39001 is USA, SCPH-30004R Europe, SCPH-10000 Japan. */
private fun modelRegionDigit(biosName: String): Char? =
    Regex("""(\d{4,5})""").find(biosName)?.groupValues?.get(1)?.last()

/** Region digits matching a "(USA)" / "(Europe)" / "(Japan)" tag in the game's file name. */
private fun regionDigits(romName: String): Set<Char> = when {
    romName.contains("(USA", ignoreCase = true) -> setOf('1')
    romName.contains("(Europe", ignoreCase = true) -> setOf('2', '3', '4')
    romName.contains("(Japan", ignoreCase = true) -> setOf('0')
    else -> emptySet()
}

/** What goes into assets/game/: game.json plus (when embedding) the ROM files, plus any BIOS files. */
fun gameAssets(
    source: GameSource,
    title: String,
    embed: Boolean,
    emulators: List<ExternalEmulator> = emptyList(),
    url: String? = null,
): Pair<List<ApkPatcher.Asset>, Long> {
    val json = JSONObject()
        .put("title", title)
        .put("system", source.system.id)
        .put("core", source.system.coreLibrary ?: "")
    if (source.system.webUrl) {
        json.put("url", url ?: throw UserError("Falta el enlace del juego."))
    }
    if (emulators.isNotEmpty()) json.put("external", JSONArray(emulators.map { it.toJson() }))
    val assets = mutableListOf<ApkPatcher.Asset>()

    // Juegos de carpeta: el juego son todos los archivos junto al .exe / .html, asi que siempre se juega donde esta.
    if (!embed || source.system.folderGame) {
        json.put("rom", source.file.absolutePath).put("linked", true).put("files", JSONArray())
    } else {
        when (source) {
            is GameSource.Single -> {
                val name = "rom." + source.file.ext
                assets += ApkPatcher.Asset(name, source.file.length(), source.file.ext !in PRECOMPRESSED) { source.file.inputStream() }
                json.put("rom", name)
            }
            is GameSource.Zipped -> {
                val name = "rom." + File(source.entryName).ext
                assets += ApkPatcher.Asset(name, source.entrySize, true) { openZipEntry(source.file, source.entryName) }
                json.put("rom", name)
            }
            is GameSource.Sheet -> {
                // Rename tracks to predictable asset names and rewrite the sheet to match.
                var text = source.file.readText()
                source.tracks.forEachIndexed { i, (ref, track) ->
                    val name = "rom" + (if (i == 0) "" else "_%02d".format(i + 1)) + "." + track.ext
                    // Keep the name quoted: some cores' cue parsers (PCSX2) reject unquoted names.
                    text = if (text.contains("\"$ref\"")) text.replace("\"$ref\"", "\"$name\"") else text.replace(ref, "\"$name\"")
                    assets += ApkPatcher.Asset(name, track.length(), true) { track.inputStream() }
                }
                val sheetName = "rom." + source.file.ext
                assets += ApkPatcher.Asset.ofBytes(sheetName, text.toByteArray())
                json.put("rom", sheetName)
            }
        }
        json.put("files", JSONArray(assets.map { it.name() }))
    }
    val total = assets.sumOf { it.size() }
    json.put("totalBytes", total)
    val bios = findBios(source.file, source.system)
    if (bios.isNotEmpty()) {
        json.put("systemFiles", JSONArray(bios.keys.toList()))
        for ((name, file) in bios) assets += ApkPatcher.Asset("system/$name", file.length(), true) { file.inputStream() }
    }
    return (listOf(ApkPatcher.Asset.ofBytes("game.json", json.toString(2).toByteArray())) + assets) to total
}

private fun openZipEntry(file: File, entryName: String): InputStream {
    val zip = ZipFile(file)
    return object : FilterInputStream(zip.getInputStream(zip.getEntry(entryName))) {
        override fun close() {
            super.close()
            zip.close()
        }
    }
}

/** "Mario Kart - Super Circuit (USA) [!].gba" -> "Mario Kart - Super Circuit" (same rules as the desktop builder). */
fun titleFromFileName(name: String): String {
    // ".nkit.iso" and similar double extensions: drop the inner format tag too.
    val stem = name.substringBeforeLast('.').removeSuffix(".nkit").removeSuffix(".xiso")
    val cleaned = stem.replace(Regex("""[(\[].*?[)\]]"""), "").replace('_', ' ')
        .replace(Regex("""\s+"""), " ").trim(' ', '-')
    return cleaned.ifEmpty { stem }
}

/** "Mario Kart - Super Circuit" -> "com.raineywrapper.mario_kart_super_circuit" (same rules as the desktop builder). */
fun appIdFor(title: String): String {
    var part = title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
    if (part.isEmpty()) part = "game"
    if (!part[0].isLetter()) part = "g$part"
    return "com.raineywrapper.$part"
}
