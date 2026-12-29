package com.gemmatoolkit.tools.redpen.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.content.Context
import java.io.File
import java.io.FileOutputStream

object ImagePrep {
    fun loadBitmapWithExif(path: String, maxDim: Int = 1440): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        return rotateIfNeeded(decoded, readExifRotation(path))
    }

    fun prepareForModel(context: Context, sourcePath: String, maxDim: Int = 1024): File {
        val bitmap = loadBitmapWithExif(sourcePath, maxDim = maxDim)
            ?: throw IllegalStateException("Could not decode photo.")
        val scale = minOf(
            1f,
            maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
        )
        val scaled = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val outFile = File(context.cacheDir, "redpen_model_input.jpg")
        FileOutputStream(outFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return outFile
    }

    fun saveBitmapForModel(context: Context, bitmap: Bitmap, maxDim: Int = 1024): File {
        val scale = minOf(
            1f,
            maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
        )
        val scaled = if (scale < 0.99f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val outFile = File(context.cacheDir, "redpen_model_input.jpg")
        FileOutputStream(outFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        if (scaled !== bitmap) scaled.recycle()
        return outFile
    }

    fun copyUriToCache(context: Context, uri: Uri): File {
        val dest = File(context.cacheDir, "gallery_${System.currentTimeMillis()}.jpg")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not read selected image.")
        input.use { stream ->
            FileOutputStream(dest).use { out ->
                stream.copyTo(out)
            }
        }
        return dest
    }

    private fun readExifRotation(path: String): Int {
        return runCatching {
            val exif = ExifInterface(path)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
    }

    private fun rotateIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
