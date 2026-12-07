package com.example.cleanmeta

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Lossless PNG cleaner: drops text chunks, EXIF and modification-time chunks. */
object PngStripper {
    private val SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val DROP = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")

    fun strip(input: InputStream, output: OutputStream) {
        val inp = DataInputStream(BufferedInputStream(input))
        val out = DataOutputStream(BufferedOutputStream(output))

        val sig = ByteArray(8)
        inp.readFully(sig)
        if (!sig.contentEquals(SIGNATURE)) throw IOException("Not a PNG")
        out.write(sig)

        while (true) {
            val len = try { inp.readInt() } catch (e: EOFException) { break }
            val typeBytes = ByteArray(4)
            inp.readFully(typeBytes)
            val type = String(typeBytes, Charsets.US_ASCII)
            val data = ByteArray(len)
            inp.readFully(data)
            val crc = inp.readInt()

            if (type !in DROP) {
                out.writeInt(len)
                out.write(typeBytes)
                out.write(data)
                out.writeInt(crc)
            }
            if (type == "IEND") break
        }
        out.flush()
    }
}
