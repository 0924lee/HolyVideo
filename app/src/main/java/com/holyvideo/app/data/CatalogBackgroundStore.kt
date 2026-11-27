package com.holyvideo.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * The custom catalog background lives in app storage.
 * A gallery URI is only a temporary grant, so the bytes are copied here.
 */
internal object CatalogBackgroundStore {
    const val FILE_NAME = "catalog-background.jpg"
    private const val MAX_EDGE = 2048

    fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    /** Power-of-two sample that brings the long edge down to [maxEdge] or below. */
    fun sampleSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        var wide = width
        var high = height
        while (wide > maxEdge || high > maxEdge) {
            wide /= 2
            high /= 2
            sample *= 2
        }
        return sample
    }

    fun save(context: Context, uri: Uri): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val opened = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
            true
        } ?: false
        if (!opened || bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        } ?: return false
        val target = file(context)
        val temp = File(target.parentFile, "$FILE_NAME.tmp")
        val wrote = runCatching {
            temp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
        }.isSuccess
        bitmap.recycle()
        if (!wrote || !temp.isFile || temp.length() == 0L) {
            temp.delete()
            return false
        }
        if (target.exists() && !target.delete()) {
            temp.delete()
            return false
        }
        if (!temp.renameTo(target)) {
            val copied = runCatching { temp.copyTo(target, overwrite = true) }.isSuccess
            temp.delete()
            if (!copied) return false
        }
        return target.isFile && target.length() > 0L
    }

    fun load(context: Context): ImageBitmap? {
        val target = file(context)
        if (!target.isFile || target.length() == 0L) return null
        val bitmap = BitmapFactory.decodeFile(target.absolutePath) ?: return null
        return bitmap.asImageBitmap()
    }
}
