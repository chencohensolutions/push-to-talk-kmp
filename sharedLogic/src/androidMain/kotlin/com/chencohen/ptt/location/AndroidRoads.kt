package com.chencohen.ptt.location

import android.content.Context
import com.chencohen.ptt.location.meet.RoadData
import com.chencohen.ptt.location.meet.RoadEngine
import com.chencohen.ptt.location.meet.RoadFiles
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.config.ValhallaConfigFactory
import com.valhalla.valhalla.config.ValhallaConfigManager
import com.valhalla.valhalla.files.ValhallaFile
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * The road data in the app's own storage, out of any backup (2026-12-31, hen; sharedLogic location/meet/RoadData): one
 * tar as the server made it, read in place by Valhalla, and beside it what it is.
 */
internal class AndroidRoadFiles(context: Context) : RoadFiles {
    private val folder = folder(context)
    private val about = File(folder, "roads.txt")

    override fun kept(): RoadData? {
        val lines = runCatching { about.readLines() }.getOrNull()?.takeIf { it.size >= 3 } ?: return null
        val data = RoadData(lines[0], lines[1].toLongOrNull() ?: return null, lines[2])
        return data.takeIf { it.sound && File(path(it)).length() == it.size }
    }

    override fun path(data: RoadData): String = File(folder, "${data.version}.tar").path

    override fun begun(data: RoadData): Long {
        val part = part(data)
        folder.listFiles()?.forEach { if (it.name.endsWith(PART) && it != part) it.delete() }
        return part.length()
    }

    override fun add(data: RoadData, bytes: ByteArray) {
        folder.mkdirs()
        FileOutputStream(part(data), true).use { it.write(bytes) }
    }

    override fun sum(data: RoadData): String {
        val digest = MessageDigest.getInstance("SHA-256")
        part(data).inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    override fun keep(data: RoadData) {
        val whole = File(path(data))
        check(part(data).renameTo(whole)) { "The roads' file couldn't be named" }
        val next = File(folder, "roads.txt.new")
        next.writeText("${data.version}\n${data.size}\n${data.sha256}\n")
        check(next.renameTo(about)) { "The roads' file couldn't be noted" }
        // (What the planner has open of the one before stays readable to it until it is closed.)
        folder.listFiles()?.forEach { if (it.name.endsWith(TAR) && it != whole) it.delete() }
    }

    override fun drop(data: RoadData) {
        part(data).delete()
    }

    override fun clear() {
        folder.deleteRecursively()
    }

    override fun free(): Long = folder.apply { mkdirs() }.usableSpace

    private fun part(data: RoadData) = File(folder, data.version + PART)

    companion object {
        private const val TAR = ".tar"
        private const val PART = ".part"

        fun folder(context: Context): File = File(context.noBackupFilesDir, "roads")
    }
}

/**
 * Valhalla on this phone (github.com/Rallista/valhalla-mobile, MIT) over the road data at [path]. Its settings are its
 * own defaults with that file in them, written beside it. It asks no network: the settings name no server for tiles.
 */
internal class ValhallaEngine(context: Context, path: String) : RoadEngine {
    private val valhalla = Valhalla(
        context, ValhallaConfigFactory.usingTileExtract(path),
        ValhallaConfigManager(context, ValhallaFile(context, "valhalla.json", AndroidRoadFiles.folder(context))),
    )

    override fun route(request: String): String = valhalla.routeRaw(request)
    override fun times(request: String): String = valhalla.matrixRaw(request)
    override fun close() = valhalla.close()
}
