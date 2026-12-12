package com.temzit.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.UUID

object MediaFiles {
    fun dir(c: Context): File = File(c.filesDir, "media").apply { mkdirs() }

    fun file(c: Context, name: String): File = File(dir(c), name)

    fun import(c: Context, uri: Uri): String? {
        val mime = c.contentResolver.getType(uri) ?: ""
        val ext = when {
            mime.contains("png") -> "png"
            mime.contains("webp") -> "webp"
            mime.contains("gif") -> "gif"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("mpeg") -> "mp3"
            mime.contains("ogg") -> "ogg"
            mime.contains("wav") -> "wav"
            mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "m4a"
            else -> mime.substringAfter('/', "bin").take(4).ifBlank { "bin" }
        }
        val name = "${UUID.randomUUID()}.$ext"
        val out = file(c, name)
        // some pickers (MIUI among them) answer openInputStream with null or
        // throw: fall back to the file descriptor before giving up
        val copied = try {
            c.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { input.copyTo(it) }
                true
            } ?: false
        } catch (_: Exception) {
            false
        } || try {
            c.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                java.io.FileInputStream(pfd.fileDescriptor).use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
                true
            } ?: false
        } catch (_: Exception) {
            false
        }
        if (!copied || out.length() == 0L) {
            out.delete()
            return null
        }
        return name
    }

    fun newName(ext: String): String = "${UUID.randomUUID()}.$ext"

    fun thumb(c: Context, name: String, reqW: Int): Bitmap? {
        val f = file(c, name)
        if (!f.exists()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= reqW && opts.outHeight / (sample * 2) >= reqW) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = BitmapFactory.decodeFile(f.absolutePath, o2) ?: return null
        try {
            val exif = ExifInterface(f.absolutePath)
            val deg = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (deg != 0f) {
                val m = Matrix().apply { postRotate(deg) }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
        } catch (_: Exception) {}
        return bmp
    }

    fun gc(c: Context, db: Db) {
        try {
            val used = mutableSetOf<String>()
            // bin items keep their media: a restored note must find its files
            (db.listNotes(null) + db.listDeleted()).forEach { n ->
                n.blocks.forEach { b ->
                    when (b) {
                        is Block.Image -> used.add(b.path)
                        is Block.Audio -> used.add(b.path)
                        else -> {}
                    }
                }
            }
            val files = dir(c).listFiles()?.map { it.name to it.lastModified() } ?: emptyList()
            GcPolicy.deletable(files, used, System.currentTimeMillis()).forEach { file(c, it).delete() }
        } catch (_: Exception) {}
    }
}
