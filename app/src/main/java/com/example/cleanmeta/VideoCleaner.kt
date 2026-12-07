package com.example.cleanmeta

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Lossless video cleaner: copies the encoded audio/video samples into a fresh MP4
 * without re-encoding. Location, creation-date and other container metadata are not
 * carried over, and non-audio/video tracks (e.g. timed metadata) are dropped.
 * The rotation flag is preserved so the video still plays upright.
 */
object VideoCleaner {

    fun clean(context: Context, source: Uri, displayName: String): Uri {
        val resolver = context.contentResolver
        val base = displayName.substringBeforeLast('.', displayName)

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "clean_$base.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CleanMeta")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val dest = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create output file")

        try {
            // MediaMuxer needs a seekable read/write descriptor.
            resolver.openFileDescriptor(dest, "rw")!!.use { pfd ->
                remux(context, source, pfd.fileDescriptor)
            }
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(dest, done, null, null)
        } catch (e: Exception) {
            resolver.delete(dest, null, null)
            throw e
        }
        return dest
    }

    private fun remux(context: Context, source: Uri, outFd: FileDescriptor) {
        val extractor = MediaExtractor()
        val muxer = MediaMuxer(outFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            extractor.setDataSource(context, source, null)
            val rotation = readRotation(context, source)

            val trackMap = HashMap<Int, Int>()
            var bufferSize = 1 shl 20
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                trackMap[i] = muxer.addTrack(format) // throws if MP4 can't hold this codec
                extractor.selectTrack(i)
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    bufferSize = maxOf(bufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
            }
            if (trackMap.isEmpty()) throw IOException("No audio or video tracks found")

            if (rotation != 0) muxer.setOrientationHint(rotation)
            // Intentionally NOT calling muxer.setLocation(): no GPS in the output.
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                val time = extractor.sampleTime
                if (size < 0 || time < 0) break
                info.set(0, size, time, extractor.sampleFlags)
                muxer.writeSampleData(trackMap.getValue(extractor.sampleTrackIndex), buffer, info)
                extractor.advance()
            }
            started = false
            muxer.stop()
        } finally {
            if (started) runCatching { muxer.stop() }
            muxer.release()
            extractor.release()
        }
    }

    private fun readRotation(context: Context, uri: Uri): Int {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            r.release()
        }
    }
}
