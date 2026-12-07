package com.example.cleanmeta

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.io.OutputStream

object Cleaner {

    /** Writes a metadata-free copy to Pictures/CleanMeta (Movies/CleanMeta for video) and returns its Uri. */
    fun clean(context: Context, source: Uri, displayName: String): Uri {
        val resolver = context.contentResolver
        val mime = resolver.getType(source) ?: "image/jpeg"
        if (mime.startsWith("video/")) return VideoCleaner.clean(context, source, displayName)
        val base = displayName.substringBeforeLast('.', displayName)
        val isPng = mime == "image/png"
        val outMime = if (isPng) "image/png" else "image/jpeg"
        val ext = if (isPng) "png" else "jpg"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "clean_$base.$ext")
            put(MediaStore.Images.Media.MIME_TYPE, outMime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CleanMeta")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val dest = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create output file")

        try {
            resolver.openOutputStream(dest)!!.use { out ->
                when {
                    mime == "image/jpeg" && !needsRotation(context, source) ->
                        resolver.openInputStream(source)!!.use { JpegStripper.strip(it, out) }
                    isPng ->
                        resolver.openInputStream(source)!!.use { PngStripper.strip(it, out) }
                    else -> reencodeAsJpeg(context, source, out)
                }
            }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(dest, done, null, null)
        } catch (e: Exception) {
            resolver.delete(dest, null, null)
            throw e
        }
        return dest
    }

    /** Stripping EXIF also removes the orientation tag, so rotated photos need re-encoding. */
    private fun needsRotation(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openInputStream(uri)!!.use {
            val o = ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
            o != ExifInterface.ORIENTATION_NORMAL && o != ExifInterface.ORIENTATION_UNDEFINED
        }
    }.getOrDefault(false)

    /** Lossy fallback (WebP, HEIC, rotated JPEGs): decoding bakes in rotation and drops all metadata. */
    private fun reencodeAsJpeg(context: Context, uri: Uri, out: OutputStream) {
        val bitmap = ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(context.contentResolver, uri)
        ) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        bitmap.recycle()
    }
}
