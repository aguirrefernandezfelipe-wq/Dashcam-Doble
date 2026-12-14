package com.felipe.dashcam

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Storage {
    private val fmt = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)

    fun loopDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "loop").apply { mkdirs() }

    fun newFile(ctx: Context, tag: String): File =
        File(loopDir(ctx), "DASH_${fmt.format(Date())}_$tag.mp4")

    fun loopFiles(ctx: Context): List<File> =
        loopDir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".mp4") }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** Borra los clips más antiguos si se pasa del límite o queda poco espacio libre. */
    @Synchronized
    fun enforceLimit(ctx: Context, limitBytes: Long, inUse: Set<String>) {
        val dir = loopDir(ctx)
        val files = loopFiles(ctx).sortedBy { it.lastModified() }.toMutableList()
        var total = files.sumOf { it.length() }
        val minFree = 800L * 1024 * 1024
        for (f in files) {
            if (total <= limitBytes && dir.usableSpace > minFree) break
            if (f.name in inUse) continue
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    /** Copia un clip a Galería > Películas/Dashcam (ahí no se borra nunca solo). */
    fun copyToGallery(ctx: Context, f: File): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val cr = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, f.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Dashcam")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("sin uri")
            cr.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            cr.update(uri, values, null, null)
            true
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Dashcam")
            dir.mkdirs()
            val dst = File(dir, f.name)
            f.copyTo(dst, overwrite = true)
            MediaScannerConnection.scanFile(ctx, arrayOf(dst.absolutePath), arrayOf("video/mp4"), null)
            true
        }
    } catch (t: Throwable) {
        false
    }
}
