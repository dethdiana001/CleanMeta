package com.example.cleanmeta

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface

/** Lists the privacy-relevant metadata found in a file so the user can see what will be removed. */
object MetadataScanner {
    private val TAGS = listOf(
        ExifInterface.TAG_MAKE to "Camera make",
        ExifInterface.TAG_MODEL to "Camera model",
        ExifInterface.TAG_LENS_MODEL to "Lens",
        ExifInterface.TAG_SOFTWARE to "Software",
        ExifInterface.TAG_DATETIME_ORIGINAL to "Date taken",
        ExifInterface.TAG_ARTIST to "Artist",
        ExifInterface.TAG_COPYRIGHT to "Copyright",
        ExifInterface.TAG_IMAGE_UNIQUE_ID to "Unique ID",
    )

    fun scan(context: Context, uri: Uri): List<String> {
        val mime = context.contentResolver.getType(uri) ?: ""
        return if (mime.startsWith("video/")) scanVideo(context, uri) else scanImage(context, uri)
    }

    private fun scanImage(context: Context, uri: Uri): List<String> = runCatching {
        context.contentResolver.openInputStream(uri)!!.use { stream ->
            val exif = ExifInterface(stream)
            buildList {
                exif.latLong?.let { add("GPS: %.5f, %.5f".format(it[0], it[1])) }
                for ((tag, label) in TAGS) {
                    exif.getAttribute(tag)?.takeIf { it.isNotBlank() }?.let { add("$label: $it") }
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun scanVideo(context: Context, uri: Uri): List<String> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            val fields = listOf(
                MediaMetadataRetriever.METADATA_KEY_LOCATION to "GPS",
                MediaMetadataRetriever.METADATA_KEY_DATE to "Creation date",
                MediaMetadataRetriever.METADATA_KEY_AUTHOR to "Author",
                MediaMetadataRetriever.METADATA_KEY_WRITER to "Writer",
            )
            buildList {
                for ((key, label) in fields) {
                    r.extractMetadata(key)?.takeIf { it.isNotBlank() }?.let { add("$label: $it") }
                }
            }
        } catch (e: Exception) {
            emptyList()
        } finally {
            r.release()
        }
    }
}
