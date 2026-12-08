package com.raineywrapper.converter

import android.content.Context
import android.os.StatFs
import com.raineywrapper.patcher.ApkPatcher
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/** ROM -> signed game APK, using the prebuilt player APK bundled in assets/. */
object Converter {
    private const val TEMPLATE_ASSET = "player.apk"
    private const val TEMPLATE_PACKAGE = "com.raineywrapper.template"
    private const val MARGIN = 150L shl 20

    class Request(
        val source: GameSource,
        val title: String,
        val appId: String,
        val image: File?,
        val embed: Boolean,
        /** For external-emulator systems: the chosen emulator first, then fallbacks. */
        val emulators: List<ExternalEmulator> = emptyList(),
        /** Para juegos web por enlace (Unity): la direccion https que abre el juego. */
        val url: String? = null,
    )

    fun interface Status {
        fun update(text: String, progress: Float?)
    }

    fun buildDir(context: Context) = File(context.cacheDir, "build")

    /** Rough free space the conversion needs: the unsigned and signed APKs exist briefly side by side. */
    fun spaceNeeded(source: GameSource, embed: Boolean): Long {
        if (!embed || source.system.folderGame) return MARGIN
        val rom = when (source) {
            is GameSource.Zipped -> source.entrySize
            is GameSource.Sheet -> source.tracks.sumOf { it.second.length() }
            else -> source.file.length()
        }
        return rom * 2 + MARGIN
    }

    fun freeSpace(context: Context) = StatFs(context.cacheDir.absolutePath).availableBytes

    fun convert(context: Context, request: Request, status: Status): File {
        if (request.source.system.id == "love") return convertLove(context, request, status)
        val needed = spaceNeeded(request.source, request.embed)
        val free = freeSpace(context)
        if (free < needed) {
            throw UserError(
                "Not enough free space: converting needs about ${formatSize(needed)}, ${formatSize(free)} available.\n\n" +
                    "Try \"Play from storage\" instead, which doesn't copy the game.",
            )
        }

        status.update("Preparing…", null)
        val template = templateFile(context)
        val dir = buildDir(context).apply {
            deleteRecursively()
            mkdirs()
        }

        val spec = ApkPatcher.Spec().apply {
            templatePackage = TEMPLATE_PACKAGE
            packageName = request.appId
            label = request.title
            versionCode = (System.currentTimeMillis() / 60_000).toInt() // same scheme as the desktop builder
            versionName = "device"
            keepCore = request.source.system.coreLibrary
            keepRuffle = request.source.system.id == "swf"
        }
        status.update("Making the icon…", null)
        spec.replace.putAll(IconMaker.entries(request.title, request.image))
        val (assets, _) = gameAssets(request.source, request.title, request.embed, request.emulators, request.url)
        spec.assets.addAll(assets)
        IconMaker.cover(request.image)?.let { spec.assets.add(ApkPatcher.Asset.ofBytes("cover.jpg", it)) }

        val unsigned = File(dir, "unsigned.apk")
        val signed = File(dir, request.appId + ".apk")
        ApkPatcher.patch(template, unsigned, spec) { done, total ->
            status.update("Packing the game… ${formatSize(done)} of ${formatSize(total)}", if (total > 0) done.toFloat() / total else null)
        }

        status.update("Signing…", null)
        val key = SigningKey.load(context)
        ApkPatcher.sign(unsigned, signed, key.key, key.certs)
        unsigned.delete()
        return signed
    }

    private const val LOVE_PACKAGE = "org.love2d.android"
    private const val LOVE_FILE = "love-11.5-android.apk"
    private const val LOVE_URL = "https://github.com/love2d/love/releases/download/11.5/love-11.5-android.apk"

    /** Juego de LÖVE: el reproductor oficial (descargado una vez) con el .love metido como assets/game.love. */
    private fun convertLove(context: Context, request: Request, status: Status): File {
        val love = request.source.file
        val needed = love.length() * 2 + MARGIN
        val free = freeSpace(context)
        if (free < needed) {
            throw UserError("No hay espacio suficiente: convertir necesita unos ${formatSize(needed)} y hay ${formatSize(free)} libres.")
        }
        status.update("Preparando…", null)
        val template = loveTemplate(context, status)
        val dir = buildDir(context).apply {
            deleteRecursively()
            mkdirs()
        }
        val spec = ApkPatcher.Spec().apply {
            templatePackage = LOVE_PACKAGE
            packageName = request.appId
            label = request.title
            versionCode = (System.currentTimeMillis() / 60_000).toInt()
            versionName = "device"
            assetDir = "assets/"
            align = true
            keepClassNames = true
        }
        spec.assets.add(ApkPatcher.Asset("game.love", love.length(), false) { love.inputStream() })
        val unsigned = File(dir, "unsigned.apk")
        val signed = File(dir, request.appId + ".apk")
        ApkPatcher.patch(template, unsigned, spec) { done, total ->
            status.update("Empaquetando el juego… ${formatSize(done)} de ${formatSize(total)}", if (total > 0) done.toFloat() / total else null)
        }
        status.update("Firmando…", null)
        val key = SigningKey.load(context)
        ApkPatcher.sign(unsigned, signed, key.key, key.certs)
        unsigned.delete()
        return signed
    }

    private fun looksLikeLove(file: File) = try {
        ZipFile(file).use { it.getEntry("lib/arm64-v8a/liblove.so") != null && it.getEntry("AndroidManifest.xml") != null }
    } catch (e: Exception) {
        false
    }

    /** El reproductor oficial de LÖVE 11.5: se baja una sola vez de GitHub y se guarda en la app. */
    private fun loveTemplate(context: Context, status: Status): File {
        val file = File(context.filesDir, LOVE_FILE)
        if (file.isFile && looksLikeLove(file)) return file
        status.update("Descargando el reproductor de LÖVE…", null)
        val tmp = File(context.filesDir, "$LOVE_FILE.tmp")
        try {
            val conn = (URL(LOVE_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            if (conn.responseCode != 200) throw UserError("GitHub respondio ${conn.responseCode} al bajar el reproductor de LÖVE.")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        output.write(buffer, 0, n)
                        done += n
                        status.update("Descargando el reproductor de LÖVE… ${formatSize(done)}", if (total > 0) done.toFloat() / total else null)
                    }
                }
            }
        } catch (e: UserError) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw UserError("No pude descargar el reproductor de LÖVE: ${e.message}\n\nConectate a internet y volve a intentar.")
        }
        if (!looksLikeLove(tmp)) {
            tmp.delete()
            throw UserError("El archivo descargado no es el reproductor de LÖVE. Volve a intentar.")
        }
        tmp.renameTo(file)
        return file
    }

    /** The bundled player APK, copied out once per version of this app so ZipFile can read it. */
    private fun templateFile(context: Context): File {
        val file = File(context.filesDir, TEMPLATE_ASSET)
        val marker = File(context.filesDir, "$TEMPLATE_ASSET.version")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        if (!file.exists() || !marker.exists() || marker.readText() != version) {
            context.assets.open(TEMPLATE_ASSET).use { input -> file.outputStream().use { input.copyTo(it) } }
            marker.writeText(version)
        }
        return file
    }
}
