package com.gurru.music.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/* Escritor ligero de metadatos iTunes MP4 (moov -> udta -> meta -> ilst)
   en Kotlin puro para archivos .m4a descargados.
   Incrusta título (©nam), artista (©ART), álbum (©alb) y carátula (covr),
   y actualiza automáticamente los desplazamientos stco/co64 si moov precede
   a mdat para mantener el audio 100% reproducible. */
object Mp4MetadataTagger {

    private data class BoxRef(
        val type: String,
        val offset: Long,
        val size: Long,
        val headerSize: Int
    )

    fun writeTags(
        inputFile: File,
        outputFile: File,
        title: String,
        artist: String,
        album: String,
        coverBytes: ByteArray?
    ): Boolean {
        if (!inputFile.exists() || inputFile.length() < 16L) return false
        return try {
            RandomAccessFile(inputFile, "r").use { raf ->
                val fileLen = raf.length()
                val topBoxes = readTopLevelBoxes(raf, 0L, fileLen)
                val ftyp = topBoxes.firstOrNull { it.type == "ftyp" } ?: return false
                val moov = topBoxes.firstOrNull { it.type == "moov" } ?: return false
                val mdat = topBoxes.firstOrNull { it.type == "mdat" }

                val oldMoovBytes = readBytes(raf, moov.offset, moov.size)
                val ilstBox = buildIlstBox(title, artist, album, coverBytes)
                val metaBox = buildFullBox("meta", 0, 0, listOf(buildHdlrBox(), ilstBox))
                val newMoovBase = rebuildMoovWithMeta(oldMoovBytes, moov.headerSize, metaBox)

                val delta = newMoovBase.size.toLong() - moov.size
                val moovBeforeMdat = mdat != null && moov.offset < mdat.offset
                val finalMoov = if (moovBeforeMdat && delta != 0L) {
                    shiftChunkOffsetsInMoov(
                        moovBytes = newMoovBase,
                        thresholdOffset = moov.offset + moov.size,
                        delta = delta
                    )
                } else {
                    newMoovBase
                }

                // Escribir el archivo final conservando el orden de cajas de nivel superior
                FileOutputStream(outputFile).use { out ->
                    for (box in topBoxes) {
                        if (box.offset == moov.offset) {
                            out.write(finalMoov)
                        } else {
                            copyBox(raf, box.offset, box.size, out)
                        }
                    }
                    out.flush()
                }
                ftyp.size > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readTopLevelBoxes(raf: RandomAccessFile, start: Long, end: Long): List<BoxRef> {
        val boxes = mutableListOf<BoxRef>()
        var pos = start
        val header = ByteArray(8)
        while (pos + 8 <= end) {
            raf.seek(pos)
            raf.readFully(header)
            val size32 = readUInt32(header, 0)
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            val boxSize: Long
            val headerSize: Int
            when (size32) {
                0L -> {
                    boxSize = end - pos
                    headerSize = 8
                }
                1L -> {
                    if (pos + 16 > end) break
                    val ext = ByteArray(8)
                    raf.readFully(ext)
                    boxSize = readInt64(ext, 0)
                    headerSize = 16
                }
                else -> {
                    boxSize = size32
                    headerSize = 8
                }
            }
            if (boxSize < headerSize || pos + boxSize > end) break
            boxes.add(BoxRef(type, pos, boxSize, headerSize))
            pos += boxSize
        }
        return boxes
    }

    private fun readBytes(raf: RandomAccessFile, offset: Long, size: Long): ByteArray {
        val len = size.toInt()
        val buf = ByteArray(len)
        raf.seek(offset)
        raf.readFully(buf)
        return buf
    }

    private fun copyBox(raf: RandomAccessFile, offset: Long, size: Long, out: FileOutputStream) {
        raf.seek(offset)
        var remaining = size
        val buf = ByteArray(64 * 1024)
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val read = raf.read(buf, 0, toRead)
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
    }

    private fun rebuildMoovWithMeta(
        moovBytes: ByteArray,
        moovHeaderSize: Int,
        metaBox: ByteArray
    ): ByteArray {
        val children = parseChildBoxes(moovBytes, moovHeaderSize, moovBytes.size)
        val outChildren = ByteArrayOutputStream()
        var wroteUdta = false
        for ((type, slice) in children) {
            if (type == "udta") {
                val udtaHeader = if (readUInt32(slice, 0) == 1L) 16 else 8
                val udtaKids = parseChildBoxes(slice, udtaHeader, slice.size)
                    .filterNot { it.first == "meta" }
                val udtaOut = ByteArrayOutputStream()
                for ((_, kidBytes) in udtaKids) {
                    udtaOut.write(kidBytes)
                }
                udtaOut.write(metaBox)
                outChildren.write(wrapBox("udta", udtaOut.toByteArray()))
                wroteUdta = true
            } else {
                outChildren.write(slice)
            }
        }
        if (!wroteUdta) {
            outChildren.write(wrapBox("udta", metaBox))
        }
        return wrapBox("moov", outChildren.toByteArray())
    }

    private fun parseChildBoxes(buf: ByteArray, start: Int, end: Int): List<Pair<String, ByteArray>> {
        val result = mutableListOf<Pair<String, ByteArray>>()
        var pos = start
        while (pos + 8 <= end) {
            val size32 = readUInt32(buf, pos)
            val type = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            val boxSize: Int
            when (size32) {
                0L -> boxSize = end - pos
                1L -> {
                    if (pos + 16 > end) break
                    boxSize = readInt64(buf, pos + 8).toInt()
                }
                else -> boxSize = size32.toInt()
            }
            if (boxSize < 8 || pos + boxSize > end) break
            result.add(type to buf.copyOfRange(pos, pos + boxSize))
            pos += boxSize
        }
        return result
    }

    private fun buildHdlrBox(): ByteArray {
        val payload = ByteArrayOutputStream()
        payload.write(ByteArray(4)) // pre_defined = 0
        payload.write("mdir".toByteArray(Charsets.ISO_8859_1))
        payload.write("appl".toByteArray(Charsets.ISO_8859_1))
        payload.write(ByteArray(8)) // reserved
        payload.write(0)            // name null-terminated
        return buildFullBox("hdlr", 0, 0, listOf(payload.toByteArray()))
    }

    private fun buildIlstBox(
        title: String,
        artist: String,
        album: String,
        coverBytes: ByteArray?
    ): ByteArray {
        val out = ByteArrayOutputStream()
        if (title.isNotBlank()) {
            out.write(buildTextTag(byteArrayOf(0xA9.toByte(), 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte()), title))
        }
        if (artist.isNotBlank()) {
            out.write(buildTextTag(byteArrayOf(0xA9.toByte(), 'A'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte()), artist))
        }
        if (album.isNotBlank()) {
            out.write(buildTextTag(byteArrayOf(0xA9.toByte(), 'a'.code.toByte(), 'l'.code.toByte(), 'b'.code.toByte()), album))
        }
        if (coverBytes != null && coverBytes.isNotEmpty()) {
            val isPng = coverBytes.size >= 4 &&
                coverBytes[0] == 0x89.toByte() &&
                coverBytes[1] == 0x50.toByte() &&
                coverBytes[2] == 0x4E.toByte() &&
                coverBytes[3] == 0x47.toByte()
            val dataType = if (isPng) 14 else 13 // 14 = PNG, 13 = JPEG
            val dataBox = buildDataBox(dataType, coverBytes)
            out.write(wrapBoxBytes("covr".toByteArray(Charsets.ISO_8859_1), dataBox))
        }
        return wrapBox("ilst", out.toByteArray())
    }

    private fun buildTextTag(tagTypeBytes: ByteArray, value: String): ByteArray {
        val dataBox = buildDataBox(1, value.toByteArray(Charsets.UTF_8)) // 1 = UTF-8
        return wrapBoxBytes(tagTypeBytes, dataBox)
    }

    private fun buildDataBox(typeIndicator: Int, payload: ByteArray): ByteArray {
        val body = ByteArrayOutputStream(8 + payload.size)
        writeInt32(body, typeIndicator)
        writeInt32(body, 0) // locale = 0
        body.write(payload)
        return wrapBox("data", body.toByteArray())
    }

    private fun buildFullBox(
        type: String,
        version: Int,
        flags: Int,
        children: List<ByteArray>
    ): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(version and 0xFF)
        body.write((flags ushr 16) and 0xFF)
        body.write((flags ushr 8) and 0xFF)
        body.write(flags and 0xFF)
        for (c in children) body.write(c)
        return wrapBox(type, body.toByteArray())
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray =
        wrapBoxBytes(type.toByteArray(Charsets.ISO_8859_1), payload)

    private fun wrapBoxBytes(typeBytes: ByteArray, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        val out = ByteArray(total)
        writeInt32(out, 0, total)
        System.arraycopy(typeBytes, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    /* Actualiza todas las tablas stco y co64 dentro de moov cuando el tamaño
       de moov cambia antes de mdat. */
    private fun shiftChunkOffsetsInMoov(
        moovBytes: ByteArray,
        thresholdOffset: Long,
        delta: Long
    ): ByteArray {
        val copy = moovBytes.copyOf()
        patchBoxRecursive(copy, 0, copy.size, thresholdOffset, delta)
        return copy
    }

    private val containerTypes = setOf("moov", "trak", "mdia", "minf", "stbl")

    private fun patchBoxRecursive(
        buf: ByteArray,
        offset: Int,
        limit: Int,
        thresholdOffset: Long,
        delta: Long
    ) {
        if (offset + 8 > limit) return
        val size32 = readUInt32(buf, offset)
        val type = String(buf, offset + 4, 4, Charsets.ISO_8859_1)
        val headerSize = if (size32 == 1L) 16 else 8
        val boxSize = when (size32) {
            0L -> limit - offset
            1L -> if (offset + 16 <= limit) readInt64(buf, offset + 8).toInt() else return
            else -> size32.toInt()
        }
        if (boxSize < headerSize || offset + boxSize > limit) return

        when (type) {
            in containerTypes -> {
                var childPos = offset + headerSize
                val boxEnd = offset + boxSize
                while (childPos + 8 <= boxEnd) {
                    val cSize32 = readUInt32(buf, childPos)
                    val cSize = when (cSize32) {
                        0L -> boxEnd - childPos
                        1L -> if (childPos + 16 <= boxEnd) readInt64(buf, childPos + 8).toInt() else break
                        else -> cSize32.toInt()
                    }
                    if (cSize < 8 || childPos + cSize > boxEnd) break
                    patchBoxRecursive(buf, childPos, childPos + cSize, thresholdOffset, delta)
                    childPos += cSize
                }
            }
            "stco" -> {
                // FullBox(4) + entry_count(4) + entries(4 * count)
                val countPos = offset + headerSize + 4
                if (countPos + 4 <= offset + boxSize) {
                    val count = readUInt32(buf, countPos).toInt()
                    var entryPos = countPos + 4
                    for (i in 0 until count) {
                        if (entryPos + 4 > offset + boxSize) break
                        val cur = readUInt32(buf, entryPos)
                        if (cur >= thresholdOffset) {
                            writeInt32(buf, entryPos, (cur + delta).toInt())
                        }
                        entryPos += 4
                    }
                }
            }
            "co64" -> {
                val countPos = offset + headerSize + 4
                if (countPos + 4 <= offset + boxSize) {
                    val count = readUInt32(buf, countPos).toInt()
                    var entryPos = countPos + 4
                    for (i in 0 until count) {
                        if (entryPos + 8 > offset + boxSize) break
                        val cur = readInt64(buf, entryPos)
                        if (cur >= thresholdOffset) {
                            writeInt64(buf, entryPos, cur + delta)
                        }
                        entryPos += 8
                    }
                }
            }
        }
    }

    private fun readUInt32(buf: ByteArray, offset: Int): Long {
        return ((buf[offset].toLong() and 0xFF) shl 24) or
            ((buf[offset + 1].toLong() and 0xFF) shl 16) or
            ((buf[offset + 2].toLong() and 0xFF) shl 8) or
            (buf[offset + 3].toLong() and 0xFF)
    }

    private fun readInt64(buf: ByteArray, offset: Int): Long {
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (buf[offset + i].toLong() and 0xFF)
        }
        return v
    }

    private fun writeInt32(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeInt32(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeInt64(buf: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 8) {
            buf[offset + i] = ((value ushr ((7 - i) * 8)) and 0xFF).toByte()
        }
    }
}
