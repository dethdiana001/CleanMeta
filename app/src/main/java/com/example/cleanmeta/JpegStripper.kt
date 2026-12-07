package com.example.cleanmeta

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Lossless JPEG metadata removal: copies segments byte-for-byte, dropping
 * APP1 (EXIF/XMP), APP3-APP13 (incl. IPTC/Photoshop), APP15 and COM comments.
 * Keeps JFIF (APP0), ICC colour profile (APP2) and Adobe transform (APP14),
 * which affect how pixels are displayed. Anything after EOI (e.g. trailers) is discarded.
 */
object JpegStripper {

    private fun shouldDrop(m: Int) =
        m == 0xE1 || m in 0xE3..0xED || m == 0xEF || m == 0xFE

    fun strip(input: InputStream, output: OutputStream) {
        val inp = DataInputStream(BufferedInputStream(input))
        val out = BufferedOutputStream(output)

        if (inp.read() != 0xFF || inp.read() != 0xD8) throw IOException("Not a JPEG")
        out.write(0xFF); out.write(0xD8)

        var marker = readMarker(inp)
        while (marker != -1) {
            when {
                marker == 0xD9 -> { // EOI
                    out.write(0xFF); out.write(0xD9)
                    break
                }
                marker == 0x01 || marker in 0xD0..0xD7 -> { // no-length markers
                    out.write(0xFF); out.write(marker)
                    marker = readMarker(inp)
                }
                else -> {
                    val len = inp.readUnsignedShort()
                    if (len < 2) throw IOException("Corrupt JPEG")
                    val payload = ByteArray(len - 2)
                    inp.readFully(payload)
                    if (!shouldDrop(marker)) {
                        out.write(0xFF); out.write(marker)
                        out.write(len shr 8); out.write(len and 0xFF)
                        out.write(payload)
                    }
                    marker = if (marker == 0xDA) copyScanData(inp, out) else readMarker(inp)
                }
            }
        }
        out.flush()
    }

    /** Skips to the next 0xFF xx marker and returns xx, or -1 at EOF. */
    private fun readMarker(inp: DataInputStream): Int {
        while (true) {
            val b = inp.read()
            if (b == -1) return -1
            if (b != 0xFF) continue
            var n = inp.read()
            while (n == 0xFF) n = inp.read()
            if (n == -1) return -1
            if (n != 0x00) return n
        }
    }

    /** Copies entropy-coded image data; returns the next real marker (or -1). */
    private fun copyScanData(inp: DataInputStream, out: OutputStream): Int {
        while (true) {
            val b = inp.read()
            if (b == -1) return -1
            if (b != 0xFF) { out.write(b); continue }
            var n = inp.read()
            while (n == 0xFF) n = inp.read()
            if (n == -1) return -1
            if (n == 0x00 || n in 0xD0..0xD7) {
                out.write(0xFF); out.write(n)
            } else return n
        }
    }
}
